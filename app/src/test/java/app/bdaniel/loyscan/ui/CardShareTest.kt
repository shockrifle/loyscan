package app.bdaniel.loyscan.ui

import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** "Share card" (#25): the text goes to the app the user picks in Android's share sheet. */
@RunWith(AndroidJUnit4::class)
class CardShareTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val application: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun aShare_opensTheShareSheet_withTheTextAsPlainText() {
        lateinit var share: CardShare
        composeRule.setContent { share = rememberCardShare() }

        composeRule.runOnIdle { share.share("Test Store: a LoyScan card.\nhttps://bdaniel.app/loyscan/add#abc") }

        val started = shadowOf(application).nextStartedActivity
        assertThat(started.action).isEqualTo(Intent.ACTION_CHOOSER)
        val send = IntentCompat.getParcelableExtra(started, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertThat(send.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(send.type).isEqualTo("text/plain")
        assertThat(send.getStringExtra(Intent.EXTRA_TEXT))
            .isEqualTo("Test Store: a LoyScan card.\nhttps://bdaniel.app/loyscan/add#abc")
    }
}
