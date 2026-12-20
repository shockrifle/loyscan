package app.bdaniel.loyscan.data.pass

import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/** What reading a Wallet pass found (#22). */
sealed interface PassScan {
    data class Found(val barcode: ScannedBarcode, val details: PassDetails = PassDetails()) : PassScan

    /** A pass, but none of its barcodes is one LoyScan can show; its [details] still pre-fill the forms (#22 slice 2). */
    data class NoBarcode(val details: PassDetails = PassDetails()) : PassScan

    /** Not a readable pass file: not a zip, cut off, too big, or without a `pass.json` object at its top level. */
    data object NotAPass : PassScan

    /** The file couldn't be opened or read to its end: missing, the grant gone, or the provider failed. */
    data object Unreadable : PassScan

    /** Opening or reading the file took too long: a file on a slow network, most likely. */
    data object TimedOut : PassScan

    /** A bundle (`.pkpasses`, #22 slice 4) of two or more [passes], in the zip's order: the user picks one. */
    data class Bundle(val passes: List<BundledPass>) : PassScan
}

/** One of a [PassScan.Bundle]'s passes: its [barcode], `null` when it has none LoyScan can show, and its [details]. */
data class BundledPass(val barcode: ScannedBarcode?, val details: PassDetails) {
    /** This pass as a single pass's scan: what the one-pass flow goes on with. */
    val scan: PassScan get() = barcode?.let { PassScan.Found(it, details) } ?: PassScan.NoBarcode(details)
}

/** The most a pass file may hold, compressed (#22): a real pass is well under a megabyte. */
const val MAX_PASS_FILE_BYTES = 10L * 1024 * 1024

/** The most every entry of a pass file may hold together once inflated, so a zip bomb is refused. */
const val MAX_PASS_INFLATED_BYTES = 10L * 1024 * 1024

/**
 * What a pass says besides its barcode (#22 slice 2), each `null` when it has none: its issuer's [name]
 * (`organizationName`) and the card's [label] (`description`), in the phone's language when the pass translates them,
 * trimmed and cut to [MAX_PASS_NAME_LENGTH] and [MAX_PASS_LABEL_LENGTH]; its [color] (`backgroundColor`), as `#RRGGBB`.
 */
data class PassDetails(val name: String? = null, val color: String? = null, val label: String? = null, val logo: String? = null)

/**
 * What [readPassFile] found: the [scan], and the pass's logo files, the largest scale first (#22 slice 3). For a
 * [PassScan.Bundle], each of its passes' logo files instead, in [bundledLogos], one list a pass.
 */
class PassFile(val scan: PassScan, val logos: List<ByteArray>, val bundledLogos: List<List<ByteArray>> = emptyList())

/** The most passes a bundle lists (#22 slice 4): those after the 20th are ignored. Entries that aren't passes don't count. */
const val MAX_BUNDLED_PASSES = 20

/**
 * The most logo bytes kept for a bundle's passes together (#22 slice 4), while it is read: a pass whose logo files
 * would go past it is listed without a logo.
 */
const val MAX_BUNDLE_LOGO_BYTES = 10 * 1024 * 1024

/** The most one of a pass's logo files may hold (#22 slice 3); a bigger one is ignored, and the pass still read. */
const val MAX_PASS_LOGO_BYTES = 1024 * 1024

/** The longest store name a pass gives (#22): a longer one is cut, as it travels in the routes and the saved state. */
const val MAX_PASS_NAME_LENGTH = 100

/** The longest card label a pass gives (#22), as [MAX_PASS_NAME_LENGTH]. */
const val MAX_PASS_LABEL_LENGTH = 500

/** The most one of a pass's `pass.strings` may hold; a bigger one is ignored, and the pass still read. */
const val MAX_PASS_STRINGS_BYTES = 1024 * 1024

/** The most a pass's `pass.json` may hold. */
const val MAX_PASS_JSON_BYTES = 1024 * 1024

/**
 * The longest barcode message a pass may give (review of #22): a version 40 QR code's alphanumeric capacity, more than
 * any of the four formats holds. A longer one travels in the routes and the saved state, and could exceed what Android
 * saves for an activity, so it isn't usable.
 */
