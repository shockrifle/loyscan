package app.bdaniel.loyscan.ui.barcode

import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import com.google.common.truth.Truth.assertThat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Test

/** "Show as QR" (#25 slice 2): a card's link as a QR code, at error correction L. */
class CardLinkQrCodeTest {

    private val store = aStore(id = "hu-example", name = "Example", color = "#112233", cardNumberRule = null)

    @Test
    fun aCardsLink_isDrawnAsAQrCode_thatReadsBackAsTheLink() {
        val link = CardLink.of(aLoyaltyCard(store = store, label = "Mine", number = "1234"))!!

        val code = cardLinkQrCode(link)!!

        assertThat(code.format).isEqualTo(BarcodeFormat.QR_CODE)
        assertThat(decode(code)).isEqualTo(link)
    }

    @Test
    fun aLinkOnlyLevelLHolds_stillFits() {
        // Level M holds at most 2,331 bytes at version 40, level L 2,953.
        val link = linkWithNumberOf(1_900)
        assertThat(link.length).isIn(2_332..2_953)

        assertThat(decode(cardLinkQrCode(link)!!)).isEqualTo(link)
    }

    @Test
    fun aLinkOverAQrCodesCapacity_hasNoQrCode() {
        val link = linkWithNumberOf(2_300)
        assertThat(link.length).isGreaterThan(2_953)

        assertThat(cardLinkQrCode(link)).isNull()
    }

    private fun linkWithNumberOf(digits: Int): String =
        CardLink.of(aLoyaltyCard(store = store, number = "7".repeat(digits), barcodeFormat = BarcodeFormat.QR_CODE))!!

    private fun decode(code: EncodedBarcode): String {
        val scale = 2
        val side = code.width * scale
        val pixels = IntArray(side * side) { i ->
            if (code[(i % side) / scale, (i / side) / scale]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))
        return QRCodeReader().decode(bitmap, mapOf(DecodeHintType.TRY_HARDER to true)).text
    }
}
