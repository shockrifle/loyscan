package app.bdaniel.loyscan.testing

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance

/** The WCAG 2 contrast ratio of two colours, `(L1 + 0.05) / (L2 + 0.05)` with the lighter one's luminance on top (#340). */
fun contrastRatio(a: Color, b: Color): Double {
    val (darker, lighter) = listOf(a.luminance().toDouble(), b.luminance().toDouble()).sorted()
    return (lighter + 0.05) / (darker + 0.05)
}

/**
 * The pixel of this capture that contrasts most with [background]: on a tile, badge or band with text and icons on
 * its colour, the core of a glyph, so what that text is drawn in (#340). [inset], a fraction of the width and of the
 * height left out on each side, keeps the screen in a rounded shape's corners out: 0.15 for a circle (the square inside
 * it is 1/√2 of its width), 0.1 for the card shape.
 */
fun PixelMap.mostContrastingPixel(background: Color, inset: Double = 0.0): Color {
    val dx = (width * inset).toInt()
    val dy = (height * inset).toInt()
    return (dx until width - dx).flatMap { x -> (dy until height - dy).map { y -> this[x, y] } }
        .maxBy { contrastRatio(it, background) }
}