const val MAX_PASS_MESSAGE_LENGTH = 4_296

/** The barcode formats a pass can name, as LoyScan's (Apple's PassKit reference: `barcodes`, `format`). */
private val WALLET_FORMATS = mapOf(
    "PKBarcodeFormatQR" to BarcodeFormat.QR_CODE,
    "PKBarcodeFormatPDF417" to BarcodeFormat.PDF_417,
    "PKBarcodeFormatAztec" to BarcodeFormat.AZTEC,
    "PKBarcodeFormatCode128" to BarcodeFormat.CODE_128,
)

/**
 * Reads a Wallet pass file (a `.pkpass` zip) to its end and returns its scan, with its barcode (#22): the first of `pass.json`'s
 * `barcodes` with a known format and a non-blank message of at most [MAX_PASS_MESSAGE_LENGTH], else its legacy `barcode`. The message is kept as written:
 * `messageEncoding` says how a wallet turns it into bytes when drawing, and LoyScan's encoder does that itself. The
 * signature and the manifest's hashes aren't checked ([wiki: 2026-12-19-wallet-pass-import]).
 *
 * A file that isn't a zip, is cut off, holds more than [MAX_PASS_FILE_BYTES] or inflates past [MAX_PASS_INFLATED_BYTES],
 * or whose top-level `pass.json` is missing, over [MAX_PASS_JSON_BYTES] or not a JSON object is [PassScan.NotAPass].
 *
 * Its logo files come with it (#22 slice 3): the top-level `logo@3x.png`, `logo@2x.png` and `logo.png`, in that order,
 * each as it is in the zip; one over [MAX_PASS_LOGO_BYTES] is left out, and a file that isn't a pass has none. Whether
 * one is a picture isn't checked here.
 *
 * A file without a top-level `pass.json` may be a bundle (`.pkpasses`, #22 slice 4), told by what it holds and not by
 * its type: each of its top-level entries named `*.pkpass` (in any letter case) is read as a pass by these rules, one
 * level deep (a bundle in a bundle isn't a pass), and one that isn't a pass is skipped. Its first [MAX_BUNDLED_PASSES]
 * passes are a [PassScan.Bundle]; a bundle of one pass is that pass, and one of none is [PassScan.NotAPass]. Its
 * entries, passes or not, are read to their ends, and all count towards [MAX_PASS_FILE_BYTES] and
 * [MAX_PASS_INFLATED_BYTES]: a bundle over either, or cut off, is not a pass, whichever entry it fails in.
 *
 * @throws IOException when [input] itself fails while being read: the file may be fine, so that isn't "not a pass".
 */
fun readPassFile(input: InputStream, languages: List<String> = emptyList()): PassFile = readPassFile(input, languages, inBundle = false)

