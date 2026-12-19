package app.bdaniel.loyscan.data.pass

import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import app.bdaniel.loyscan.testing.aPassFile
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlin.random.Random

/** Reading a Wallet pass's barcode (#22). Every pass here is made up. */
class WalletPassTest {

    private fun read(file: ByteArray) = readPass(ByteArrayInputStream(file))

    private fun readJson(passJson: String) = read(aPassFile(passJson))

    private fun found(content: String, format: BarcodeFormat) = PassScan.Found(ScannedBarcode(content, format))

    @Test
    fun theFirstBarcode_isTheScan() {
        val scan = readJson(
            """{"barcodes":[{"format":"PKBarcodeFormatCode128","message":"123","messageEncoding":"iso-8859-1"},
               {"format":"PKBarcodeFormatQR","message":"456","messageEncoding":"iso-8859-1"}]}"""
        )

        assertThat(scan).isEqualTo(found("123", BarcodeFormat.CODE_128))
    }

    @Test
    fun eachWalletFormat_mapsToItsBarcodeFormat() {
        fun formatOf(walletFormat: String) =
            (readJson("""{"barcodes":[{"format":"$walletFormat","message":"X1"}]}""") as PassScan.Found).barcode.format

        assertThat(formatOf("PKBarcodeFormatQR")).isEqualTo(BarcodeFormat.QR_CODE)
        assertThat(formatOf("PKBarcodeFormatPDF417")).isEqualTo(BarcodeFormat.PDF_417)
        assertThat(formatOf("PKBarcodeFormatAztec")).isEqualTo(BarcodeFormat.AZTEC)
        assertThat(formatOf("PKBarcodeFormatCode128")).isEqualTo(BarcodeFormat.CODE_128)
    }

    @Test
    fun aBarcodeOfUnknownFormat_isSkippedForTheNext() {
        val scan = readJson(
            """{"barcodes":[{"format":"PKBarcodeFormatEAN13","message":"111"},{"format":"PKBarcodeFormatAztec","message":"222"}]}"""
        )

        assertThat(scan).isEqualTo(found("222", BarcodeFormat.AZTEC))
    }

    @Test
    fun aBlankMessage_isSkippedForTheNext() {
        val scan = readJson(
            """{"barcodes":[{"format":"PKBarcodeFormatQR","message":"  "},{"format":"PKBarcodeFormatQR"},
               {"format":"PKBarcodeFormatQR","message":"333"}]}"""
        )

        assertThat(scan).isEqualTo(found("333", BarcodeFormat.QR_CODE))
    }

    @Test
    fun aMessageLongerThanTheLargestQrCode_isSkippedForTheNext() { // review of #22: it would travel in the saved state
        val longest = "A".repeat(4_296) // a version 40 QR code's alphanumeric capacity
        fun firstOf(message: String) = readJson(
            """{"barcodes":[{"format":"PKBarcodeFormatQR","message":"$message"},{"format":"PKBarcodeFormatQR","message":"2"}]}"""
        )

        assertThat(firstOf(longest)).isEqualTo(found(longest, BarcodeFormat.QR_CODE))
        assertThat(firstOf(longest + "A")).isEqualTo(found("2", BarcodeFormat.QR_CODE))
    }

    @Test
    fun withoutBarcodes_theLegacyBarcodeIsUsed() {
        val scan = readJson("""{"barcode":{"format":"PKBarcodeFormatPDF417","message":"444"}}""")

        assertThat(scan).isEqualTo(found("444", BarcodeFormat.PDF_417))
    }

    @Test
    fun barcodes_winOverTheLegacyBarcode() {
        val scan = readJson(
            """{"barcode":{"format":"PKBarcodeFormatPDF417","message":"444"},
               "barcodes":[{"format":"PKBarcodeFormatQR","message":"555"}]}"""
        )

        assertThat(scan).isEqualTo(found("555", BarcodeFormat.QR_CODE))
    }

    @Test
    fun withNoUsableBarcodeInBarcodes_theLegacyBarcodeIsUsed() {
        val scan = readJson(
            """{"barcode":{"format":"PKBarcodeFormatQR","message":"666"},
               "barcodes":[{"format":"PKBarcodeFormatEAN13","message":"777"}]}"""
        )

        assertThat(scan).isEqualTo(found("666", BarcodeFormat.QR_CODE))
    }

