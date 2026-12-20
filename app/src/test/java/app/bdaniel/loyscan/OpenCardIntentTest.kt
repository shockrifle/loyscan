package app.bdaniel.loyscan

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import app.bdaniel.loyscan.shortcuts.OpenCardShortcutActivity
import org.junit.Test
import org.junit.runner.RunWith

/** The intent a home-screen widget tile fires to open its card (#11), and what [MainActivity] reads back from it. */
@RunWith(AndroidJUnit4::class)
class OpenCardIntentTest {

    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun anOpenCardIntent_targetsLoyScan_andCarriesTheCardAndItsColour() {
        val intent = openCardIntent(context, cardId = "card-7", color = "#112233")

        assertThat(intent.component?.className).isEqualTo(MainActivity::class.java.name)
        assertThat(intent.openCard()).isEqualTo(OpenCard("card-7", "#112233"))
    }

    @Test
    fun anOpenCardIntent_isSingleTop_soAWarmTapReachesTheRunningActivity() { // #11
        val intent = openCardIntent(context, "card-7", "#112233")

        assertThat(intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP).isEqualTo(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    @Test
    fun theAppIntent_targetsLoyScan_singleTop_andOpensNoCard() { // #103: the empty widget's tap
        val intent = openAppIntent(context)

        assertThat(intent.component?.className).isEqualTo(MainActivity::class.java.name)
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP).isEqualTo(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        assertThat(intent.openCard()).isNull()
    }

    @Test
    fun anIntentWithoutACardId_isNoOpenCard() {
        assertThat(Intent(context, MainActivity::class.java).openCard()).isNull()
    }

    @Test
    fun anOpenCardReopenedFromRecents_isNoOpenCard() { // it was handled when it arrived
        val reopened = openCardIntent(context, "card-7", "#112233")
            .addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)

        assertThat(reopened.openCard()).isNull()
    }

    @Test
    fun anOpenCardWithNoColour_readsBackWithAnEmptyColour() { // Detail tolerates an empty/malformed colour
        val intent = Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN_CARD_ID, "card-7")

        assertThat(intent.openCard()).isEqualTo(OpenCard("card-7", ""))
    }

    @Test
    fun aShortcutIntent_hasAnActionOfItsOwn_andCarriesTheCardAndItsColour() { // #23: a shortcut's intent needs an action
        val intent = cardShortcutIntent(context, cardId = "card-7", color = "#112233")

        assertThat(intent.action).isEqualTo(ACTION_OPEN_CARD)
        assertThat(intent.openCard()).isEqualTo(OpenCard("card-7", "#112233"))
    }

    @Test
    fun aShortcutIntent_targetsTheTrampoline_notLoyScanItself() { // #23: a launcher clears the task it starts
        val intent = cardShortcutIntent(context, "card-7", "#112233")

        assertThat(intent.component?.className).isEqualTo(OpenCardShortcutActivity::class.java.name)
    }
}
