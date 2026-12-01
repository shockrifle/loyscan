package com.bdaniel.loyscan.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bdaniel.loyscan.ui.CARD_ASPECT_RATIO
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The widget's tiles as a home screen lays them out (#216): its real RemoteViews for the layout a launcher picks, shown
 * at the widget's real width ([WidgetRender]). Most tests at 1x also draw what they
 * measured into `app/build/outputs/widget-renders/`, for a person to look at.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardWidgetRenderTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val tiles = listOf(
        WidgetTile("c1", "#1E5AA8", "TE", "Tesco", "Gold", logo = "tesco.png"),
        WidgetTile("c2", "#D32F2F", "AL", "Aldi", "Family"),
        WidgetTile("c3", "#2E7D32", "SP", "Spar", label = null),
        // #185: a photo of another shape than the tile (a tall one) must not make its tile taller.
        WidgetTile("c4", "#6A1B9A", "LI", "Lidl", "Plus", photo = "lidl-front.png"),
    )

    private val pictures = mapOf(
        "tesco.png" to Bitmap.createBitmap(300, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) },
        "lidl-front.png" to Bitmap.createBitmap(100, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) },
    )

    private val widget = WidgetRender(context) { CardWidgetContent(tiles, pictures) }

    @Test
    fun aLayoutShownInAWidgetOfItsOwnWidth_hasCardTilesFillingTheirCells_inOneColumn() {
        val rendered = widget.show(layoutWidth = 205.dp, realWidth = 205.dp).also { it.savePng("layout-205-at-205") }

        // A 205dp widget: one column, a 201dp cell, a 197dp tile at the card's ratio.
        assertThat(rendered.tiles).hasSize(4)
        for (tile in rendered.tiles) {
            assertWithMessage(tile.description).that(tile.width).isWithin(rendered.pixel).of(197f)
            assertWithMessage(tile.description).that(tile.height).isWithin(rendered.pixel).of(197f / CARD_ASPECT_RATIO)
        }
    }

    @Test
    fun aLayoutShownInAWidgetOfItsOwnWidth_hasCardTilesFillingTheirCells_inTwoColumns() {
        val rendered = widget.show(layoutWidth = 286.dp, realWidth = 286.dp).also { it.savePng("layout-286-at-286") }

        // A 286dp widget: two columns of 141dp cells, 137dp tiles at the card's ratio, side by side.
        val (first, second) = rendered.tiles
        assertThat(rendered.tiles).hasSize(4)
        assertThat(second.top).isWithin(rendered.pixel).of(first.top)
        for (tile in rendered.tiles) {
            assertWithMessage(tile.description).that(tile.width).isWithin(rendered.pixel).of(137f)
            assertWithMessage(tile.description).that(tile.height).isWithin(rendered.pixel).of(137f / CARD_ASPECT_RATIO)
        }
    }

    @Test
    fun aLayoutShownInANarrowerWidget_fillsTheRealWidth() { // the mismatch the issue saw on a phone
        val rendered = widget.show(layoutWidth = 205.dp, realWidth = 150.dp).also { it.savePng("layout-205-at-150") }

        for (tile in rendered.tiles) assertWithMessage(tile.description).that(tile.width).isWithin(rendered.pixel).of(142f)
    }

    @Test
    fun aLayoutShownInANarrowerWidget_keepsTheCardsRatioAtTheRealWidth() { // #216: its height was the layout's
        val rendered = widget.show(layoutWidth = 205.dp, realWidth = 150.dp)

        for (tile in rendered.tiles) {
            assertWithMessage(tile.description).that(tile.height).isWithin(rendered.pixel).of(142f / CARD_ASPECT_RATIO)
        }
    }

    @Test
    fun aLauncherPickingTheLayoutForTheWidgetsWidth_showsSquareTilesBelow120dp_andCardTilesFrom120dp() { // #216
        assertSquareBelow120dp_cardFrom120dp(SWEEP)
    }

    @Test
    @Config(qualifiers = "440dpi") // a phone's 2.75 density: tiles are whole pixels, the sizes in dp are not
    fun atAPhonesDensity_tilesAreSquareBelow120dp_andCardTilesFrom120dp() { // #216
        assertSquareBelow120dp_cardFrom120dp(SWEEP + PHONE_ROUNDING_WIDTHS)
    }

    @Test
    fun aLayoutMadeForAnotherWidth_keepsItsShape_atTheRealWidth() { // #216: the layout picks the shape, not the size
        // A launcher that picks the 128dp layout for a 115dp widget gives low card tiles; one that keeps the 110dp
        // layout in a 200dp widget gives large square ones. Either way the size is the real width's.
        val card = widget.show(layoutWidth = 128.dp, realWidth = 115.dp).also { it.savePng("layout-128-at-115") }
        for (tile in card.tiles) {
            assertWithMessage(tile.description).that(tile.width).isWithin(card.pixel).of(107f)
            assertWithMessage(tile.description).that(tile.height).isWithin(2 * card.pixel).of(107f / CARD_ASPECT_RATIO)
        }
        val square = widget.show(layoutWidth = 110.dp, realWidth = 200.dp).also { it.savePng("layout-110-at-200") }
        for (tile in square.tiles) {
            assertWithMessage(tile.description).that(tile.width).isWithin(square.pixel).of(192f)
            assertWithMessage(tile.description).that(tile.height).isWithin(square.pixel).of(192f)
        }
    }

    @Test
    fun theNarrowestWidget_atItsLowestHeight_showsOneWholeSquareTile() { // #216: minResizeHeight
        val rendered = widget.show(layoutWidth = 110.dp, realWidth = 110.dp, realHeight = 110.dp)
            .also { it.savePng("layout-110-at-110x110") }

        val tile = rendered.tiles.first()
        assertThat(tile.width).isWithin(rendered.pixel).of(102f)
        assertThat(tile.height).isWithin(rendered.pixel).of(102f)
        assertThat(tile.bottom).isAtMost(110f - 4f + rendered.pixel)
    }

    @Test
    fun anyLayoutShownAtAnyWidth_neverDrawsATileTallerThanItIsWide() { // #216, whatever layout a launcher picks
        for (layout in WIDGET_SIZES.map { it.width }) {
            for (realWidth in SWEEP) {
                // Tall enough for the fourth tile to start inside it even as 472dp squares (the 110dp layout at 480dp:
                // it starts at about 1430dp).
                val rendered = widget.show(layout, realWidth.dp, realHeight = 1500.dp)
                assertThat(rendered.tiles).hasSize(4)
                for (tile in rendered.tiles) {
                    assertWithMessage("${tile.description}, layout $layout at ${realWidth}dp")
                        .that(tile.height).isAtMost(tile.width + rendered.pixel)
                }
            }
        }
    }

    /**
     * For each of [realWidths], the layout a launcher picks for that width (the widest that fits) has tiles of the
     * width's columns, square when narrower than 120dp and at the card's ratio from 120dp. Expected values from the
     * issue: a cell is (width - 4) / columns, a tile 4dp narrower.
     */
    private fun assertSquareBelow120dp_cardFrom120dp(realWidths: Iterable<Int>) {
        val layouts = WIDGET_SIZES.map { it.width }.sorted()
        for (realWidth in realWidths) {
            val layout = layouts.last { it.value <= realWidth }
            val rendered = widget.show(layout, realWidth.dp)
            if (rendered.density == 1f && realWidth in PNG_WIDTHS) rendered.savePng("layout-${layout.value.toInt()}-at-$realWidth")
            val columns = if (realWidth < 240) 1 else 2
            val tileWidth = (realWidth - 4f) / columns - 4f
            assertThat(rendered.tiles).hasSize(4)
            for (tile in rendered.tiles) {
                val where = "${tile.description}, layout $layout at ${realWidth}dp"
                // Each 2dp padding is a whole number of pixels (5px of 5.5 at 2.75) and the grid splits whole pixels
                // between its columns, so a tile can be a few pixels off the exact share.
                assertWithMessage(where).that(tile.width).isWithin(3 * rendered.pixel).of(tileWidth)
                // The sizer's picture is whole pixels too, and the ImageView rounds its height down.
                val height = if (tileWidth < 120f) tile.width else tile.width / CARD_ASPECT_RATIO
                assertWithMessage(where).that(tile.height).isWithin(2 * rendered.pixel).of(height)
            }
        }
    }

    private companion object {
        /**
         * Widths around the shape's and the columns' switch points, drawn for a person to look at (at 1x only: the
         * phone-density sweep would write the same files).
         */
        val PNG_WIDTHS = setOf(110, 127, 128, 160, 239, 240, 251, 252, 300)

        /**
         * The widths the sweeps show (#265): both sides of each switch point of #216 (in [PNG_WIDTHS]: one column of
         * card tiles from 128dp, two columns from 240dp, of card tiles from 252dp), the narrowest and widest widget, and
         * every 30dp between. Between two switch points a tile's size is linear in the width and its shape fixed, so
         * a wrong size or shape shows at a switch point or across a band. Literals, not [WIDGET_SIZES]: move them with
         * the switch points.
         */
        val SWEEP = ((110..480 step 30) + PNG_WIDTHS + 480).toSortedSet()

        /** Four widths in a row at each switch point: at 2.75 each gives another fraction of a pixel to round. */
        val PHONE_ROUNDING_WIDTHS = (126..129) + (238..241) + (250..253)
    }
}