private fun readPassFile(input: InputStream, languages: List<String>, inBundle: Boolean): PassFile {
    val counted = Capped(input, MAX_PASS_FILE_BYTES)
    return try {
        var passJson: ByteArray? = null
        val bundled = ArrayList<PassFile>()
        var bundledLogoBytes = 0L
        val logos = HashMap<String, ByteArray>()
        // Each `<folder>.lproj/pass.strings` at the top level, by its folder's language tag (lower case, `-` for `_`).
        val strings = HashMap<String, ByteArray>()
        var inflated = 0L
        ZipInputStream(counted).use { zip ->
            val buffer = ByteArray(8192)
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!inBundle && passJson == null && bundled.size < MAX_BUNDLED_PASSES && BUNDLED_PASS_ENTRY.matches(entry.name)) {
                    val pass = BundleEntry(zip) { read ->
                        inflated += read
                        if (inflated > MAX_PASS_INFLATED_BYTES) throw TooBig()
                    }.use { entryStream ->
                        readPassFile(entryStream, languages, inBundle = true).also { entryStream.drain() }
                    }
                    if (pass.scan is PassScan.Found || pass.scan is PassScan.NoBarcode) {
                        val logoBytes = pass.logos.sumOf { it.size.toLong() }
                        bundled += if (bundledLogoBytes + logoBytes > MAX_BUNDLE_LOGO_BYTES) {
                            PassFile(pass.scan, emptyList())
                        } else {
                            bundledLogoBytes += logoBytes
                            pass
                        }
                    }
                    continue
                }
                val isPassJson = entry.name == "pass.json" && passJson == null
                val language = STRINGS_ENTRY.matchEntire(entry.name)?.groupValues?.get(1)?.lowercase()?.replace('_', '-')
                val isLogo = entry.name in LOGO_ENTRIES && entry.name !in logos
                val cap = if (isLogo) MAX_PASS_LOGO_BYTES else MAX_PASS_STRINGS_BYTES
                var content = if (isPassJson || isLogo || language != null && language !in strings) ByteArrayOutputStream() else null
                var entrySize = 0L
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    entrySize += read
                    inflated += read
                    if (inflated > MAX_PASS_INFLATED_BYTES) throw TooBig()
                    if (content != null) {
                        if (isPassJson && entrySize > MAX_PASS_JSON_BYTES) throw TooBig()
                        if (!isPassJson && entrySize > cap) content = null // ignored, read on
                        content?.write(buffer, 0, read)
                    }
                }
                if (content != null) {
                    when {
                        isPassJson -> passJson = content.toByteArray()
                        isLogo -> logos[entry.name] = content.toByteArray()
                        else -> strings[language!!] = content.toByteArray()
                    }
                }
            }
        }
        passJson?.let { PassFile(passScan(it.decodeToString().removePrefix("\uFEFF"), Translations(strings, languages)), LOGO_ENTRIES.mapNotNull(logos::get)) }
            ?: when (bundled.size) {
                0 -> NOT_A_PASS
                1 -> bundled.single()
                else -> PassFile(PassScan.Bundle(bundled.map { it.scan.bundled() }), emptyList(), bundled.map { it.logos })
            }
    } catch (failure: BundleFailure) { // the bundle's own file failed while one of its passes was read
        // Not this pass's failure: a pass read inside the bundle passes it on, so the bundle ends with it (review).
        if (inBundle) throw failure
        when (val cause = failure.cause) {
            is TooBig, is ZipException, is EOFException -> NOT_A_PASS
            else -> throw cause
        }
    } catch (_: TooBig) {
        NOT_A_PASS
    } catch (_: ZipException) {
        NOT_A_PASS
    } catch (_: EOFException) {
        NOT_A_PASS
    }
}

private val NOT_A_PASS = PassFile(PassScan.NotAPass, emptyList())

/** A pass's logo files, the largest scale first (Apple's PassKit reference: a pass's images). */
private val LOGO_ENTRIES = listOf("logo@3x.png", "logo@2x.png", "logo.png")

/** A bundle's pass: a top-level `*.pkpass` entry (#22 slice 4). */
private val BUNDLED_PASS_ENTRY = Regex("""[^/]+\.pkpass""", RegexOption.IGNORE_CASE)

private fun PassScan.bundled(): BundledPass = when (this) {
    is PassScan.Found -> BundledPass(barcode, details)
    is PassScan.NoBarcode -> BundledPass(null, details)
    else -> error("Only a pass is bundled: $this")
}

private val STRINGS_ENTRY = Regex("""([^/]+)\.lproj/pass\.strings""", RegexOption.IGNORE_CASE)

private val RGB = Regex("""\s*rgb\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})\s*\)\s*""")

