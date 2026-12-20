package app.bdaniel.loyscan.data.pass

import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import app.bdaniel.loyscan.testing.aBundle
import app.bdaniel.loyscan.testing.aPassFile
import app.bdaniel.loyscan.testing.aPassOf
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlin.random.Random

/** Reading a Wallet pass's barcode (#22). Every pass here is made up. */
class WalletPassTest {

    /** The scan alone: most tests here are about it. */
    private fun readPass(input: InputStream, languages: List<String> = emptyList()) = readPassFile(input, languages).scan

    private fun read(file: ByteArray) = readPass(ByteArrayInputStream(file))

    private fun readJson(passJson: String) = read(aPassFile(passJson))

    private fun found(content: String, format: BarcodeFormat) = PassScan.Found(ScannedBarcode(content, format))

    /** The details of a pass with [fields] (JSON members) beside a Code 128 barcode, read for [languages]. */
    private fun detailsOf(
        fields: String,
        languages: List<String> = emptyList(),
        strings: List<Pair<String, ByteArray>> = emptyList(),
    ): PassDetails {
        val passJson = """{"barcode":{"format":"PKBarcodeFormatCode128","message":"1"},$fields}"""
        return (readPass(ByteArrayInputStream(aPassFile(passJson, after = strings)), languages) as PassScan.Found).details
    }

