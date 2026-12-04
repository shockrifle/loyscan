package com.bdaniel.loyscan.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.bdaniel.loyscan.R
import com.bdaniel.loyscan.ui.theme.Spacing

/**
 * The app lock's gate (#20): [content] (the whole app) while unlocked, the lock screen while locked, and nothing until
 * the setting has been read. While locked the app isn't composed at all, so no card, dialog or keyboard of it can show
 * or take Back; its state (the back stack, a half-filled form) is saved and comes back on unlock. Intents that arrive
 * meanwhile (a widget tap, a share) wait in the activity's channels until the app is composed again.
 */
@Composable
fun AppLockGate(viewModel: AppLockViewModel, authenticator: Authenticator, content: @Composable () -> Unit) {
    val state by viewModel.state.collectAsState()
    val app = rememberSaveableStateHolder()
    val title = stringResource(R.string.app_lock_prompt_title)
    val ask = { authenticator.authenticate(title, viewModel::onAuthenticated) }
    when (state) {
        LockState.UNDECIDED -> Unit
        LockState.UNLOCKED -> app.SaveableStateProvider(APP) { content() }
        LockState.LOCKED -> {
            LaunchedEffect(Unit) { if (viewModel.takePrompt()) ask() }
            LockScreen(onUnlock = ask)
        }
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.l, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.app_lock_locked),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onUnlock) { Text(stringResource(R.string.app_lock_unlock)) }
    }
}

private const val APP = "app"
