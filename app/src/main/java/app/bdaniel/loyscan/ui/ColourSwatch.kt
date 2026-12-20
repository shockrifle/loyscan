package app.bdaniel.loyscan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A colour to choose, read out by [name] as one choice of a group: a [SWATCH_SIZE] circle centred in a touch target
 * of the minimum interactive size, 48dp (#246). The chosen one has a bold ring; one that blends into the screen has a
 * thin one in the outline colour ([blendingEdge], #340); [alwaysOutlined] gives the others a thin one too.
 */
@Composable
fun ColourSwatch(
    hex: String,
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    alwaysOutlined: Boolean = false,
) {
    Box(
        Modifier
            .size(LocalMinimumInteractiveComponentSize.current)
            // Not clipped: a clip would also cut the corners off the touch target. The ripple is round on its own.
            .selectable(
                selected = selected,
                interactionSource = null,
                indication = ripple(bounded = false, radius = LocalMinimumInteractiveComponentSize.current / 2),
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        val colour = hex.toBrandColorOrNull() ?: MaterialTheme.colorScheme.surfaceVariant
        val circle = Modifier
            .size(SWATCH_SIZE)
            .clip(CircleShape)
            .background(colour)
        Box(
            when {
                selected -> circle.border(SWATCH_SELECTED_BORDER, MaterialTheme.colorScheme.onSurface, CircleShape)
                // White on a light theme, black on a dark one, as wherever a store's colour is drawn (#340).
                colour.blendsInto(MaterialTheme.colorScheme.surface) -> circle.blendingEdge(colour, CircleShape, MaterialTheme.colorScheme)
                alwaysOutlined -> circle.border(SWATCH_BORDER, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                else -> circle
            },
        )
    }
}

/** The visible circle; the touch target around it is larger. */
private val SWATCH_SIZE = 40.dp

/** The thin ring of an unchosen swatch, when every swatch is outlined. */
private val SWATCH_BORDER = 1.dp

/** The ring around the chosen swatch. */
private val SWATCH_SELECTED_BORDER = 3.dp
