package app.bdaniel.loyscan.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.bdaniel.loyscan.CustomStoreViewModel
import app.bdaniel.loyscan.testing.contrastRatio
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class BrandColorTest {

    @Test
    fun textOnEveryStoreColour_meetsFourAndAHalfToOne() { // #340: a pin, white and black included
        for (swatch in CustomStoreViewModel.COLORS) {
            val colour = Color(0xFF000000 or swatch.hex.substring(1).toLong(16))
            assertWithMessage(swatch.hex).that(contrastRatio(colour.contrastingTextColor(), colour)).isAtLeast(4.5)
        }
    }

    @Test
    fun aColour_blendsIntoASurface_underOneAndAHalfToOne() { // #340; ratios worked out outside the app
        assertThat(Color.White.blendsInto(Color(0xFFFEF7FF))).isTrue() // 1.05:1, the light theme's surface
        assertThat(Color.Black.blendsInto(Color(0xFF141218))).isTrue() // 1.13:1, the dark theme's surface
        assertThat(Color(0xFF5D4037).blendsInto(Color(0xFF141218))).isFalse() // brown, 2.0:1
        assertThat(Color(0xFF1E5AA8).blendsInto(Color.White)).isFalse() // blue, 6.5:1
        assertThat(Color(0xFFD3D3D3).blendsInto(Color.White)).isTrue() // 1.497:1, just under
        assertThat(Color(0xFFD2D2D2).blendsInto(Color.White)).isFalse() // 1.512:1, just over
    }

    @Test
    fun onTheDefaultThemes_onlyWhiteOnLightAndBlackOnDark_blend() { // #340: the other store colours look as before
        fun blending(surface: Color) = CustomStoreViewModel.COLORS.map { it.hex }
            .filter { Color(0xFF000000 or it.substring(1).toLong(16)).blendsInto(surface) }

        assertThat(blending(lightColorScheme().surface)).containsExactly("#FFFFFF")
        assertThat(blending(darkColorScheme().surface)).containsExactly("#000000")
    }

    @Test
    fun textOnADarkColour_isWhite() {
        assertThat(Color(0xFF00539F).contrastingTextColor()).isEqualTo(Color.White)
    }

    @Test
    fun textOnALightColour_isBlack() {
        assertThat(Color(0xFFFFD700).contrastingTextColor()).isEqualTo(Color.Black)
    }

    @Test
    fun textOnAMidGrey_isBlack_whichContrastsMoreThanWhite() {
        // Luminance ≈ 0.18: contrast 4.7:1 with black, 4.5:1 with white.
        assertThat(Color(0xFF777777).contrastingTextColor()).isEqualTo(Color.Black)
    }

    @Test
    fun whiteText_onThePhotoLabelScrim_readsOnAWhitePhoto() { // review of #10: a gradient left it at about 2.5:1
        val behindTheText = PHOTO_LABEL_SCRIM.compositeOver(Color.White)

        // WCAG AA for normal text.
        assertThat(1.05f / (behindTheText.luminance() + 0.05f)).isAtLeast(4.5f)
    }
}
