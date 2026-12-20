package app.bdaniel.loyscan.widget

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * The widget as a home screen draws it (#216): the real RemoteViews Glance makes for one layout size, inflated and
 * measured at a real size that may differ from it. The launcher picks the layout; the real size is the widget's frame.
 * A launcher may pick a layout wider than the widget (#108, Nova) or keep an old one (the 12L tablet), so a test can
 * show any layout at any width.
 *
 * The RemoteViews are applied inside an [AppWidgetHostView], as a home screen does: the platform sets the grid's
 * collection adapter only under one (`SetRemoteCollectionItemListAdapterAction`, Android 12+; under another parent it
 * logs "setRemoteAdapter can only be used for AppWidgets" and leaves the adapter `null`). So the real `GridView` lays out
 * item views from the platform's own `RemoteCollectionItemsAdapter`, which reuses them as a launcher does. Android 12+
 * only: before it the items come from a `RemoteViewsService`. Needs `@GraphicsMode(NATIVE)` for [RenderedWidget.savePng].
 */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
class WidgetRender(private val context: Context, private val content: @Composable () -> Unit) {

    init {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { "WidgetRender needs Android 12+, not ${Build.VERSION.SDK_INT}" }
    }

    private val composed = mutableMapOf<Dp, RemoteViews>()

    /** The layout made for [layoutWidth], shown in a widget [realWidth] × [realHeight]. */
    fun show(layoutWidth: Dp, realWidth: Dp, realHeight: Dp = 1000.dp): RenderedWidget {
        val remoteViews = composed.getOrPut(layoutWidth) {
            runBlocking { GlanceRemoteViews().compose(context, DpSize(layoutWidth, WIDGET_LAYOUT_HEIGHT), content = content) }
                .remoteViews
        }
        val host = AppWidgetHostView(context)
        host.addView(remoteViews.apply(context, host))
        checkNotNull(findGrid(host)?.adapter) { "the platform didn't give the widget's grid its collection adapter" }
        val density = context.resources.displayMetrics.density
        val width = (realWidth.value * density).toInt()
        val height = (realHeight.value * density).toInt()
        host.measure(exactly(width), exactly(height))
        host.layout(0, 0, width, height)
        return RenderedWidget(host, density)
    }

    private fun findGrid(view: View): GridView? = when (view) {
        is GridView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findGrid(view.getChildAt(it)) }
        else -> null
    }

    private fun exactly(px: Int) = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)

    private companion object {
        /** The layout sizes' height ([WIDGET_SIZES]); only the width decides the layout. */
        val WIDGET_LAYOUT_HEIGHT = 40.dp
    }
}

/** A tile's bounds on the home screen, in dp. */
data class TileBounds(val description: String, val left: Float, val top: Float, val width: Float, val height: Float) {
    val bottom get() = top + height
}

/** A [WidgetRender] laid out at its real size. */
class RenderedWidget(private val host: FrameLayout, val density: Float) {

    /** Every tile, found by what TalkBack reads for it ([WidgetTile.description]), in grid order. */
    val tiles: List<TileBounds>
        get() = buildList { collectTiles(host, this) }

    /** One pixel in dp: the rounding a measured size can carry. */
    val pixel: Float get() = 1 / density

    /** Draws the widget into `app/build/outputs/widget-renders/[name].png`, for a person to look at. */
    fun savePng(name: String) {
        val file = File("build/outputs/widget-renders/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { draw().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The colour drawn at ([x], [y]) dp (#155: the preview's background against the widget's). */
    fun pixelAt(x: Float, y: Float): Int = draw().getPixel((x * density).toInt(), (y * density).toInt())

    private fun draw(): Bitmap =
        Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888).also { host.draw(Canvas(it)) }

    private fun collectTiles(view: View, into: MutableList<TileBounds>, left: Int = 0, top: Int = 0) {
        if (view.visibility != View.VISIBLE) return
        val x = left + view.left
        val y = top + view.top
        view.contentDescription?.let {
            into += TileBounds(it.toString(), x / density, y / density, view.width / density, view.height / density)
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) collectTiles(view.getChildAt(i), into, x, y)
    }
}
