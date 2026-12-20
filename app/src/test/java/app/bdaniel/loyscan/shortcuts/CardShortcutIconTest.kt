package app.bdaniel.loyscan.shortcuts

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import kotlin.math.hypot

/**
 * A launcher shortcut's icon (#23): the store's brand colour with its initials in the contrasting colour, as a plain
 * widget tile, the initials inside the adaptive icon's safe zone (the 66dp circle in the middle of its 108dp).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real pixels
class CardShortcutIconTest {

    @Test
    fun theIcon_isAnAdaptiveIconsFullSize_atTheScreensDensity() {
        val icon = cardShortcutBitmap(aShortcut(), density = 2.75f)

        assertThat(icon.width).isEqualTo(297) // 108dp × 2.75
        assertThat(icon.height).isEqualTo(297)
    }

    @Test
    fun theIcon_isFilledWithTheBrandColour() {
        val icon = cardShortcutBitmap(aShortcut(color = "#336699"), density = 1f)

        assertThat(icon.getPixel(2, 2)).isEqualTo(0xFF336699.toInt())
        assertThat(icon.getPixel(105, 105)).isEqualTo(0xFF336699.toInt())
    }

    @Test
    fun anEmptyOrMalformedBrandColour_isTheWidgetsNeutralGrey() {
        for (color in listOf("", "#zz")) {
            assertThat(cardShortcutBitmap(aShortcut(color = color), density = 1f).getPixel(2, 2))
                .isEqualTo(0xFF5A5A66.toInt())
        }
    }

    @Test
    fun theInitials_areWhiteOnADarkBrandColour() {
        val icon = cardShortcutBitmap(aShortcut(color = "#336699"), density = 2f)

        assertThat(icon.countInside(WHITE)).isGreaterThan(50)
        assertThat(icon.countInside(BLACK)).isEqualTo(0)
    }

    @Test
    fun theInitials_areBlackOnALightBrandColour() {
        val icon = cardShortcutBitmap(aShortcut(color = "#FFEE88"), density = 2f)

        assertThat(icon.countInside(BLACK)).isGreaterThan(50)
        assertThat(icon.countInside(WHITE)).isEqualTo(0)
    }

    @Test
    fun theInitials_stayInsideTheSafeZone() {
        // "WM" is about as wide as two letters get.
        val icon = cardShortcutBitmap(aShortcut(color = "#336699", initials = "WM"), density = 2f)

        assertThat(icon.countInside(WHITE)).isGreaterThan(50)
        var outside = 0
        icon.forEachPixel { x, y, pixel -> if (pixel != 0xFF336699.toInt() && !inSafeZone(icon, x, y)) outside++ }
        assertThat(outside).isEqualTo(0)
    }

    private fun aShortcut(color: String = "#336699", initials: String = "BM") =
        CardShortcut(cardId = "id", color = color, initials = initials, shortLabel = "Big Market", longLabel = "Big Market")

    /** The pixels in the safe zone of exactly [color]. */
    private fun Bitmap.countInside(color: Int): Int {
        var count = 0
        forEachPixel { x, y, pixel -> if (pixel == color && inSafeZone(this, x, y)) count++ }
        return count
    }

    private fun inSafeZone(icon: Bitmap, x: Int, y: Int): Boolean {
        val centre = icon.width / 2.0
        return hypot(x + 0.5 - centre, y + 0.5 - centre) <= icon.width * 33.0 / 108
    }

    private fun Bitmap.forEachPixel(action: (Int, Int, Int) -> Unit) {
        for (y in 0 until height) for (x in 0 until width) action(x, y, getPixel(x, y))
    }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
    }
}
