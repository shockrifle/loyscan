package app.bdaniel.loyscan.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.graphics.toColorInt

/** Parses a brand colour such as `#RRGGBB`; `null` when it is empty or malformed, so callers pick a fallback. */
fun String.toBrandColorOrNull(): Color? =
    try {
        Color(toColorInt())
    } catch (_: IllegalArgumentException) {
        null // Malformed, for example "not a colour".
    } catch (_: IndexOutOfBoundsException) {
        null // Empty.
    }

/**
 * A tile's colour (#23): the brand colour, or a neutral grey when it is empty or malformed. A widget tile and a launcher
 * shortcut's icon are drawn on it.
 */
fun String.toTileColor(): Color = toBrandColorOrNull() ?: TILE_FALLBACK

private val TILE_FALLBACK = Color(0xFF5A5A66)

/**
 * Black or white, whichever contrasts more with this colour. By the WCAG contrast ratio, `(L1 + 0.05) / (L2 + 0.05)`,
 * black wins above a relative luminance of about 0.18, not 0.5.
 */
fun Color.contrastingTextColor(): Color {
    val luminance = luminance()
    val withBlack = (luminance + 0.05f) / 0.05f
    val withWhite = 1.05f / (luminance + 0.05f)
    return if (withBlack > withWhite) Color.Black else Color.White
}

/**
 * Whether this colour blends into a [surface] behind it, by a WCAG contrast under [BLENDS_UNDER]: white on a light
 * theme, black on a dark one. Such a colour gets an outline where it is drawn ([blendingEdge], #340).
 */
fun Color.blendsInto(surface: Color): Boolean {
    val (darker, lighter) = listOf(luminance(), surface.luminance()).sorted()
    return (lighter + 0.05f) / (darker + 0.05f) < BLENDS_UNDER
}

/** The contrast under which a colour blends into what is behind it; none of the eight hues does on M3's default themes. */
private const val BLENDS_UNDER = 1.5f
