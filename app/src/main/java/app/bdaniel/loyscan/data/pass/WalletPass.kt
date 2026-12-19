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
    data class Found(val barcode: ScannedBarcode) : PassScan

    /** A pass, but none of its barcodes is one LoyScan can show. */
    data object NoBarcode : PassScan

    /** Not a readable pass file: not a zip, cut off, too big, or without a `pass.json` object at its top level. */
    data object NotAPass : PassScan

    /** The file couldn't be opened or read to its end: missing, the grant gone, or the provider failed. */
    data object Unreadable : PassScan

    /** Opening or reading the file took too long: a file on a slow network, most likely. */
    data object TimedOut : PassScan
}

/** The most a pass file may hold, compressed (#22): a real pass is well under a megabyte. */
const val MAX_PASS_FILE_BYTES = 10L * 1024 * 1024

/** The most every entry of a pass file may hold together once inflated, so a zip bomb is refused. */
const val MAX_PASS_INFLATED_BYTES = 10L * 1024 * 1024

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
 * Reads a Wallet pass file (a `.pkpass` zip) to its end and returns its barcode (#22): the first of `pass.json`'s
 * `barcodes` with a known format and a non-blank message of at most [MAX_PASS_MESSAGE_LENGTH], else its legacy `barcode`. The message is kept as written:
 * `messageEncoding` says how a wallet turns it into bytes when drawing, and LoyScan's encoder does that itself. The
 * signature and the manifest's hashes aren't checked ([wiki: 2026-12-19-wallet-pass-import]).
 *
 * A file that isn't a zip, is cut off, holds more than [MAX_PASS_FILE_BYTES] or inflates past [MAX_PASS_INFLATED_BYTES],
 * or whose top-level `pass.json` is missing, over [MAX_PASS_JSON_BYTES] or not a JSON object is [PassScan.NotAPass].
 *
 * @throws IOException when [input] itself fails while being read: the file may be fine, so that isn't "not a pass".
 */
fun readPass(input: InputStream): PassScan {
    val counted = Capped(input, MAX_PASS_FILE_BYTES)
    return try {
        var passJson: ByteArray? = null
        var inflated = 0L
        ZipInputStream(counted).use { zip ->
            val buffer = ByteArray(8192)
            while (true) {
                val entry = zip.nextEntry ?: break
                val isPassJson = entry.name == "pass.json" && passJson == null
                val content = if (isPassJson) ByteArrayOutputStream() else null
                var entrySize = 0L
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    entrySize += read
                    inflated += read
                    if (inflated > MAX_PASS_INFLATED_BYTES) throw TooBig()
                    if (content != null) {
                        if (entrySize > MAX_PASS_JSON_BYTES) throw TooBig()
                        content.write(buffer, 0, read)
                    }
                }
                if (content != null) passJson = content.toByteArray()
            }
        }
        passJson?.let { passBarcode(it.decodeToString().removePrefix("\uFEFF")) } ?: PassScan.NotAPass
    } catch (_: TooBig) {
        PassScan.NotAPass
    } catch (_: ZipException) {
        PassScan.NotAPass
    } catch (_: EOFException) {
        PassScan.NotAPass
    }
}

private fun passBarcode(passJson: String): PassScan {
    val pass = try {
        Json.parseToJsonElement(passJson) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return PassScan.NotAPass
    val candidates = (pass["barcodes"] as? JsonArray).orEmpty() + listOfNotNull(pass["barcode"])
    return candidates.firstNotNullOfOrNull(::usableBarcode)?.let(PassScan::Found) ?: PassScan.NoBarcode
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
