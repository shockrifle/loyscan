package app.bdaniel.loyscan

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.data.repository.UserPreferencesRepository
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.RelockDelay
import app.bdaniel.loyscan.shortcuts.OpenCardShortcutActivity
import app.bdaniel.loyscan.testing.CARD_ID
import app.bdaniel.loyscan.testing.FakeAuthenticator
import app.bdaniel.loyscan.testing.FakeElapsedTime
import app.bdaniel.loyscan.testing.FakePictureReader
import app.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import app.bdaniel.loyscan.testing.aLoyaltyCardEntity
import app.bdaniel.loyscan.testing.aStoreEntity
import app.bdaniel.loyscan.ui.scanner.PictureScan
import app.bdaniel.loyscan.domain.ScannedBarcode
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import javax.inject.Inject

/**
 * The app lock end to end (#20): `MainActivity` and `ShareActivity` with real Hilt, navigation and Room, the phone's
 * prompt a [FakeAuthenticator] and time away a [FakeElapsedTime].
 */
@HiltAndroidTest
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
@RunWith(AndroidJUnit4::class)
class AppLockFlowTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject
    lateinit var db: AppDatabase

    @Inject
    lateinit var preferences: UserPreferencesRepository

    @Inject
    lateinit var authenticator: FakeAuthenticator

    @Inject
    lateinit var time: FakeElapsedTime

    @Inject
    lateinit var pictureReader: FakePictureReader

    private var scenario: ActivityScenario<out MainActivity>? = null

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            db.storeDao().insert(aStoreEntity(name = "Test Store", color = "#336699", logo = null))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(label = "My loyalty card"))
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    @Test
    fun withTheLockOn_aFreshStartShowsTheLockScreenAndNoCard_untilTheUserIsRecognised() {
        lockOn()

        open()

        waitForText("LoyScan is locked")
        composeRule.onNodeWithText("My loyalty card").assertDoesNotExist()
        composeRule.onNodeWithText("My Cards").assertDoesNotExist()
        assertThat(authenticator.requests).hasSize(1)

        recognise()

        waitForText("My loyalty card")
        composeRule.onNodeWithText("LoyScan is locked").assertDoesNotExist()
    }

    @Test
    fun aCancelledPrompt_keepsTheAppOpenOnTheLockScreen() {
        lockOn()
        open()
        waitForText("LoyScan is locked")

        composeRule.runOnIdle { authenticator.answer(recognised = false) }

        composeRule.onNodeWithText("Unlock").performClick()
        assertThat(scenario!!.state).isEqualTo(Lifecycle.State.RESUMED)
        assertThat(authenticator.requests).hasSize(2)
        composeRule.onNodeWithText("My loyalty card").assertDoesNotExist()
    }

    @Test
    fun withTheLockOff_LoyScanOpensStraightToTheCardList() {
        open()

        waitForText("My loyalty card")
        assertThat(authenticator.requests).isEmpty()
    }

    @Test
    fun withTheLockOn_onAPhoneThatCantAuthenticate_LoyScanOpensUnlocked() {
        lockOn()
        authenticator.able = false

        open()

        waitForText("My loyalty card")
        assertThat(authenticator.requests).isEmpty()
    }

    @Test
    fun aReturnAfterTheChosenTimeAway_locksAgain_andTheOpenCardIsBackAfterUnlocking() {
        lockOn(RelockDelay.SECONDS_30)
        open()
        recognise()
        waitForText("My loyalty card")
        composeRule.onNodeWithText("My loyalty card").performClick()
        waitForText("Test Store") // the card's screen: its band names the store

        scenario!!.moveToState(Lifecycle.State.CREATED)
        time.advance(Duration.ofSeconds(30))
        scenario!!.moveToState(Lifecycle.State.RESUMED)

        waitForText("LoyScan is locked")
        composeRule.onNodeWithText("Test Store").assertDoesNotExist()
        assertThat(authenticator.requests).hasSize(2)
        recognise()
        waitForText("Test Store")
    }

    @Test
    fun aReturnSoonerThanTheChosenTime_staysUnlocked() {
        lockOn(RelockDelay.MINUTE_1)
        open()
        recognise()
        waitForText("My loyalty card")

        scenario!!.moveToState(Lifecycle.State.CREATED)
        time.advance(Duration.ofSeconds(59))
        scenario!!.moveToState(Lifecycle.State.RESUMED)

        waitForText("My loyalty card")
        composeRule.onNodeWithText("LoyScan is locked").assertDoesNotExist()
        assertThat(authenticator.requests).hasSize(1)
    }

    @Test
    fun aRotation_neverLocks_evenWithImmediately() {
        lockOn(RelockDelay.IMMEDIATELY)
        open()
        recognise()
        waitForText("My loyalty card")

        scenario!!.recreate()

        waitForText("My loyalty card")
        composeRule.onNodeWithText("LoyScan is locked").assertDoesNotExist()
        assertThat(authenticator.requests).hasSize(1)
    }

    @Test
    fun aRotationWhileLocked_doesNotOpenASecondPrompt() {
        lockOn()
        open()
        waitForText("LoyScan is locked")

        scenario!!.recreate()

        waitForText("LoyScan is locked")
        assertThat(authenticator.requests).hasSize(1)
        recognise() // the prompt opened before the rotation still unlocks
        waitForText("My loyalty card")
    }

    @Test
    fun aTripToTheBrowser_isNotTimeAway() { // what "Find a logo online" does
        unlockedWithImmediately()

        scenario!!.onActivity { it.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))) }
        awayFor(Duration.ofMinutes(4))

        waitForText("My loyalty card")
        composeRule.onNodeWithText("LoyScan is locked").assertDoesNotExist()
    }

    @Test
    fun aTripToAPickerForAResult_isNotTimeAway() { // the camera app, a photo or document picker
        unlockedWithImmediately()

        scenario!!.onActivity {
            it.activityResultRegistry.register("test", ActivityResultContracts.OpenDocument()) {}.launch(arrayOf("*/*"))
        }
        awayFor(Duration.ofMinutes(4))

        waitForText("My loyalty card")
        composeRule.onNodeWithText("LoyScan is locked").assertDoesNotExist()
    }

    @Test
    fun aTripThatFailedToStart_doesNotExemptTheNextTimeAway() { // no browser for "Find a logo online"
        unlockedWithImmediately()
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).checkActivities(true)

        scenario!!.onActivity {
            assertThrows(ActivityNotFoundException::class.java) {
                it.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")))
            }
        }
        awayFor(Duration.ZERO) // Home, and back

        waitForText("LoyScan is locked")
    }

    @Test
    fun theAppLockSwitchInSettings_asksThePhone_thenTurnsTheLockOn() {
        open()
        waitForText("My loyalty card")
        composeRule.onNodeWithContentDescription("Settings").performClick()
        waitForText("App lock")

        composeRule.onNodeWithText("App lock").performClick()
        recognise()

        waitForText("Lock after") // shown once the stored setting reads back as on
        assertThat(authenticator.requests.map { it.title }).containsExactly("Confirm it's you")
    }

    @Test
    fun aWidgetTapWhileLocked_opensItsCardOnceUnlocked() {
        lockOn()

        scenario = ActivityScenario.launch<MainActivity>(
            openCardIntent(ApplicationProvider.getApplicationContext(), CARD_ID, "#336699"),
        )

        waitForText("LoyScan is locked")
        composeRule.onNodeWithText("Test Store").assertDoesNotExist()
        recognise()
        waitForText("Test Store")
    }

    @Test
    fun aShortcutTapWhileLocked_opensItsCardOnceUnlocked() { // #23
        lockOn()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val tap = cardShortcutIntent(context, CARD_ID, "#336699")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<OpenCardShortcutActivity>(tap).close()

        scenario = ActivityScenario.launch<MainActivity>(shadowOf(context).nextStartedActivity)

        waitForText("LoyScan is locked")
        composeRule.onNodeWithText("Test Store").assertDoesNotExist()
        recognise()
        waitForText("Test Store")
    }

    @Test
    fun theShortcuts_arePublished_whileTheLockIsOn() { // #23: as the widget, they show the cards' names
        runBlocking { db.loyaltyCardDao().setUsage(CARD_ID, useCount = 1, lastUsedAt = null) }
        lockOn()

        open()

        waitForText("LoyScan is locked")
        val context = ApplicationProvider.getApplicationContext<Application>()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) {
            ShadowLooper.idleMainLooper() // where the updater collects: a condition that reads no node doesn't pump it
            ShortcutManagerCompat.getDynamicShortcuts(context).map { it.id } == listOf(CARD_ID)
        }
        composeRule.onNodeWithText("LoyScan is locked").assertExists()
    }

    @Test
    fun aPictureSharedWhileLocked_opensOnceUnlocked() {
        lockOn()
        pictureReader.result = PictureScan.Found(ScannedBarcode("5901234123457", BarcodeFormat.EAN_13))

        scenario = ActivityScenario.launch<ShareActivity>(
            Intent(ApplicationProvider.getApplicationContext(), ShareActivity::class.java)
                .setAction(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://media/picker/0/42")),
        )

        waitForText("LoyScan is locked")
        composeRule.onNodeWithText("Choose store").assertDoesNotExist()
        recognise()
        waitForText("Choose store")
    }

    @Test
    fun withTheLockOn_theWindowIsSecure_soRecentsShowsNothingAndScreenshotsAreBlocked() {
        lockOn()

        open()

        awaitSecure()
    }

    @Test
    fun withTheLockOn_aSharesWindowIsSecureToo() {
        lockOn()

        scenario = ActivityScenario.launch<ShareActivity>(
            Intent(ApplicationProvider.getApplicationContext(), ShareActivity::class.java),
        )

        awaitSecure()
    }

    @Test
    fun withTheLockOff_theWindowIsNotSecure() {
        open()

        waitForText("My loyalty card")
        assertThat(isSecure()).isFalse()
    }

    @Test
    fun withTheLockOn_onAPhoneThatCantAuthenticate_theWindowIsNotSecure() {
        lockOn()
        authenticator.able = false

        open()

        waitForText("My loyalty card")
        assertThat(isSecure()).isFalse()
    }

    @Test
    fun theAppLockSwitchInSettings_securesTheWindowAtOnce_andTurningItOffClearsIt() {
        open()
        waitForText("My loyalty card")
        composeRule.onNodeWithContentDescription("Settings").performClick()
        waitForText("App lock")

        composeRule.onNodeWithText("App lock").performClick()
        recognise()
        awaitSecure()

        composeRule.onNodeWithText("App lock").performClick()
        recognise()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText("Lock after")).fetchSemanticsNodes().isEmpty() }
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { !isSecure() }
    }

    private fun lockOn(delay: RelockDelay = RelockDelay.SECONDS_30) = runBlocking {
        preferences.setAppLock(true)
        preferences.setRelockAfter(delay)
    }

    private fun unlockedWithImmediately() {
        lockOn(RelockDelay.IMMEDIATELY)
        open()
        recognise()
        waitForText("My loyalty card")
    }

    /** LoyScan stops (another app in front, or Home) for [duration] and comes back. */
    private fun awayFor(duration: Duration) {
        scenario!!.moveToState(Lifecycle.State.CREATED)
        time.advance(duration)
        scenario!!.moveToState(Lifecycle.State.RESUMED)
    }

    private fun open() {
        scenario = ActivityScenario.launch(Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java))
    }

    private fun isSecure(): Boolean {
        var flags = 0
        scenario!!.onActivity { flags = it.window.attributes.flags }
        return flags and FLAG_SECURE != 0
    }

    private fun awaitSecure() = composeRule.waitUntil(WAIT_TIMEOUT_MS) { isSecure() }

    private fun recognise() = composeRule.runOnIdle { authenticator.answer(recognised = true) }

    private fun waitForText(text: String) =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
}
