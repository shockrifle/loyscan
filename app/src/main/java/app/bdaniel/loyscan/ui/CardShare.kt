package app.bdaniel.loyscan.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** Sends a shared card's text to another app (#25). A screen takes it as a parameter; tests pass a recording one. */
fun interface CardShare {
    fun share(text: String)
}

/**
 * Opens Android's share sheet with [CardShare.share]'s text as plain text (#25): the user picks the app it goes to.
 * The share sheet is always there, so there is no "no app" case.
 */
@Composable
fun rememberCardShare(): CardShare {
    val context = LocalContext.current
    return remember(context) {
        CardShare { text ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            context.startActivity(Intent.createChooser(send, null))
        }
    }
}
