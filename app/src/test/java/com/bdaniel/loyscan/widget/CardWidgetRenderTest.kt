package com.bdaniel.loyscan.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.unit.Dp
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
        val rendered = widget.show(layoutWidth = 420.dp, realWidth = 420.dp).also { it.savePng("layout-420-at-420") }

        // A 420dp widget: two columns of 208dp cells, 204dp tiles at the card's ratio, side by side.
        val (first, second) = rendered.tiles
        assertThat(rendered.tiles).hasSize(4)
        assertThat(second.top).isWithin(rendered.pixel).of(first.top)
        for (tile in rendered.tiles) {
            assertWithMessage(tile.description).that(tile.width).isWithin(rendered.pixel).of(204f)
            assertWithMessage(tile.description).that(tile.height).isWithin(rendered.pixel).of(204f / CARD_ASPECT_RATIO)
        }
    }

    @Test
    fun aLayoutShownInANarrowerWidget_fillsTheRealWidth() { // the mismatch the issue saw on a phone
        val rendered = widget.show(layoutWidth = 205.dp, realWidth = 150.dp).also { it.savePng("layout-205-at-150") }

        for (tile in rendered.tiles) assertWithMessage(tile.description).that(tile.width).isWithin(rendered.pixel).of(142f)
    }

    @Test
    fun aLayoutShownInANarrowerWidget_getsItsHeightFromTheRealWidth() { // #216: its height was the layout's
        val rendered = widget.show(layoutWidth = 205.dp, realWidth = 150.dp)

        // A 142dp tile is 120dp tall (#236); the layout's own 197dp tile would be 124dp.
        for (tile in rendered.tiles) assertWithMessage(tile.description).that(tile.height).isWithin(rendered.pixel).of(120f)
    }

    @Test
    fun anyLayoutShownAtAnyWidth_shapesItsTilesByTheirRealWidth() { // #236, whatever layout a launcher picks
        for (layout in WIDGET_SIZES.map { it.width }) {
            for (realWidth in SWEEP) {
                val rendered = widget.show(layout, realWidth.dp, realHeight = 1500.dp)
                if (layout == layoutPickedFor(realWidth) && realWidth in PNG_WIDTHS) {
                    rendered.savePng("layout-${layout.value.toInt()}-at-$realWidth")
                }
                assertTilesShapedByTheirWidth(rendered, layout, realWidth)
            }
        }
    }

    @Test
    @Config(qualifiers = "440dpi") // a phone's 2.75 density: tiles are whole pixels, the sizes in dp are not
    fun atAPhonesDensity_tilesAreShapedByTheirRealWidth() { // #216, #236
        for (realWidth in SWEEP + PHONE_ROUNDING_WIDTHS) {
            val layout = layoutPickedFor(realWidth)
            assertTilesShapedByTheirWidth(widget.show(layout, realWidth.dp), layout, realWidth)
        }
    }

    @Test
    fun aTilesHeight_hasNoJump_whereItsShapeChanges() { // #236: at 128dp a tile went from 119dp tall to 76dp
        // Widget widths on both sides of a 120dp tile and of a 190.3dp one, in one column and in two.
        for ((below, above) in listOf(127 to 128, 198 to 199, 251 to 252, 392 to 393)) {
            val narrower = widget.show(layoutPickedFor(below), below.dp)
            val wider = widget.show(layoutPickedFor(above), above.dp)

            assertWithMessage("a tile's height at ${above}dp, against ${below}dp")
                .that(wider.tiles.first().height).isWithin(1f + 2 * wider.pixel).of(narrower.tiles.first().height)
        }
    }

    @Test
    fun aLayoutMadeForAnotherWidth_givesTheRealWidthsShape() { // #236: until then the layout picked the shape
        // Two columns in a 200dp widget: 98dp cells, 94dp square tiles.
        val narrow = widget.show(layoutWidth = 240.dp, realWidth = 200.dp).also { it.savePng("layout-240-at-200") }
        for (tile in narrow.tiles) {
            assertWithMessage(tile.description).that(tile.width).isWithin(narrow.pixel).of(94f)
            assertWithMessage(tile.description).that(tile.height).isWithin(narrow.pixel).of(94f)
        }
        // One column in a 300dp widget: a 292dp tile at the card's ratio, 292 x 53.98 / 85.60.
        val wide = widget.show(layoutWidth = 110.dp, realWidth = 300.dp).also { it.savePng("layout-110-at-300") }
        for (tile in wide.tiles) {
            assertWithMessage(tile.description).that(tile.width).isWithin(wide.pixel).of(292f)
            assertWithMessage(tile.description).that(tile.height).isWithin(2 * wide.pixel).of(184.1f)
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
                // Far taller than the fourth tile needs: even 472dp squares, the bug this guards against, would show it.
                val rendered = widget.show(layout, realWidth.dp, realHeight = 1500.dp)
                assertThat(rendered.tiles).hasSize(4)
                for (tile in rendered.tiles) {
                    assertWithMessage("${tile.description}, layout $layout at ${realWidth}dp")
                        .that(tile.height).isAtMost(tile.width + rendered.pixel)
                }
            }
        }
    }

    /** The layout a launcher picks for a widget [realWidth] dp wide: the widest that fits. */
    private fun layoutPickedFor(realWidth: Int): Dp = WIDGET_SIZES.map { it.width }.filter { it.value <= realWidth }.max()

    /**
     * [layout] shown [realWidth] dp wide has four tiles filling their cells, each as tall as its own width gives (#236):
     * square below 120dp, then 120dp tall until the card's ratio reaches it at 190.3dp (120 x 85.60 / 53.98), then at
     * the card's ratio. A cell is (width - 4) / columns, a tile 4dp narrower; the layout picks only the columns.
     */
    private fun assertTilesShapedByTheirWidth(rendered: RenderedWidget, layout: Dp, realWidth: Int) {
        val columns = if (layout < 240.dp) 1 else 2
        assertThat(rendered.tiles).hasSize(4)
        for (tile in rendered.tiles) {
            val where = "${tile.description}, layout $layout at ${realWidth}dp"
            // Each 2dp padding is a whole number of pixels (5px of 5.5 at 2.75) and the grid splits whole pixels
            // between its columns, so a tile can be a few pixels off the exact share.
            assertWithMessage(where).that(tile.width).isWithin(3 * rendered.pixel).of((realWidth - 4f) / columns - 4f)
            val height = when {
                tile.width < 120f -> tile.width
                tile.width < 190.3f -> 120f
                else -> tile.width * 53.98f / 85.60f
            }
            // The sizers' pictures are whole pixels too, and an ImageView rounds its height down.
            assertWithMessage(where).that(tile.height).isWithin(2 * rendered.pixel).of(height)
        }
    }

    private companion object {
        /**
         * Widths around the shape's and the columns' switch points, drawn for a person to look at (at 1x only: the
         * phone-density sweep would write the same files).
         */
        val PNG_WIDTHS = setOf(110, 127, 128, 160, 198, 199, 239, 240, 251, 252, 300, 392, 393)

        /**
         * The widths the sweeps show (#265): both sides of each switch point (in [PNG_WIDTHS]: a tile reaches 120dp at
         * 128dp in one column and 252dp in two, and the card's ratio takes over at 199dp and 393dp, #236; two columns
         * from 240dp), the narrowest and widest widget, and every 30dp between. Between two switch points a tile's size
         * is linear in the width, so a wrong size or shape shows at a switch point or across a band. Literals, not
         * derived from the code: move them with the switch points.
         */
        val SWEEP = ((110..480 step 30) + PNG_WIDTHS + 480).toSortedSet()

        /** Four widths in a row at each switch point: at 2.75 each gives another fraction of a pixel to round. */
        val PHONE_ROUNDING_WIDTHS = (126..129) + (197..200) + (238..241) + (250..253) + (391..394)
    }
}
