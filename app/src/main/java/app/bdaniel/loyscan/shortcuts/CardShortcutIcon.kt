package app.bdaniel.loyscan.shortcuts

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import app.bdaniel.loyscan.ui.contrastingTextColor
import app.bdaniel.loyscan.ui.toTileColor
import kotlin.math.hypot
import kotlin.math.roundToInt

/** An adaptive icon's full size, in dp; the launcher shows the middle of it through its mask. */
private const val ICON_SIZE_DP = 108f

/** The initials' height, in dp: as large as two letters can be and still leave the safe zone a margin. */
private const val INITIALS_SIZE_DP = 30f

/** The diameter of the circle every launcher mask shows whole, in dp: the initials stay inside it. */
private const val SAFE_ZONE_DP = 66f

/** The margin the initials keep from the safe zone's edge, in dp. */
private const val SAFE_ZONE_MARGIN_DP = 4f

/**
 * A launcher shortcut's icon (#23), as the full layer of an adaptive icon, [ICON_SIZE_DP] square at [density]: the store's
 * brand colour, or the widget's neutral grey, with the store's initials in the contrasting colour, as a plain widget tile.
 */
fun cardShortcutBitmap(shortcut: CardShortcut, density: Float): Bitmap {
    val size = (ICON_SIZE_DP * density).roundToInt()
    val background = shortcut.color.toTileColor()
    val bitmap = createBitmap(size, size)
    val canvas = Canvas(bitmap)
    canvas.drawColor(background.toArgb())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = background.contrastingTextColor().toArgb()
        typeface = Typeface.DEFAULT_BOLD
        textSize = INITIALS_SIZE_DP * density
    }
    val text = shortcut.initials
    val bounds = Rect().also { paint.getTextBounds(text, 0, text.length, it) }
    // Wide initials are made smaller until their box fits the safe zone's circle, less its margin.
    val radius = (SAFE_ZONE_DP / 2 - SAFE_ZONE_MARGIN_DP) * density
    val reach = hypot(bounds.width() / 2f, bounds.height() / 2f)
    if (reach > radius) {
        paint.textSize *= radius / reach
        paint.getTextBounds(text, 0, text.length, bounds)
    }
    canvas.drawText(text, size / 2f - bounds.exactCenterX(), size / 2f - bounds.exactCenterY(), paint)
    return bitmap
}
