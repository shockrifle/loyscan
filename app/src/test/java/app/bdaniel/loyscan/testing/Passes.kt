package app.bdaniel.loyscan.testing

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A Wallet pass file (#22): a zip holding [passJson] as `pass.json` (none when `null`), after the [before] entries and
 * before the [after] ones, each a name and its bytes. Made-up passes only: the repo is public. [stored] keeps every
 * entry as it is, uncompressed, so the file is as big as what it holds.
 */
fun aPassFile(
    passJson: String? = """{"barcodes":[{"format":"PKBarcodeFormatCode128","message":"123"}]}""",
    before: List<Pair<String, ByteArray>> = emptyList(),
    after: List<Pair<String, ByteArray>> = listOf("manifest.json" to "{}".toByteArray()),
    stored: Boolean = false,
): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        val entries = before + listOfNotNull(passJson?.let { "pass.json" to it.toByteArray() }) + after
        for ((name, content) in entries) {
            val entry = ZipEntry(name)
            if (stored) {
                entry.method = ZipEntry.STORED
                entry.size = content.size.toLong()
                entry.crc = CRC32().apply { update(content) }.value
            }
            zip.putNextEntry(entry)
            zip.write(content)
            zip.closeEntry()
        }
    }
    return bytes.toByteArray()
}

/** A pass bundle (`.pkpasses`, #22 slice 4): a zip of its [entries], each a name and its bytes, with no `pass.json`. */
fun aBundle(vararg entries: Pair<String, ByteArray>): ByteArray = aPassFile(passJson = null, after = entries.toList())

/** A made-up pass with a Code 128 barcode of [message] and the JSON members [fields], with [files] after its `pass.json`. */
fun aPassOf(message: String?, fields: String = "", files: List<Pair<String, ByteArray>> = emptyList(), stored: Boolean = false): ByteArray {
    val barcode = message?.let { """"barcode":{"format":"PKBarcodeFormatCode128","message":"$it"}""" }
    val members = listOfNotNull(barcode, fields.ifEmpty { null }).joinToString(",")
    return aPassFile("{$members}", after = files, stored = stored)
}
