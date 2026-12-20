package app.bdaniel.loyscan.widget

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.RemoteViews
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.BackgroundModifier
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.GlanceNodeMatcher
import androidx.glance.testing.unit.MappedNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.R
import app.bdaniel.loyscan.domain.catalogue.StoreCatalogue
import app.bdaniel.loyscan.domain.storeInitials
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The widget's preview in the launcher's widget picker (#155): `res/layout/widget_preview.xml` applied as RemoteViews,
 * as a launcher applies a provider's `previewLayout` (Android 12+), at a 2×2 widget's size, and drawn; and the picture
 * `res/drawable/widget_preview_image.xml`, its `previewImage` before Android 12, drawn.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [32])
class WidgetPreviewTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun thePreview_atATwoByTwoSize_showsTwoTilesInOneColumn_theSecondCutAtTheBottom() {
        val preview = showPreview().also { it.savePng("preview-180x180") }

        val (first, second) = preview.tiles()
        // 180dp wide: 2dp around the column and 2dp around each tile leave 172dp; below 190.3dp a tile is 120dp tall.
        for (tile in listOf(first, second)) {
            assertThat(tile.left).isWithin(preview.pixel).of(4f)
            assertThat(tile.width).isWithin(preview.pixel).of(172f)
            assertThat(tile.height).isWithin(preview.pixel).of(120f)
        }
        assertThat(first.top).isWithin(preview.pixel).of(4f)
        assertThat(second.top).isWithin(preview.pixel).of(128f) // 4dp below the first, still inside the 180dp
        assertThat(second.bottom).isGreaterThan(180f) // as the widget at 2×2: the next tile shows it's a list
    }

    @Test
    fun aTileTallerThanWhatIsLeftOfThePreview_keepsItsShape_andIsCut() { // as the widget's scrolling grid
        val preview = showPreview(width = 180.dp, height = 110.dp)

        for (tile in preview.tiles()) assertThat(tile.height).isWithin(preview.pixel).of(120f)
    }

    @Test
    fun thePreviewsTiles_areShapedAsTheWidgetsTilesAtTheSameWidth() {
        val preview = showPreview()
        val widget = WidgetRender(context) { CardWidgetContent(MADE_UP_TILES) }
            .show(layoutWidth = 110.dp, realWidth = 180.dp, realHeight = 180.dp) // the layout a launcher picks for 180dp

        for ((previewTile, widgetTile) in preview.tiles().zip(widget.tiles)) {
            assertThat(previewTile.left).isWithin(preview.pixel).of(widgetTile.left)
            assertThat(previewTile.top).isWithin(preview.pixel).of(widgetTile.top)
            assertThat(previewTile.width).isWithin(preview.pixel).of(widgetTile.width)
            assertThat(previewTile.height).isWithin(preview.pixel).of(widgetTile.height)
        }
    }

    @Test
    fun thePreviewsTiles_showMadeUpInitialsOverALabel_inWhite_onTheirBrandColour() {
        val preview = showPreview()

        assertThat(preview.texts(R.id.widget_preview_initials_1, R.id.widget_preview_label_1))
            .containsExactly("GM", "Groceries").inOrder()
        assertThat(preview.texts(R.id.widget_preview_initials_2, R.id.widget_preview_label_2))
            .containsExactly("BN", "Books").inOrder()
        for (id in TEXTS) assertThat(preview.view<TextView>(id).currentTextColor).isEqualTo(WHITE)
        val (first, second) = preview.tiles()
        // Inside each tile, clear of its rounded corners and its text.
        assertThat(preview.pixelAt(first.left + 12, first.top + 12)).isEqualTo(GREEN)
        assertThat(preview.pixelAt(second.left + 12, second.top + 12)).isEqualTo(PURPLE)
    }

    @Test
    @Config(qualifiers = "+hu")
    fun thePreviewsLabels_areInHungarian_inHungarian() {
        val preview = showPreview()

        assertThat(preview.view<TextView>(R.id.widget_preview_label_1).text.toString()).isEqualTo("Élelmiszer")
        assertThat(preview.view<TextView>(R.id.widget_preview_label_2).text.toString()).isEqualTo("Könyvek")
    }

    @Test
    fun thePreviewsStores_areNoneOfTheCatalogues_inEitherLanguage() {
        val catalogue = StoreCatalogue.parse(File("src/main/assets/catalogue/stores.json").readText())
        val names = catalogue.flatMap { listOf(it.name) + it.aliases }
        val initials = names.map(::storeInitials).toSet()

        for ((qualifiers, groceries) in listOf("+en" to "Groceries", "+hu" to "Élelmiszer")) {
            RuntimeEnvironment.setQualifiers(qualifiers)
            val preview = showPreview()
            // The pass shows that language: else it would check English twice.
            assertThat(preview.view<TextView>(R.id.widget_preview_label_1).text.toString()).isEqualTo(groceries)
            for (id in listOf(R.id.widget_preview_initials_1, R.id.widget_preview_initials_2)) {
                val shown = preview.view<TextView>(id).text.toString()
                assertWithMessage("$qualifiers: initials $shown").that(shown).isNotIn(initials)
            }
            for (id in TEXTS) {
                val shown = preview.view<TextView>(id).text.toString()
                val clash = names.filter { it.contains(shown, ignoreCase = true) || shown.contains(it, ignoreCase = true) }
                assertWithMessage("$qualifiers: '$shown' names a catalogue store").that(clash).isEmpty()
            }
        }
    }

    @Test
    fun thePreviewsBackground_isTheWidgetsBackground_inLightMode() = assertTheBackgroundIsTheWidgets("light")

    @Test
    @Config(qualifiers = "+night")
    fun thePreviewsBackground_isTheWidgetsBackground_inDarkMode() = assertTheBackgroundIsTheWidgets("dark")

    /** The background drawn in the 4dp edge above the first tile, in the preview and in the widget itself. */
    private fun assertTheBackgroundIsTheWidgets(mode: String) {
        val preview = showPreview().also { it.savePng("preview-180x180-$mode") }
        val widget = WidgetRender(context) { CardWidgetContent(MADE_UP_TILES) }
            .show(layoutWidth = 110.dp, realWidth = 180.dp, realHeight = 180.dp)

        val widgetBackground = widget.pixelAt(EDGE_X, EDGE_Y)
        assertThat(widgetBackground).isNotEqualTo(0) // the widget's edge is drawn: not reading through to nothing
        assertThat(preview.pixelAt(EDGE_X, EDGE_Y)).isEqualTo(widgetBackground)
    }

    @Test
    @Config(sdk = [29])
    fun thePreviewImage_drawsTwoTilesWithSquareCorners_onTheWidgetsBackground_inLightMode() =
        assertThePreviewImageDrawsTheTiles()

    @Test
    @Config(sdk = [29], qualifiers = "+night")
    fun thePreviewImage_drawsTwoTilesWithSquareCorners_onTheWidgetsBackground_inDarkMode() =
        assertThePreviewImageDrawsTheTiles()

    /**
     * The picture a launcher shows before Android 12 (`previewImage`), at 180 × 180dp: the widget at 2×2 as the layout
     * draws it, but square, as the widget's background and tiles are before Android 12, and without text.
     */
    private fun assertThePreviewImageDrawsTheTiles() {
        val image = checkNotNull(context.getDrawable(R.drawable.widget_preview_image))
        val density = context.resources.displayMetrics.density
        assertThat(image.intrinsicWidth / density).isWithin(1f).of(180f)
        assertThat(image.intrinsicHeight / density).isWithin(1f).of(180f)
        val bitmap = Bitmap.createBitmap(image.intrinsicWidth, image.intrinsicHeight, Bitmap.Config.ARGB_8888)
        image.setBounds(0, 0, bitmap.width, bitmap.height)
        image.draw(Canvas(bitmap))
        fun pixelAt(x: Float, y: Float) = bitmap.getPixel((x * density).toInt(), (y * density).toInt())

        // Tile 1 from 4 to 124dp, tile 2 from 128dp and cut at 180dp, both from 4 to 176dp across: as the layout.
        assertThat(pixelAt(90f, 64f)).isEqualTo(GREEN)
        assertThat(pixelAt(90f, 160f)).isEqualTo(PURPLE)
        assertThat(pixelAt(90f, 126f)).isEqualTo(pixelAt(EDGE_X, EDGE_Y)) // the gap between them is the background
        // Square: a tile's corner is its colour, and the background's corner is drawn.
        assertThat(pixelAt(5f, 5f)).isEqualTo(GREEN)
        assertThat(pixelAt(0f, 0f)).isEqualTo(pixelAt(EDGE_X, EDGE_Y))
        // The background is the widget's: some node of the widget at 180dp has the colour drawn in the edge.
        val background = pixelAt(EDGE_X, EDGE_Y)
        runGlanceAppWidgetUnitTest {
            setAppWidgetSize(DpSize(180.dp, 180.dp))
            setContext(context)
            provideComposable { CardWidgetContent(MADE_UP_TILES) }

            onNode(hasBackgroundColour(background)).assertExists()
        }
    }

    private fun hasBackgroundColour(argb: Int) = GlanceNodeMatcher<MappedNode>("has background ${Integer.toHexString(argb)}") { node ->
        node.value.emittable.modifier.foldIn(false) { found, element ->
            found || (element is BackgroundModifier.Color && element.colorProvider.getColor(context).toArgb() == argb)
        }
    }

    private fun showPreview(width: Dp = 180.dp, height: Dp = 180.dp): Preview {
        val host = AppWidgetHostView(context)
        host.addView(RemoteViews(context.packageName, R.layout.widget_preview).apply(context, host))
        val density = context.resources.displayMetrics.density
        val widthPx = (width.value * density).toInt()
        val heightPx = (height.value * density).toInt()
        host.measure(exactly(widthPx), exactly(heightPx))
        host.layout(0, 0, widthPx, heightPx)
        return Preview(host, density)
    }

    private fun exactly(px: Int) = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)

    /** The applied preview, laid out. */
    private class Preview(private val host: View, private val density: Float) {

        /** One pixel in dp: the rounding a measured size can carry. */
        val pixel: Float get() = 1 / density

        fun tiles(): List<TileBounds> =
            listOf(R.id.widget_preview_tile_1, R.id.widget_preview_tile_2).map { bounds(view<View>(it)) }

        fun <T : View> view(@IdRes id: Int): T = host.findViewById(id) ?: error("no view ${host.resources.getResourceName(id)}")

        fun texts(@IdRes vararg ids: Int): List<String> = ids.map { view<TextView>(it).text.toString() }

        fun pixelAt(x: Float, y: Float): Int = host.draw().getPixel((x * density).toInt(), (y * density).toInt())

        fun savePng(name: String) {
            val file = File("build/outputs/widget-renders/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { host.draw().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        private fun bounds(view: View): TileBounds {
            var x = 0
            var y = 0
            var v: View? = view
            while (v != null && v !== host) {
                x += v.left
                y += v.top
                v = v.parent as? View
            }
            return TileBounds("", x / density, y / density, view.width / density, view.height / density)
        }
    }

    private companion object {
        /** The preview's made-up cards as the widget would show them, for comparing the two. */
        val MADE_UP_TILES = listOf(
            WidgetTile("p1", "#2E7D32", "GM", "Green Market", "Groceries"),
            WidgetTile("p2", "#6A1B9A", "BN", "Book Nook", "Books"),
        )

        val TEXTS = listOf(
            R.id.widget_preview_initials_1, R.id.widget_preview_label_1,
            R.id.widget_preview_initials_2, R.id.widget_preview_label_2,
        )

        const val GREEN = 0xFF2E7D32.toInt()
        const val PURPLE = 0xFF6A1B9A.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()

        /** A point in the 4dp edge above the first tile, clear of the background's rounded corners. */
        const val EDGE_X = 90f
        const val EDGE_Y = 1f
    }
}

/** Draws [this] view into a new bitmap of its size. */
private fun View.draw(): Bitmap =
    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