private fun passScan(passJson: String, translations: Translations): PassScan {
    val pass = try {
        Json.parseToJsonElement(passJson) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return PassScan.NotAPass
    val details = PassDetails(
        name = pass.string("organizationName")?.let(translations::text)?.shortened(MAX_PASS_NAME_LENGTH),
        color = pass.string("backgroundColor")?.let(::hexOfRgb),
        label = pass.string("description")?.let(translations::text)?.shortened(MAX_PASS_LABEL_LENGTH),
    )
    val candidates = (pass["barcodes"] as? JsonArray).orEmpty() + listOfNotNull(pass["barcode"])
    return candidates.firstNotNullOfOrNull(::usableBarcode)?.let { PassScan.Found(it, details) } ?: PassScan.NoBarcode(details)
}

/**
 * A pass's translations for the phone's [languages] (#22 slice 2): a text is a key looked up in the first language that
 * has it, each language by its full tag (`zh-hans-cn`), then by each shorter prefix (`zh-hans`, `zh`); without one, the
 * text as written.
 */
private class Translations(private val files: Map<String, ByteArray>, languages: List<String>) {
    private val candidates: List<String> = languages
        .map { it.lowercase().replace('_', '-') }
        // Each tag, then each shorter prefix of it: zh-hans-cn, zh-hans (Apple's folder for it), zh.
        .flatMap { tag -> tag.split('-').let { parts -> (parts.size downTo 1).map { parts.take(it).joinToString("-") } } }
        .distinct()
        .filter { it in files }

    private val parsed = HashMap<String, Map<String, String>>()

    fun text(raw: String): String {
        val key = raw.trim()
        return candidates.firstNotNullOfOrNull { language ->
            parsed.getOrPut(language) { parsePassStrings(files.getValue(language)) }[key]
        } ?: raw
    }
}

/** Trimmed, `null` when blank, and cut to at most [max] UTF-16 units without splitting a character in two. */
private fun String.shortened(max: Int): String? {
    val trimmed = trim().ifEmpty { return null }
    if (trimmed.length <= max) return trimmed
    val end = if (trimmed[max - 1].isHighSurrogate()) max - 1 else max
    return trimmed.substring(0, end).trimEnd().ifEmpty { null }
}

/** `rgb(r, g, b)`, each 0 to 255, as `#RRGGBB`; anything else `null`. */
private fun hexOfRgb(value: String): String? {
    val channels = RGB.matchEntire(value)?.groupValues?.drop(1)?.map(String::toInt) ?: return null
    if (channels.any { it > 255 }) return null
    return channels.joinToString("", prefix = "#") { "%02X".format(it) }
}

private fun usableBarcode(element: JsonElement): ScannedBarcode? {
    val barcode = element as? JsonObject ?: return null
    val format = WALLET_FORMATS[barcode.string("format")] ?: return null
    val message = barcode.string("message")?.takeIf { it.isNotBlank() && it.length <= MAX_PASS_MESSAGE_LENGTH } ?: return null
    return ScannedBarcode(message, format)
}

private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

/** Past a cap: the file or what it inflates to. Not a failure of the stream, so it isn't left as an [IOException]. */
private class TooBig : IOException()

/** The bundle's own file failed ([cause]) while one of its passes was read: not that pass's failure, so it ends the bundle. */
private class BundleFailure(override val cause: IOException) : RuntimeException(cause)

/**
 * One entry of a bundle's [zip], read as a pass file of its own (#22 slice 4): each read is [counted] towards the
 * bundle's caps, and any failure of the bundle's stream, its caps included, is a [BundleFailure]. Closing it leaves the
 * bundle open.
 */
private class BundleEntry(private val zip: ZipInputStream, private val counted: (Int) -> Unit) : InputStream() {
    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int = try {
        zip.read(b, off, len).also { if (it > 0) counted(it) }
    } catch (e: IOException) {
        throw BundleFailure(e)
    }

    /** Reads the rest of the entry, past the end of the pass's own zip, so all of it is counted. */
    fun drain() {
        val buffer = ByteArray(8192)
        while (read(buffer, 0, buffer.size) >= 0) continue
    }

    override fun close() = Unit
}

/** Passes [input] on, and throws [TooBig] once more than [limit] bytes have come through. */
private class Capped(input: InputStream, private val limit: Long) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int = super.read().also { if (it >= 0) counted(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) counted(it) }

    override fun skip(n: Long): Long = super.skip(n).also { counted(it.toInt()) }

    private fun counted(bytes: Int) {
        count += bytes
        if (count > limit) throw TooBig()
    }
}
