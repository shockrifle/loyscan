package com.bdaniel.loyscan.ui

import com.bdaniel.loyscan.data.photos.LogoPicture
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The cut that removes a logo's plain background (#252), on tiny pictures written out as literals. The CIE76 distances
 * from white were worked out outside the app (CIELAB, D65), and the ramp's alpha and un-mixed colour by hand from them:
 * `#FFE0E0` is ΔE 14.0843 from white, `#D0D0D0` 16.5178, `#F5F5F5` 3.4625; red 114.6.
 */
class LogoBackgroundTest {

    @Test
    fun theDisc_staysOpaque_andTheCornersTurnTransparent() {
        val cut = backgroundCut(DISC)!!.at(10.0)

        assertThat(cut.at(0, 0)).isEqualTo(CLEAR)
        assertThat(cut.at(6, 6)).isEqualTo(CLEAR)
        assertThat(cut.at(1, 1)).isEqualTo(CLEAR)
        assertThat(cut.at(2, 1)).isEqualTo(R)
        assertThat(cut.at(1, 3)).isEqualTo(R)
        assertThat(cut.at(5, 3)).isEqualTo(R)
    }

    @Test
    fun aWhiteDotInsideTheDisc_stays() {
        val cut = backgroundCut(DISC)!!.at(10.0)

        assertThat(cut.at(3, 3)).isEqualTo(W)
    }

    @Test
    fun aPixelInTheRamp_nextToTheCut_getsPartialAlpha_andItsColourUnmixed() {
        // #FFE0E0 is ΔE 14.0843 from white: at tolerance 10, a = 0.40843, alpha round(255 a) = 104, and its colour with
        // white's share taken out, (C − (1 − a) · 255) / a: red 255, green and blue (224 − 150.85) / 0.40843 = 179.
        val picture = DISC.with(1, 1, 0xFFFFE0E0.toInt())

        val cut = backgroundCut(picture)!!.at(10.0)

        assertThat(cut.at(1, 1)).isEqualTo(argb(104, 255, 179, 179))
    }

    @Test
    fun aLightGreyShape_keepsItsInside_andOnlyItsRimSoftens() {
        // #D0D0D0 is ΔE 16.5178 from white, beyond the tolerance of 10: the fill doesn't go into it. Its rim, next to the
        // cut, ramps: a = 0.65178, alpha 166, grey (208 − 0.34822 · 255) / 0.65178 = 183; its middle stays as it is.
        val g = 0xFFD0D0D0.toInt()
        val picture = picture(
            5,
            W, W, W, W, W,
            W, g, g, g, W,
            W, g, g, g, W,
            W, g, g, g, W,
            W, W, W, W, W,
        )

        val cut = backgroundCut(picture)!!.at(10.0)

        assertThat(cut.at(2, 2)).isEqualTo(g)
        assertThat(cut.at(1, 2)).isEqualTo(argb(166, 183, 183, 183))
        assertThat(cut.at(0, 2)).isEqualTo(CLEAR)
    }

    @Test
    fun aRampPixelNotNextToTheCut_isKept() {
        // The pale pixel sits inside the disc, so nothing the fill reached touches it.
        val pale = 0xFFFFE0E0.toInt()
        val picture = DISC.with(3, 3, pale)

        val cut = backgroundCut(picture)!!.at(10.0)

        assertThat(cut.at(3, 3)).isEqualTo(pale)
    }

    @Test
    fun theTolerance_isProbedJustInsideAndOutside() {
        // #F5F5F5 is ΔE 3.4625 from white. At 3.5 it is cut; at 3.4 it is just outside, in the ramp: alpha
        // round(255 · 0.0625 / 10) = 2.
        val near = 0xFFF5F5F5.toInt()
        val picture = DISC.with(0, 3, near)

        assertThat(backgroundCut(picture)!!.at(3.5).at(0, 3)).isEqualTo(CLEAR)
        assertThat(backgroundCut(picture)!!.at(3.4).at(0, 3) ushr 24).isEqualTo(2)
    }

    @Test
    fun aWhiteBoxInsideTransparentBars_isCut() {
        // A wide logo framed zoomed out: clear bars above and below a white box.
        val picture = picture(
            5,
            T, T, T, T, T,
            W, W, W, W, W,
            W, R, R, R, W,
            W, W, W, W, W,
            T, T, T, T, T,
        )

        val cut = backgroundCut(picture)!!.at(10.0)

        assertThat(cut.pixels.toList()).containsExactly(
            T, T, T, T, T,
            T, T, T, T, T,
            T, R, R, R, T,
            T, T, T, T, T,
            T, T, T, T, T,
        ).inOrder()
    }

