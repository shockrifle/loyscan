package app.bdaniel.loyscan

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.shortcuts.OpenCardShortcutActivity
import app.bdaniel.loyscan.testing.CARD_ID
import app.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import app.bdaniel.loyscan.testing.aLoyaltyCardEntity
import app.bdaniel.loyscan.testing.aStoreEntity
import app.bdaniel.loyscan.testing.cardId
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import javax.inject.Inject

/**
 * A home-screen widget tile opens its card (#11), end to end: `MainActivity` started by the open-card intent with real
 * Hilt, navigation and Room. A cold launch is the dead-process case the issue asks about — nothing of the app is alive
 * when the intent arrives. A launcher shortcut's tap takes the same path once its trampoline hands the card on (#23).
 */
@HiltAndroidTest
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
@RunWith(AndroidJUnit4::class)
class WidgetTapOpensCardTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject
    lateinit var db: AppDatabase

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            db.storeDao().insert(aStoreEntity(name = "Test Store", color = "#336699"))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(label = "My loyalty card"))
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    @Test
    fun aColdOpenCardIntent_opensThatCardsDetail_fromADeadProcess() {
        val intent = openCardIntent(ApplicationProvider.getApplicationContext(), CARD_ID, "#336699")

        scenario = ActivityScenario.launch(intent)

        waitForText("Test Store") // the detail top bar is the store name — it is not shown on the list tile
        composeRule.onNodeWithText("My loyalty card").assertExists()
    }

    @Test
    fun aWarmOpenCardIntent_opensTheCard_whileTheAppIsAlreadyRunning() {
        scenario = ActivityScenario.launch(Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java))
        waitForText("My Cards") // the app opens on the card list

        val intent = openCardIntent(ApplicationProvider.getApplicationContext(), CARD_ID, "#336699")
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, intent) }

        waitForText("Test Store")
        composeRule.onNodeWithText("My loyalty card").assertExists()
    }

    @Test
    fun aShortcutTap_opensItsCardOverTheList_fromADeadProcess() { // #23
        scenario = ActivityScenario.launch(handedOnByTheShortcutTrampoline(CARD_ID, "#336699"))

        waitForText("Test Store")
        composeRule.onNodeWithText("My loyalty card").assertExists()
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("My Cards") // over the list, as a widget tap (#213)
    }

    @Test
    fun aShortcutTap_opensItsCard_inTheRunningApp() { // #23
        scenario = ActivityScenario.launch(Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java))
        waitForText("My Cards")

        val intent = handedOnByTheShortcutTrampoline(CARD_ID, "#336699")
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, intent) }

        waitForText("Test Store")
        composeRule.onNodeWithText("My loyalty card").assertExists()
    }

    @Test
    fun aWarmOpenCardIntent_withAnotherCardsScreenOpen_opensTheTappedCard() { // #213
        runBlocking {
            db.storeDao().insert(aStoreEntity(id = "store-a", name = "Store A", color = "#aa0000"))
            db.storeDao().insert(aStoreEntity(id = "store-b", name = "Store B", color = "#0000bb"))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(11), storeId = "store-a"))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(12), storeId = "store-b"))
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        scenario = ActivityScenario.launch(openCardIntent(context, cardId(11), "#aa0000"))
        waitForText("Store A") // card A's screen: its top bar is the store name, which a list tile never shows as text

        val intent = openCardIntent(context, cardId(12), "#0000bb")
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, intent) }

        waitForText("Store B")
        waitForTextToGo("Store A")
    }

    private fun waitForText(text: String) =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** A screen that is leaving can still show [text] for a while, so asserting it is gone at once is racy (#62). */
    private fun waitForTextToGo(text: String) =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    /**
     * What a launcher shortcut's tap reaches LoyScan as (#23): the shortcut's intent, started as a launcher starts it, in
     * the trampoline, which hands the card on.
     */
    private fun handedOnByTheShortcutTrampoline(cardId: String, color: String): Intent {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val tap = cardShortcutIntent(context, cardId, color)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<OpenCardShortcutActivity>(tap).close()
        return org.robolectric.Shadows.shadowOf(context).nextStartedActivity
    }
}
