package app.bdaniel.loyscan.data.pass

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** A Wallet pass's `pass.strings` (#22): Apple's `.strings` format, as a pass ships it. Every value here is made up. */
class PassStringsTest {

    @Test
    fun keysAndValues_inUtf8_withoutAByteOrderMark() {
        val strings = parsePassStrings(""""ORG" = "Példa Bolt";
"DESC" = "Törzsvásárlói kártya";""".toByteArray(Charsets.UTF_8))

        assertThat(strings).containsExactly("ORG", "Példa Bolt", "DESC", "Törzsvásárlói kártya")
    }

    @Test
    fun utf8WithAByteOrderMark_isRead() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + """"A" = "á";""".toByteArray(Charsets.UTF_8)

        assertThat(parsePassStrings(bytes)).containsExactly("A", "á")
    }

    @Test
    fun utf16_ineitherByteOrder_withItsByteOrderMark_isRead() {
        val text = """"DESC" = "Kártya";"""
        val littleEndian = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
        val bigEndian = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE)

        assertThat(parsePassStrings(littleEndian)).containsExactly("DESC", "Kártya")
        assertThat(parsePassStrings(bigEndian)).containsExactly("DESC", "Kártya")
    }

    @Test
    fun escapes_areDecoded() {
        val strings = parsePassStrings(
            """"Q" = "a \"b\" c"; "B" = "back\\slash"; "N" = "one\ntwo"; "T" = "a\tb"; "U" = "\U00E9\u00e1"; "R" = "a\rb";"""
                .toByteArray()
        )

        assertThat(strings).containsExactly(
            "Q", "a \"b\" c",
            "B", "back\\slash",
            "N", "one\ntwo",
            "T", "a\tb",
            "U", "éá",
            "R", "a\rb",
        ).inOrder()
    }

    @Test
    fun comments_andWhitespace_areSkipped() {
        val strings = parsePassStrings(
            """/* The issuer's name */
"ORG" = "Example";   // shown on the front
/* multi
   line */ "DESC"="Card" ;
""".toByteArray()
        )

        assertThat(strings).containsExactly("ORG", "Example", "DESC", "Card")
    }

    @Test
    fun aMalformedEntry_endsTheFile_keepingTheEntriesBeforeIt() {
        val strings = parsePassStrings(""""A" = "1"; "B" = 2; "C" = "3";""".toByteArray())

        assertThat(strings).containsExactly("A", "1")
    }

    @Test
    fun anEmptyOrUnterminatedFile_givesWhatItCompleted() {
        assertThat(parsePassStrings(ByteArray(0))).isEmpty()
        assertThat(parsePassStrings(""""A" = "1"; "B" = "unterminated""".toByteArray())).containsExactly("A", "1")
        assertThat(parsePassStrings(""""A" = "1" /* no semicolon""".toByteArray())).isEmpty()
    }
}