    @Test
    fun theFill_passesThroughClearPixels() {
        // The white below the clear notch is reached only through it.
        val picture = picture(
            5,
            W, W, T, W, W,
            W, R, T, R, W,
            W, R, W, R, W,
            W, R, R, R, W,
            W, W, W, W, W,
        )

        val cut = backgroundCut(picture)!!.at(10.0)

        assertThat(cut.at(2, 2)).isEqualTo(CLEAR)
    }

    @Test
    fun theBackground_isTheMostCommonEdgeColour_evenWithoutAMajority() {
        // Along the edge: 7 white, 5 blue, 4 green. White is cut, the rest stays.
        val b = 0xFF0000FF.toInt()
        val g = 0xFF00FF00.toInt()
        val picture = picture(
            5,
            W, W, W, W, b,
            W, R, R, R, b,
            W, R, R, R, b,
            g, R, R, R, b,
            g, g, g, W, b,
        )

        val cut = backgroundCut(picture)!!.at(10.0)

        assertThat(cut.at(0, 0)).isEqualTo(CLEAR)
        assertThat(cut.at(3, 4)).isEqualTo(CLEAR)
        assertThat(cut.at(4, 0)).isEqualTo(b)
        assertThat(cut.at(0, 4)).isEqualTo(g)
    }

    @Test
    fun theBackground_isJudgedByOpaqueEdgePixels() {
        // Five half-clear red pixels along the edge outnumber three opaque white ones; the opaque white is the background.
        val r = 0x80FF0000.toInt()
        val picture = picture(
            3,
            r, r, r,
            W, R, W,
            r, r, W,
        )

        val cut = backgroundCut(picture)!!.at(10.0)

        assertThat(cut.at(0, 1)).isEqualTo(CLEAR)
        assertThat(cut.at(0, 0)).isEqualTo(r)
    }

    @Test
    fun aLogoWhoseBoxEdgeIsMostlyClear_isCutAllTheSame() {
        // Twelve of its box's sixteen edge pixels are clear; the four opaque ones are white, so white is cut.
        val picture = picture(
            5,
            T, T, W, T, T,
            T, W, W, W, T,
            W, W, R, W, W,
            T, W, W, W, T,
            T, T, W, T, T,
        )

        val cut = backgroundCut(picture)!!.at(10.0)

        for (y in 0 until 5) for (x in 0 until 5) {
            assertThat(cut.at(x, y)).isEqualTo(if (x == 2 && y == 2) R else CLEAR)
        }
    }

    @Test
    fun aSingleColourLogoOnTransparency_isCutToNothing() {
        // Its own colour is the only opaque one on its box's edge, so it is taken as the background (owner's choice:
        // the preview shows it, and Cancel or Undo keeps the logo).
        val picture = picture(
            3,
            T, R, T,
            R, R, R,
            T, R, T,
        )

        val cut = backgroundCut(picture)!!.at(10.0)

        assertThat(cut.pixels.toList()).containsExactlyElementsIn(List(9) { CLEAR })
    }

    @Test
    fun aFullyClearPicture_hasNoCut() {
        assertThat(backgroundCut(picture(2, T, T, T, T))).isNull()
    }

    @Test
    fun theCut_leavesThePictureItCameFromAsItWas() {
        val pixels = DISC.pixels.copyOf()

        backgroundCut(DISC)!!.at(10.0)

        assertThat(DISC.pixels.toList()).isEqualTo(pixels.toList())
    }

    private companion object {
        const val W = 0xFFFFFFFF.toInt()
        const val R = 0xFFFF0000.toInt()
        const val T = 0
        const val CLEAR = 0

        /** A red disc on white, with a white dot in its middle. */
        val DISC = picture(
            7,
            W, W, W, W, W, W, W,
            W, W, R, R, R, W, W,
            W, R, R, R, R, R, W,
            W, R, R, W, R, R, W,
            W, R, R, R, R, R, W,
            W, W, R, R, R, W, W,
            W, W, W, W, W, W, W,
        )

        fun picture(width: Int, vararg pixels: Int) = LogoPicture(width, pixels.size / width, pixels)

        fun LogoPicture.at(x: Int, y: Int) = pixels[y * width + x]

        fun LogoPicture.with(x: Int, y: Int, pixel: Int) =
            LogoPicture(width, height, pixels.copyOf().also { it[y * width + x] = pixel })

        fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