    private fun stringsFile(language: String, vararg entries: Pair<String, String>) =
        "$language.lproj/pass.strings" to entries.joinToString("\n") { (key, value) -> """"$key" = "$value";""" }.toByteArray()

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
        assertThat(readJson("""{"serialNumber":"Example"}""")).isEqualTo(PassScan.NoBarcode())
        assertThat(readJson("""{"barcodes":[],"barcode":{"format":"PKBarcodeFormatQR","message":""}}"""))
            .isEqualTo(PassScan.NoBarcode())
        assertThat(readJson("""{"barcodes":"none","barcode":7}""")).isEqualTo(PassScan.NoBarcode())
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
    fun theNameColourAndLabel_areRead_asWritten() { // #22 slice 2
        val details = detailsOf(""""organizationName":"Example Market","backgroundColor":"rgb(30, 90, 168)","description":"Rewards card"""")

        assertThat(details).isEqualTo(PassDetails(name = "Example Market", color = "#1E5AA8", label = "Rewards card"))
    }

    @Test
    fun aPassWithoutThem_hasNoDetails() {
        assertThat(detailsOf(""""serialNumber":"7"""")).isEqualTo(PassDetails())
    }

    @Test
    fun theTexts_areTrimmed_andABlankOneIsAbsent() {
        val details = detailsOf(""""organizationName":"  Example  ","description":"   """")

        assertThat(details.name).isEqualTo("Example")
        assertThat(details.label).isNull()
    }

    @Test
    fun theName_isCutTo100Characters_andTheLabelTo500() {
        val details = detailsOf(""""organizationName":"${"n".repeat(101)}","description":"${"d".repeat(501)}"""")

        assertThat(details.name).isEqualTo("n".repeat(100))
        assertThat(details.label).isEqualTo("d".repeat(500))
    }

    @Test
    fun aCut_doesNotSplitACharacterInTwo() { // an emoji is two UTF-16 units
        val details = detailsOf(""""organizationName":"${"n".repeat(99)}\uD83D\uDE00tail"""")

        assertThat(details.name).isEqualTo("n".repeat(99))
    }

    @Test
    fun aRgbBackgroundColour_isItsHex_andAnythingElseIsAbsent() {
        fun colourOf(value: String?) =
            detailsOf(value?.let { """"backgroundColor":"$it"""" } ?: """"serialNumber":"7"""").color

        assertThat(colourOf("rgb(30, 90, 168)")).isEqualTo("#1E5AA8")
        assertThat(colourOf("rgb(198,40,40)")).isEqualTo("#C62828")
        assertThat(colourOf(" rgb( 0 , 0 , 0 ) ")).isEqualTo("#000000")
        assertThat(colourOf("rgb(300,0,0)")).isNull()
        assertThat(colourOf("#1E5AA8")).isNull()
        assertThat(colourOf("rgba(1,2,3,0.5)")).isNull()
        assertThat(colourOf("rgb(1,2)")).isNull()
        assertThat(colourOf(null)).isNull()
    }

    @Test
    fun theTexts_areLookedUpInThePhonesLanguage() { // the issue's example
        val hu = stringsFile("hu", "DESC" to "Törzsvásárlói kártya", "ORG" to "Példa Bolt")

        val inHungarian = detailsOf(""""organizationName":"ORG","description":"DESC"""", listOf("hu-HU"), listOf(hu))
        val inGerman = detailsOf(""""organizationName":"ORG","description":"DESC"""", listOf("de"), listOf(hu))

        assertThat(inHungarian.label).isEqualTo("Törzsvásárlói kártya")
        assertThat(inHungarian.name).isEqualTo("Példa Bolt")
        assertThat(inGerman.label).isEqualTo("DESC")
        assertThat(inGerman.name).isEqualTo("ORG")
    }

    @Test
    fun aKeyNoFileHas_isTheTextAsWritten() {
        val details = detailsOf(""""description":"Rewards"""", listOf("hu"), listOf(stringsFile("hu", "DESC" to "Kártya")))

        assertThat(details.label).isEqualTo("Rewards")
    }

    @Test
    fun aFullTag_winsOverItsBareLanguage() {
        val strings = listOf(stringsFile("pt", "DESC" to "Cartão (pt)"), stringsFile("pt-BR", "DESC" to "Cartão (BR)"))

        assertThat(detailsOf(""""description":"DESC"""", listOf("pt-BR"), strings).label).isEqualTo("Cartão (BR)")
        assertThat(detailsOf(""""description":"DESC"""", listOf("pt-PT"), strings).label).isEqualTo("Cartão (pt)")
    }

    @Test
    fun thePhonesLanguages_areTriedInOrder_untilAFileHasTheKey() { // the owner's choice: the first file with the key
        val strings = listOf(stringsFile("de", "OTHER" to "x"), stringsFile("hu", "DESC" to "Kártya"), stringsFile("en", "DESC" to "Card"))

        assertThat(detailsOf(""""description":"DESC"""", listOf("de", "hu", "en"), strings).label).isEqualTo("Kártya")
        assertThat(detailsOf(""""description":"DESC"""", listOf("en", "hu"), strings).label).isEqualTo("Card")
    }

    @Test
    fun aTagWithAScriptAndRegion_matchesItsLanguageAndScriptFolder() { // review of #22 slice 2: zh-Hans-CN on Android
        val strings = listOf(stringsFile("zh-Hans", "DESC" to "会员卡"), stringsFile("zh", "DESC" to "plain"))

        assertThat(detailsOf(""""description":"DESC"""", listOf("zh-Hans-CN"), strings).label).isEqualTo("会员卡")
    }

    @Test
    fun aFolderName_matchesIgnoringCase_withAnUnderscoreForTheHyphen() {
        val strings = listOf(stringsFile("PT_br", "DESC" to "Cartão"))

        assertThat(detailsOf(""""description":"DESC"""", listOf("pt-BR"), strings).label).isEqualTo("Cartão")
    }

    @Test
    fun aTranslation_isTrimmedCutAndBlankAbsent_too() {
        val strings = listOf(stringsFile("hu", "ORG" to "  Bolt  ", "DESC" to "  ", "LONG" to "x".repeat(600)))

        val details = detailsOf(""""organizationName":"ORG","description":"DESC"""", listOf("hu"), strings)
        val long = detailsOf(""""description":"LONG"""", listOf("hu"), strings)

        assertThat(details.name).isEqualTo("Bolt")
        assertThat(details.label).isNull()
        assertThat(long.label).isEqualTo("x".repeat(500))
    }

    @Test
    fun aStringsFileOver1MiB_isIgnored_andThePassStillRead() {
        val big = "hu.lproj/pass.strings" to (""""DESC" = "Kártya";""" + " ".repeat(1_048_576)).toByteArray()

        assertThat(detailsOf(""""description":"DESC"""", listOf("hu"), listOf(big)).label).isEqualTo("DESC")
    }

    @Test
    fun aStringsFileInADeeperFolder_isNotThePasses() {
        val nested = "x/hu.lproj/pass.strings" to """"DESC" = "Kártya";""".toByteArray()

        assertThat(detailsOf(""""description":"DESC"""", listOf("hu"), listOf(nested)).label).isEqualTo("DESC")
    }

    @Test
    fun aPassWithoutAUsableBarcode_stillHasItsDetails() {
        val scan = readJson("""{"organizationName":"Example","backgroundColor":"rgb(198,40,40)","description":"Rewards"}""")

        assertThat(scan).isEqualTo(PassScan.NoBarcode(PassDetails("Example", "#C62828", "Rewards")))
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
            val head = """{"barcode":{"format":"PKBarcodeFormatQR","message":"9"},"serialNumber":""""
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

    @Test
    fun theLogos_areTheTopLevelLogoFiles_largestScaleFirst() { // #22 slice 3, whatever their order in the zip
        val file = aPassFile(
            after = listOf(
                "logo.png" to "1x".toByteArray(),
                "logo@3x.png" to "3x".toByteArray(),
                "strip.png" to "strip".toByteArray(),
                "logo@2x.png" to "2x".toByteArray(),
            ),
        )

        val logos = readPassFile(ByteArrayInputStream(file)).logos

        assertThat(logos.map { it.decodeToString() }).containsExactly("3x", "2x", "1x").inOrder()
    }

    @Test
    fun aLogoInALanguageFolderOrAnotherFolder_isIgnored() { // #22 slice 3
        val file = aPassFile(
            after = listOf(
                "en.lproj/logo.png" to "en".toByteArray(),
                "images/logo@2x.png" to "images".toByteArray(),
                "icon.png" to "icon".toByteArray(),
            ),
        )

        assertThat(readPassFile(ByteArrayInputStream(file)).logos).isEmpty()
    }

    @Test
    fun aLogoOverItsCap_isIgnoredForTheNext_andThePassStillRead() { // #22 slice 3: 1 MiB each
        val file = aPassFile(
            after = listOf(
                "logo@3x.png" to ByteArray(MAX_PASS_LOGO_BYTES + 1),
                "logo@2x.png" to ByteArray(MAX_PASS_LOGO_BYTES) { 2 },
            ),
        )

        val read = readPassFile(ByteArrayInputStream(file))

        assertThat(read.logos.map { it.size to it.first() }).containsExactly(1_048_576 to 2.toByte())
        assertThat(read.scan).isEqualTo(found("123", BarcodeFormat.CODE_128))
    }

    @Test
    fun aFileThatIsNotAPass_hasNoLogos() { // #22 slice 3
        val file = aPassFile(passJson = null, after = listOf("logo.png" to "1x".toByteArray()))

        val read = readPassFile(ByteArrayInputStream(file))

        assertThat(read.scan).isEqualTo(PassScan.NotAPass)
        assertThat(read.logos).isEmpty()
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

    // A bundle (`.pkpasses`, #22 slice 4): a zip of passes, told from a pass by what it holds.

    private fun bundled(message: String?, details: PassDetails = PassDetails()) =
        BundledPass(message?.let { ScannedBarcode(it, BarcodeFormat.CODE_128) }, details)

    @Test
    fun aBundle_isItsPasses_inTheZipsOrder() {
        val file = aBundle(
            "b.pkpass" to aPassOf("2", """"organizationName":"Second Shop""""),
            "a.pkpass" to aPassOf(null, """"description":"First label""""),
        )

        assertThat(read(file)).isEqualTo(
            PassScan.Bundle(listOf(bundled("2", PassDetails(name = "Second Shop")), bundled(null, PassDetails(label = "First label"))))
        )
    }

    @Test
    fun aBundlesPasses_areReadInThePhonesLanguages() {
        val hungarian = stringsFile("hu", "DESC" to "Törzsvásárlói kártya")
        val file = aBundle(
            "a.pkpass" to aPassOf("1", """"description":"DESC"""", files = listOf(hungarian)),
            "b.pkpass" to aPassOf("2"),
        )

        val scan = readPass(ByteArrayInputStream(file), languages = listOf("hu-HU")) as PassScan.Bundle

        assertThat(scan.passes.first().details.label).isEqualTo("Törzsvásárlói kártya")
    }

    @Test
    fun onlyTopLevelPkpassEntriesThatArePasses_areABundlesPasses_inAnyLetterCase() {
        val file = aBundle(
            "junk.pkpass" to "not a zip".toByteArray(),
            "A.PKPASS" to aPassOf("1"),
            "nested.pkpass" to aBundle("x.pkpass" to aPassOf("8"), "y.pkpass" to aPassOf("9")),
            "pass.zip" to aPassOf("7"),
            "folder/c.pkpass" to aPassOf("6"),
            "manifest.json" to "{}".toByteArray(),
            "b.pkpass" to aPassOf("2"),
        )

        assertThat(read(file)).isEqualTo(PassScan.Bundle(listOf(bundled("1"), bundled("2"))))
    }

    @Test
    fun aBundle_listsItsFirst20Passes_countingOnlyPasses() {
        val entries = (1..21).flatMap { n -> listOf("junk$n.pkpass" to "junk".toByteArray(), "pass$n.pkpass" to aPassOf("$n")) }
        val file = aBundle(*entries.toTypedArray())

        assertThat(read(file)).isEqualTo(PassScan.Bundle((1..20).map { bundled("$it") }))
    }

    @Test
    fun aBundleOfOnePass_isThatPass_withItsLogos() {
        val file = aBundle(
            "junk.pkpass" to "junk".toByteArray(),
            "a.pkpass" to aPassOf("1", """"organizationName":"Shop"""", files = listOf("logo.png" to "1x".toByteArray())),
        )

        val read = readPassFile(ByteArrayInputStream(file))

        assertThat(read.scan).isEqualTo(found("1", BarcodeFormat.CODE_128).copy(details = PassDetails(name = "Shop")))
        assertThat(read.logos.map { it.decodeToString() }).containsExactly("1x")
    }

    @Test
    fun aBundleWithoutAPass_isNotAPass() {
        assertThat(read(aBundle())).isEqualTo(PassScan.NotAPass)
        assertThat(read(aBundle("junk.pkpass" to "junk".toByteArray(), "manifest.json" to "{}".toByteArray())))
            .isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun eachOfABundlesPasses_hasItsOwnLogos() {
        val file = aBundle(
            "a.pkpass" to aPassOf("1", files = listOf("logo.png" to "a1x".toByteArray(), "logo@2x.png" to "a2x".toByteArray())),
            "b.pkpass" to aPassOf("2"),
            "c.pkpass" to aPassOf("3", files = listOf("logo.png" to "c1x".toByteArray())),
        )

        val read = readPassFile(ByteArrayInputStream(file))

        assertThat(read.logos).isEmpty()
        assertThat(read.bundledLogos.map { logos -> logos.map { it.decodeToString() } })
            .containsExactly(listOf("a2x", "a1x"), emptyList<String>(), listOf("c1x")).inOrder()
    }

    @Test
    fun aBundlesLogos_keptPast10MiB_areDropped_andThePassStillListed() {
        // Zeroed logos compress to almost nothing, so each pass and the bundle are small; 3 MiB of logos a pass.
        val logos = listOf("logo@3x.png", "logo@2x.png", "logo.png").map { it to ByteArray(MAX_PASS_LOGO_BYTES) }
        val file = aBundle(*(1..4).map { "p$it.pkpass" to aPassOf("$it", files = logos) }.toTypedArray())

        val read = readPassFile(ByteArrayInputStream(file))

        assertThat(read.scan).isEqualTo(PassScan.Bundle((1..4).map { bundled("$it") }))
        assertThat(read.bundledLogos.map { it.size }).containsExactly(3, 3, 3, 0).inOrder()
    }

    @Test
    fun aPassHoldingAPkpassEntry_isThatPass_wherever_itsPassJsonIs() {
        val inner = "inner.pkpass" to aPassOf("9")

        assertThat(read(aPassFile(after = listOf(inner)))).isEqualTo(found("123", BarcodeFormat.CODE_128))
        assertThat(read(aPassFile(before = listOf(inner, "other.pkpass" to aPassOf("8")))))
            .isEqualTo(found("123", BarcodeFormat.CODE_128))
    }

    @Test
    fun aBundledPassOverItsOwnCaps_isSkipped_andTheRestRead() {
        val bomb = aPassOf("9", files = listOf("strip.png" to ByteArray(11 * 1_048_576)))
        val file = aBundle("a.pkpass" to aPassOf("1"), "bomb.pkpass" to bomb, "b.pkpass" to aPassOf("2"))

        assertThat(file.size).isLessThan(1_048_576)
        assertThat(read(file)).isEqualTo(PassScan.Bundle(listOf(bundled("1"), bundled("2"))))
    }

    @Test
    fun aBundlesPasses_inflatingPast10MiBTogether_isNotAPass_thoughEachIsUnderItsCaps() {
        // Stored, each pass file is 4 MiB of zeros: under its own caps, and the bundle's zip squeezes it to almost nothing.
        fun bigPass(message: String) = aPassOf(message, files = listOf("strip.png" to ByteArray(4 * 1_048_576)), stored = true)

        val two = aBundle("a.pkpass" to bigPass("1"), "b.pkpass" to bigPass("2"))
        val three = aBundle("a.pkpass" to bigPass("1"), "b.pkpass" to bigPass("2"), "c.pkpass" to bigPass("3"))

        assertThat(three.size).isLessThan(1_048_576)
        assertThat(read(two)).isEqualTo(PassScan.Bundle(listOf(bundled("1"), bundled("2"))))
        assertThat(read(three)).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aBundleWhoseLastEntryEndsJustPastTheInflateCap_isNotAPass() { // review of #22 slice 4: not a shorter list
        fun stored(filler: Int) = aPassOf("1", files = listOf("strip.png" to ByteArray(filler)), stored = true)
        // A pass's file is its filler plus a fixed overhead: grow it to 10 MiB less 10 bytes, under its own caps. The
        // 20-byte entry after it, read whole in one read, ends 10 bytes past the bundle's cap: nothing is left to drain.
        val sized = stored(1_048_576)
        val first = stored(1_048_576 + (10 * 1_048_576 - 10 - sized.size))
        assertThat(first.size).isEqualTo(10 * 1_048_576 - 10)

        assertThat(read(aBundle("a.pkpass" to first, "b.pkpass" to ByteArray(20)))).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aBundledEntryWithATailInflatingPast10MiB_isNotAPass() { // bytes after the pass's own zip ends
        val file = aBundle("a.pkpass" to aPassOf("1") + ByteArray(11 * 1_048_576), "b.pkpass" to aPassOf("2"))

        assertThat(file.size).isLessThan(1_048_576)
        assertThat(read(file)).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aBundleCutOffInsideAPass_isNotAPass() { // not a shorter list
        fun padded(message: String) = aPassOf(message, files = listOf("strip.png" to Random(3).nextBytes(20_000)))
        val file = aBundle("a.pkpass" to padded("1"), "b.pkpass" to padded("2"), "c.pkpass" to padded("3"))
        val third = file.indexOf("c.pkpass".toByteArray())

        assertThat(read(file.copyOf(third + 10_000))).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aBundleOver10MiB_isNotAPass_evenWhenItsLastPassCrossesTheCap() {
        fun random(message: String, seed: Int) = aPassOf(message, files = listOf("strip.png" to Random(seed).nextBytes(4 * 1_048_576)))
        val file = aBundle("a.pkpass" to random("1", 4), "b.pkpass" to random("2", 5), "c.pkpass" to random("3", 6))

        assertThat(file.size).isGreaterThan(10 * 1_048_576)
        assertThat(read(file)).isEqualTo(PassScan.NotAPass)
    }

    @Test(expected = IOException::class)
    fun aBundleWhoseReadFailsMidway_isAnIOException_notANotAPass() {
        val file = aBundle("a.pkpass" to aPassOf("1", files = listOf("strip.png" to Random(7).nextBytes(20_000))), "b.pkpass" to aPassOf("2"))
        val failing = object : InputStream() {
            var position = 0
            override fun read(): Int = if (position < file.size / 2) file[position++].toInt() and 0xFF
            else throw IOException("Network dropped")
        }

        readPass(failing)
    }
}

private fun ByteArray.indexOf(part: ByteArray): Int =
    (0..size - part.size).first { start -> part.indices.all { this[start + it] == part[it] } }
