package app.bdaniel.loyscan

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.bdaniel.loyscan.ui.theme.Spacing

/**
 * A shared card's link opened in LoyScan (#25): while its store is found or made it says so, then the card form opens
 * in its place, pre-filled. A link LoyScan can't add says why, with Back only. In the frame of a shared file.
 */
@Composable
fun SharedLinkScreen(
    directions: SharedLinkDirections,
    viewModel: SharedLinkViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(state) {
        (state as? SharedLinkState.Open)?.let { directions.toCardForm(it.form) }
    }

    SharedFileScaffold(directions.toBack) { innerPadding ->
        Column(
            Modifier.padding(innerPadding).fillMaxSize().padding(Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.l, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (val shown = state) {
                is SharedLinkState.Refused -> Text(stringResource(shown.problem.text), textAlign = TextAlign.Center)
                // Open stays on this until the form covers it.
                SharedLinkState.Reading, is SharedLinkState.Open -> {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.opening_shared_card))
                }
            }
        }
    }
}

/** What the screen says for a link it can't add (#25). */
@get:StringRes
internal val SharedLinkState.Problem.text: Int
    get() = when (this) {
        SharedLinkState.Problem.NOT_A_CARD -> R.string.shared_link_not_a_card
        SharedLinkState.Problem.NEWER -> R.string.shared_link_newer
        SharedLinkState.Problem.FAILED -> R.string.shared_link_failed
    }