    @Test
    fun aPassWithoutAUsableBarcode_hasNone() {
        assertThat(readJson("""{"description":"Example pass"}""")).isEqualTo(PassScan.NoBarcode)
        assertThat(readJson("""{"barcodes":[],"barcode":{"format":"PKBarcodeFormatQR","message":""}}"""))
            .isEqualTo(PassScan.NoBarcode)
        assertThat(readJson("""{"barcodes":"none","barcode":7}""")).isEqualTo(PassScan.NoBarcode)
    }

    @Test
    fun anAccentedMessage_isKeptAsWritten_whateverItsMessageEncoding() { // #22: messageEncoding is for drawing
        fun withEncoding(encoding: String?): PassScan {
            val field = encoding?.let { ""","messageEncoding":"$it"""" }.orEmpty()
            return readJson("""{"barcodes":[{"format":"PKBarcodeFormatQR","message":"Ödön-ű 7"$field}]}""")
        }

        assertThat(withEncoding("iso-8859-1")).isEqualTo(found("Ödön-ű 7", BarcodeFormat.QR_CODE))
        assertThat(withEncoding("utf-8")).isEqualTo(found("Ödön-ű 7", BarcodeFormat.QR_CODE))
        assertThat(withEncoding(null)).isEqualTo(found("Ödön-ű 7", BarcodeFormat.QR_CODE))
    }

    @Test
    fun aPassJsonStartingWithAByteOrderMark_isRead() {
        val scan = readJson("\uFEFF" + """{"barcodes":[{"format":"PKBarcodeFormatQR","message":"888"}]}""")

        assertThat(scan).isEqualTo(found("888", BarcodeFormat.QR_CODE))
    }

    @Test
    fun aZipWithoutPassJson_isNotAPass() {
        assertThat(read(aPassFile(passJson = null))).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aPassJsonInAFolder_isNotThePass() {
        val file = aPassFile(
            passJson = null,
            before = listOf("pass/pass.json" to """{"barcode":{"format":"PKBarcodeFormatQR","message":"1"}}""".toByteArray()),
        )

        assertThat(read(file)).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aFileThatIsNotAZip_isNotAPass() {
        assertThat(read("""{"barcode":{"format":"PKBarcodeFormatQR","message":"1"}}""".toByteArray()))
            .isEqualTo(PassScan.NotAPass)
        assertThat(read(ByteArray(0))).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aPassJsonThatIsNotAJsonObject_isNotAPass() {
        assertThat(readJson("not json")).isEqualTo(PassScan.NotAPass)
        assertThat(readJson("""["barcodes"]""")).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aZipCutOffInsideItsPassJson_isNotAPass() {
        val file = aPassFile(passJson = """{"description":"${"x".repeat(5_000)}"}""", after = emptyList())

        assertThat(read(file.copyOf(file.size / 2))).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aZipCutOffAfterItsPassJson_isNotAPass() { // the whole file is read, not only up to pass.json
        val file = aPassFile(after = listOf("strip.png" to Random(1).nextBytes(20_000)))

        assertThat(read(file.copyOf(file.size - 10_000))).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aPassJsonOf1MiB_isRead_butOneByteMoreIsNotAPass() {
        fun passJsonOf(size: Int): String {
            val head = """{"barcode":{"format":"PKBarcodeFormatQR","message":"9"},"description":""""
            val tail = "\"}"
            return head + "x".repeat(size - head.length - tail.length) + tail
        }

        assertThat(readJson(passJsonOf(1_048_576))).isEqualTo(found("9", BarcodeFormat.QR_CODE))
        assertThat(readJson(passJsonOf(1_048_577))).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aFileOver10MiB_isNotAPass_evenWithItsPassJsonFirst() {
        // Random bytes don't compress, so the file itself is over 10 MiB.
        val file = aPassFile(after = listOf("strip.png" to Random(2).nextBytes(10 * 1_048_576)))

        assertThat(file.size).isGreaterThan(10 * 1_048_576)
        assertThat(read(file)).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun anEntryInflatingPast10MiB_isNotAPass_evenInASmallFile() { // a zip bomb after pass.json
        val file = aPassFile(after = listOf("strip.png" to ByteArray(11 * 1_048_576)))

        assertThat(file.size).isLessThan(1_048_576)
        assertThat(read(file)).isEqualTo(PassScan.NotAPass)
    }

    @Test(expected = IOException::class)
    fun aReadFailingMidway_isAnIOException_notANotAPass() { // the provider failed; the file may be fine
        val file = aPassFile()
        val failing = object : InputStream() {
            var position = 0
            override fun read(): Int = if (position < file.size / 2) file[position++].toInt() and 0xFF
            else throw IOException("Network dropped")
        }

        readPass(failing)
    }
}
