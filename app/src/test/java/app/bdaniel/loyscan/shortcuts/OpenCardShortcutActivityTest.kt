package app.bdaniel.loyscan.shortcuts

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.MainActivity
import app.bdaniel.loyscan.OpenCard
import app.bdaniel.loyscan.cardShortcutIntent
import app.bdaniel.loyscan.openCard
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * The trampoline a launcher shortcut starts (#23). A launcher starts a shortcut in a cleared task of its own, which would
 * close a running LoyScan; the trampoline takes that start and hands the card on to [MainActivity] as a widget tap does,
 * so a running LoyScan opens it over its list (`WidgetTapOpensCardTest` follows it there).
 */
@RunWith(AndroidJUnit4::class)
class OpenCardShortcutActivityTest {

    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun aShortcutTap_handsTheCardOnToLoyScan_asAWidgetTapDoes_andCloses() {
        ActivityScenario.launch<OpenCardShortcutActivity>(launcherStart("card-7", "#112233")).use { scenario ->
            val started = shadowOf(context as android.app.Application).nextStartedActivity

            assertThat(started.component?.className).isEqualTo(MainActivity::class.java.name)
            assertThat(started.openCard()).isEqualTo(OpenCard("card-7", "#112233"))
            // A task of LoyScan's own, reaching a running LoyScan's onNewIntent rather than stacking a second one.
            assertThat(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isEqualTo(Intent.FLAG_ACTIVITY_NEW_TASK)
            assertThat(started.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP).isEqualTo(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            assertThat(scenario.state).isEqualTo(Lifecycle.State.DESTROYED) // closed at once, drawing nothing
        }
    }

    @Test
    fun aStartWithoutACard_opensLoyScan_andNoCard() {
        val bare = Intent(context, OpenCardShortcutActivity::class.java).addFlags(LAUNCHER_FLAGS)

        ActivityScenario.launch<OpenCardShortcutActivity>(bare).use { scenario ->
            val started = shadowOf(context as android.app.Application).nextStartedActivity

            assertThat(started.component?.className).isEqualTo(MainActivity::class.java.name)
            assertThat(started.openCard()).isNull()
            assertThat(scenario.state).isEqualTo(Lifecycle.State.DESTROYED) // closed at once, drawing nothing
        }
    }

    @Test
    fun theTrampoline_isPrivate_inATaskOfItsOwn_leavingNoTrace() {
        val info = context.packageManager.getActivityInfo(ComponentName(context, OpenCardShortcutActivity::class.java), 0)

        // Only LoyScan's own shortcuts start it: a launcher starts a shortcut as the app that published it.
        assertThat(info.exported).isFalse()
        // No affinity: the cleared task the launcher starts it in is never LoyScan's.
        assertThat(info.taskAffinity.orEmpty()).isEmpty()
        assertThat(info.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS).isEqualTo(ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS)
        assertThat(info.flags and ActivityInfo.FLAG_NO_HISTORY).isEqualTo(ActivityInfo.FLAG_NO_HISTORY)
        assertThat(info.theme).isEqualTo(android.R.style.Theme_NoDisplay)
    }

    /** The shortcut's intent as a launcher starts it: the platform adds these two flags to a shortcut's intent. */
    private fun launcherStart(cardId: String, color: String) =
        cardShortcutIntent(context, cardId, color).addFlags(LAUNCHER_FLAGS)

    private companion object {
        const val LAUNCHER_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    }
}
