package app.bdaniel.loyscan.shortcuts

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.MainActivity
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.testing.CARD_ID
import app.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import app.bdaniel.loyscan.testing.aLoyaltyCardEntity
import app.bdaniel.loyscan.testing.aStoreEntity
import app.bdaniel.loyscan.testing.cardId
import com.google.common.truth.Truth.assertThat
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
import org.robolectric.shadows.ShadowLooper
import javax.inject.Inject

/**
 * The launcher shortcuts follow the cards while LoyScan is open (#23), end to end: `MainActivity` with real Hilt and Room,
 * and Robolectric's `ShortcutManager`.
 */
@HiltAndroidTest
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
@RunWith(AndroidJUnit4::class)
class AppShortcutsTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject
    lateinit var db: AppDatabase

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            db.storeDao().insert(aStoreEntity(name = "Test Store", color = "#336699"))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(label = "Family", useCount = 2))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), useCount = 0))
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    @Test
    fun openingLoyScan_publishesTheUsedCardsShortcuts() {
        scenario = ActivityScenario.launch(Intent(context, MainActivity::class.java))

        waitForShortcuts(listOf(CARD_ID))
        assertThat(ShortcutManagerCompat.getDynamicShortcuts(context).single().shortLabel.toString()).isEqualTo("Family")
    }

    @Test
    fun aCardDeletedWhileOpen_leavesTheShortcuts_andAUseCountedAddsOne() {
        scenario = ActivityScenario.launch(Intent(context, MainActivity::class.java))
        waitForShortcuts(listOf(CARD_ID))

        runBlocking { db.loyaltyCardDao().recordUse(cardId(2), java.time.Instant.EPOCH) }
        waitForShortcuts(listOf(CARD_ID, cardId(2)))

        runBlocking { db.loyaltyCardDao().deleteByIds(setOf(CARD_ID)) }
        waitForShortcuts(listOf(cardId(2)))
    }

    @Test
    fun aChangeWhileLoyScanIsInTheBackground_isPublishedWhenItIsBack() {
        scenario = ActivityScenario.launch(Intent(context, MainActivity::class.java))
        waitForShortcuts(listOf(CARD_ID))
        scenario!!.moveToState(Lifecycle.State.CREATED) // stopped: not followed

        runBlocking { db.loyaltyCardDao().deleteByIds(setOf(CARD_ID)) }

        scenario!!.moveToState(Lifecycle.State.RESUMED)
        waitForShortcuts(emptyList())
    }

    /**
     * Waits until the long-press menu's shortcuts are those of [ids], in rank order. It idles the main looper itself, where
     * the updater collects: a condition that reads no Compose node doesn't pump it.
     */
    private fun waitForShortcuts(ids: List<String>) = composeRule.waitUntil(WAIT_TIMEOUT_MS) {
        ShadowLooper.idleMainLooper()
        ShortcutManagerCompat.getDynamicShortcuts(context).sortedBy { it.rank }.map { it.id } == ids
    }
}
