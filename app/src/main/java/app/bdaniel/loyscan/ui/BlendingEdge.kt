package app.bdaniel.loyscan.ui

import androidx.compose.foundation.border
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * A thin outline, in the theme's outline colour, around a [shape] filled with [color] when that colour blends into the
 * theme's surface behind it ([blendsInto]): a white store on a light theme, a black one on a dark theme (#340). Every
 * place a store's colour is drawn as a shape on the screen's surface uses it; the card screen's band, which spans the
 * top of the screen, and the widget's tiles, on the widget's own background, don't.
 */
fun Modifier.blendingEdge(color: Color, shape: Shape, colors: ColorScheme): Modifier =
    if (color.blendsInto(colors.surface)) border(BLENDING_EDGE_WIDTH, colors.outline, shape) else this

/** The width of [blendingEdge]'s outline. */
val BLENDING_EDGE_WIDTH = 1.dp
