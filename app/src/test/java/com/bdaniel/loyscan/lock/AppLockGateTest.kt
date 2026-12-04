package com.bdaniel.loyscan.lock

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bdaniel.loyscan.domain.RelockDelay
import com.bdaniel.loyscan.testing.FakeAuthenticator
import com.bdaniel.loyscan.testing.FakeElapsedTime
import com.bdaniel.loyscan.testing.FakeUserPreferencesRepository
import com.bdaniel.loyscan.testing.MainDispatcherRule
import com.bdaniel.loyscan.testing.ShownTexts
import com.bdaniel.loyscan.testing.WithFontScale
import com.bdaniel.loyscan.testing.assertTextFitsAndDoesNotOverlap
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** The app lock's gate (#20): the lock screen in place of the app until the user is recognised. */
@RunWith(AndroidJUnit4::class)
class AppLockGateTest {

    @get:Rule(order = 0)
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val preferences = FakeUserPreferencesRepository()
    private val time = FakeElapsedTime()
    private val authenticator = FakeAuthenticator()
    private lateinit var viewModel: AppLockViewModel

    @Test
    fun aLockedApp_showsTheLockScreenAndNoneOfTheApp_andAsksAtOnce() {
        setGate(lockOn = true)

        composeRule.onNodeWithText("LoyScan is locked").assertIsDisplayed()
        composeRule.onNodeWithText("Unlock").assertIsDisplayed()
        composeRule.onNodeWithText("My loyalty card").assertDoesNotExist()
        assertThat(authenticator.requests.map { it.title }).containsExactly("Unlock LoyScan")
    }

    @Test
    fun recognisingTheUser_showsTheApp() {
        setGate(lockOn = true)

        composeRule.runOnIdle { authenticator.answer(recognised = true) }

        composeRule.onNodeWithText("My loyalty card").assertIsDisplayed()
        composeRule.onNodeWithText("LoyScan is locked").assertDoesNotExist()
    }

    @Test
    fun aCancelledPrompt_leavesTheLockScreen_whoseUnlockAsksAgain() {
        setGate(lockOn = true)

        composeRule.runOnIdle { authenticator.answer(recognised = false) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("LoyScan is locked").assertIsDisplayed()
        assertThat(authenticator.requests).hasSize(1) // no prompt by itself after a cancel

        composeRule.onNodeWithText("Unlock").performClick()

        assertThat(authenticator.requests).hasSize(2)
    }

    @Test
    fun anUnlockedApp_showsTheApp_withoutAsking() {
        setGate(lockOn = false)

        composeRule.onNodeWithText("My loyalty card").assertIsDisplayed()
        assertThat(authenticator.requests).isEmpty()
    }

    @Test
    fun beforeTheSettingIsRead_neitherTheAppNorTheLockShows() {
        viewModel = AppLockViewModel(preferences, time) // not started yet: nothing decided
        composeRule.setContent { AppLockGate(viewModel, authenticator) { App() } }

        composeRule.onNodeWithText("My loyalty card").assertDoesNotExist()
        composeRule.onNodeWithText("LoyScan is locked").assertDoesNotExist()
    }

    @Test
    fun theApp_keepsItsStateAcrossALock() {
        setGate(lockOn = true)
        composeRule.runOnIdle { authenticator.answer(recognised = true) }
        composeRule.onNodeWithText("Tapped 0 times").performClick()
        composeRule.onNodeWithText("Tapped 1 times").assertIsDisplayed()

        composeRule.runOnIdle {
            viewModel.onStopped(changingConfigurations = false)
            time.advance(Duration.ofMinutes(1))
            viewModel.onStarted(canAuthenticate = true)
        }
        composeRule.onNodeWithText("LoyScan is locked").assertIsDisplayed()
        composeRule.onNodeWithText("Tapped 1 times").assertDoesNotExist()
        composeRule.runOnIdle { authenticator.answer(recognised = true) }

        composeRule.onNodeWithText("Tapped 1 times").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_noTextIsClippedOrOverlaps() { // Robolectric's default screen is 320dp wide
        setGate(lockOn = true, fontScale = 2f)

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_everyTextIsTranslated() {
        setGate(lockOn = true)
        val shown = ShownTexts(composeRule)
        shown.collect()

        shown.assertSeen("A LoyScan zárolva van", "Feloldás")
        shown.assertEveryTextIsTranslated()
        assertThat(authenticator.requests.map { it.title }).containsExactly("A LoyScan feloldása")
    }

    private fun setGate(lockOn: Boolean, fontScale: Float = 1f) {
        preferences.appLock.value = lockOn
        preferences.relockAfter.value = RelockDelay.SECONDS_30
        viewModel = AppLockViewModel(preferences, time).apply { onStarted(canAuthenticate = true) }
        composeRule.setContent {
            WithFontScale(fontScale) {
                AppLockGate(viewModel, authenticator) { App() }
            }
        }
    }

    /** Stands in for LoyScan: a card's name, and state that a lock must not lose. */
    @androidx.compose.runtime.Composable
    private fun App() {
        var taps by rememberSaveable { mutableIntStateOf(0) }
        Column {
            Text("My loyalty card")
            Button(onClick = { taps++ }) { Text("Tapped $taps times") }
        }
    }
}
