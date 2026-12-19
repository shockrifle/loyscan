package app.bdaniel.loyscan.testing

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A Wallet pass file (#22): a zip holding [passJson] as `pass.json` (none when `null`), after the [before] entries and
 * before the [after] ones, each a name and its bytes. Made-up passes only: the repo is public.
 */
fun aPassFile(
    passJson: String? = """{"barcodes":[{"format":"PKBarcodeFormatCode128","message":"123"}]}""",
    before: List<Pair<String, ByteArray>> = emptyList(),
    after: List<Pair<String, ByteArray>> = listOf("manifest.json" to "{}".toByteArray()),
): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        val entries = before + listOfNotNull(passJson?.let { "pass.json" to it.toByteArray() }) + after
        for ((name, content) in entries) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content)
            zip.closeEntry()
        }
    }
    return bytes.toByteArray()
}
