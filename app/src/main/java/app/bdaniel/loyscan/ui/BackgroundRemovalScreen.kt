package app.bdaniel.loyscan.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import app.bdaniel.loyscan.BackgroundCutPreview
import app.bdaniel.loyscan.MAX_CUT_TOLERANCE
import app.bdaniel.loyscan.R
import app.bdaniel.loyscan.data.photos.LogoPicture
import app.bdaniel.loyscan.ui.theme.CardShape
import app.bdaniel.loyscan.ui.theme.Spacing
import kotlin.math.roundToInt

const val BACKGROUND_REMOVAL_TAG = "backgroundRemoval"
const val BACKGROUND_PREVIEW_TAG = "backgroundPreview"

/**
 * Remove background (#252), over the logo screen as the crop is: the logo cut at [BackgroundCutPreview.tolerance] on
 * the store's [brandColor] (drawn As is, as nothing has been saved yet), the Tolerance slider, Cancel and Apply. Back
 * cancels. While [working] (Apply running), a progress bar shows and nothing can be changed.
 */
@Composable
fun BackgroundRemovalScreen(
    preview: BackgroundCutPreview,
    brandColor: String,
    working: Boolean,
    onTolerance: (Float) -> Unit,
    onCancel: () -> Unit,
    onApply: () -> Unit,
) {
    BackHandler(onBack = onCancel) // Back cancels the panel, not the screen
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            // Consume taps, so they don't fall through to the screen behind the overlay.
            .pointerInput(Unit) { detectTapGestures {} }
            .testTag(BACKGROUND_REMOVAL_TAG),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            Text(stringResource(R.string.remove_background), style = MaterialTheme.typography.titleLarge)
            // The preview takes the room the controls leave, as the crop's picture does, so Apply is always on screen.
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val color = brandColor.toBrandColorOrNull() ?: MaterialTheme.colorScheme.surfaceVariant
                Box(
                    modifier = Modifier
                        .aspectRatio(1f, matchHeightConstraintsFirst = true)
                        .clip(CardShape)
                        .background(color)
                        .blendingEdge(color, CardShape, MaterialTheme.colorScheme) // a white store on a light theme (#340)
                        .testTag(BACKGROUND_PREVIEW_TAG),
                    contentAlignment = Alignment.Center,
                ) {
                    preview.picture?.let { picture ->
                        val image = remember(picture) { picture.toBitmap().asImageBitmap() }
                        Image(
                            bitmap = image,
                            contentDescription = stringResource(R.string.logo_picture),
                            contentScale = ContentScale.Fit,
                            // Each pixel a sharp square: a small logo isn't blurred, and what is cut shows as it is.
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            Text(stringResource(R.string.background_removal_hint), style = MaterialTheme.typography.bodyMedium)
            val toleranceLabel = stringResource(R.string.background_tolerance)
            Text(toleranceLabel, style = MaterialTheme.typography.labelLarge)
            Slider(
                value = preview.tolerance,
                onValueChange = onTolerance,
                valueRange = 0f..MAX_CUT_TOLERANCE,
                enabled = !working,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = toleranceLabel
                        stateDescription = preview.tolerance.roundToInt().toString()
                    },
            )
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                TextButton(onClick = onCancel, enabled = !working, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.cancel), textAlign = TextAlign.Center)
                }
                Button(onClick = onApply, enabled = !working && preview.picture != null, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.apply), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private fun LogoPicture.toBitmap(): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
