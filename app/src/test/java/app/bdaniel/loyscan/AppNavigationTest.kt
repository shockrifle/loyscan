package app.bdaniel.loyscan

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Instant
import app.bdaniel.loyscan.ui.CARD_TILE_LOGO_TAG
import androidx.compose.ui.test.hasClickAction
import androidx.core.view.WindowCompat
import app.bdaniel.loyscan.ui.CARD_TILE_PHOTO_TAG
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
import android.os.Looper
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.data.photos.FileCardPhotos
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.CardUsage
import app.bdaniel.loyscan.testing.STORE_ID
import app.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import app.bdaniel.loyscan.data.repository.LoyaltyCardRepository
import app.bdaniel.loyscan.testing.aLoyaltyCardEntity
import app.bdaniel.loyscan.testing.aStoreEntity
import app.bdaniel.loyscan.testing.anAppTask
import app.bdaniel.loyscan.testing.cardId
import app.bdaniel.loyscan.testing.pickStore
import app.bdaniel.loyscan.testing.writeOnePixelPng
import com.google.common.truth.Truth.assertThat
import coil.ImageLoader
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import javax.inject.Inject
import org.robolectric.shadows.ShadowLooper
import org.robolectric.Shadows.shadowOf

/**
 * Smoke test of the wired-up app: `MainActivity` with real Hilt, navigation, ViewModels and Room (in memory, see
 * `InMemoryDatabaseModule`). Screen details belong in the per-screen tests.
 */
@HiltAndroidTest
// A typical phone: on Robolectric's default 320x470dp screen the detail's number is below the fold.
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
@RunWith(AndroidJUnit4::class)
class AppNavigationTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var db: AppDatabase

    @Inject
    lateinit var cardRepository: LoyaltyCardRepository

    @Inject
    lateinit var photos: FileCardPhotos

    @Inject
    lateinit var imageLoader: ImageLoader

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            db.storeDao().insert(aStoreEntity(name = "Test Store", logo = null))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(label = "Gold card", number = "0042"))
        }
    }

    @Test
    fun tappingACard_opensItsDetail_andBackReturnsToTheList() {
        // A tile shows the card's label; the number is only on the detail screen.
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()

        waitForText("0042")
        composeRule.onNodeWithText("0042").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("My Cards").assertIsDisplayed()
        composeRule.onNodeWithText("0042").assertDoesNotExist()
    }

    @Test
    fun loyScansOwnTask_staysInRecents_onTheListAndOnACard() { // #85: only a share's task leaves them
        val task = anAppTask(id = 0) // as Robolectric numbers the activity's
        shadowOf(composeRule.activity.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")
        composeRule.waitForIdle()
        assertThat(shadowOf(task).isExcludedFromRecents).isFalse()

        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("Gold card")
        composeRule.waitForIdle()
        assertThat(shadowOf(task).isExcludedFromRecents).isFalse()
    }

    @Test
    fun detailsFullBrightness_isRestoredOnBack() {
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        // The destination is resumed, and brightens, only once the enter transition has finished.
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { brightness == BRIGHTNESS_OVERRIDE_FULL }

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()

        assertThat(brightness).isEqualTo(BRIGHTNESS_OVERRIDE_NONE)
    }

    /** Whether the window draws dark status bar icons, as the system reads it (#233). */
    private val darkStatusBarIcons get() = composeRule.activity.window.let {
        WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars
    }

    @Test
    @Config(qualifiers = "+night")
    fun inDarkMode_aLightCard_drawsDarkStatusBarIcons_andBackGivesTheAppsLightOnesBack() { // #233
        runBlocking {
            db.storeDao().insert(aStoreEntity(id = "00000000-0000-0000-0000-0000000000a2", name = "Sun Store", color = "#FFEB3B"))
            db.loyaltyCardDao().insert(
                aLoyaltyCardEntity(id = "00000000-0000-0000-0000-0000000000b2", storeId = "00000000-0000-0000-0000-0000000000a2", label = "Sun card"),
            )
        }
        waitForText("Sun card")
        assertThat(darkStatusBarIcons).isFalse()

        composeRule.onNodeWithText("Sun card").performClick()
        // The destination is resumed, and sets the icons, only once the enter transition has finished.
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { darkStatusBarIcons }

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        assertThat(darkStatusBarIcons).isFalse()
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun inLightMode_aDarkCard_drawsLightStatusBarIcons_andBackGivesTheAppsDarkOnesBack() { // #233
        waitForText("Gold card") // its store is #336699
        assertThat(darkStatusBarIcons).isTrue()

        composeRule.onNodeWithText("Gold card").performClick()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { !darkStatusBarIcons }

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        assertThat(darkStatusBarIcons).isTrue()
    }

    /** The fixture card's uses, read back through the repository. */
    private val goldCardUses get() = runBlocking { cardRepository.getAllWithStore().first().single().useCount }

    /** Lets [millis] of the main looper's time pass, where the card screen's 2 s run (#292). */
    private fun stayFor(millis: Long) {
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(millis))
        composeRule.waitForIdle()
    }

    @Test
    fun aCardLeftOpenFor2s_countsOneUse() { // #292
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")

        stayFor(2_000)

        composeRule.waitUntil(WAIT_TIMEOUT_MS) { goldCardUses == 1 }
    }

    @Test
    fun editingACardAtOnce_countsNoUseWhileTheFormIsOpen_andBackStartsAFresh2s() { // #292
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")
        composeRule.onNodeWithContentDescription("Edit").performClick()
        waitForTheCardFormToLoad()

        stayFor(5_000)
        assertThat(goldCardUses).isEqualTo(0)
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForTheCardFormToClose()
        stayFor(2_000)

        composeRule.waitUntil(WAIT_TIMEOUT_MS) { goldCardUses == 1 }
    }

    @Test
    fun aCardTurnedAfterItsUseCounted_countsNoSecondUse() { // #292: the ViewModel outlives the rotation
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")
        stayFor(2_000)
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { goldCardUses == 1 }

        composeRule.activityRule.scenario.recreate()
        waitForText("0042")
        stayFor(5_000)

        assertThat(goldCardUses).isEqualTo(1)
    }

    @Test
    fun resetUsage_survivesARotation_andUndoStillPutsItBack() { // #292
        val id = runBlocking { cardRepository.getAllWithStore().first().single().id }
        val lastUsed = Instant.parse("2026-12-01T10:00:00Z")
        runBlocking { cardRepository.restoreUsage(id, CardUsage(useCount = 4, lastUsedAt = lastUsed)) }
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")

        // Before the opening's 2 s are up: the reset settles it, so no use counts after.
        composeRule.onNodeWithText("Reset usage").performScrollTo().performClick()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { goldCardUses == 0 }
        composeRule.activityRule.scenario.recreate()
        waitForText("Usage reset")
        composeRule.onNodeWithText("Undo").performClick()

        composeRule.waitUntil(WAIT_TIMEOUT_MS) { goldCardUses == 4 }
        stayFor(5_000)
        assertThat(runBlocking { cardRepository.getAllWithStore().first().single() }.let { it.useCount to it.lastUsedAt })
            .isEqualTo(4 to lastUsed)
    }

    @Test
    fun resettingTheSelectedCardsUsage_survivesARotation_andUndoStillPutsItBack() { // #292 slice 3
        val id = runBlocking { cardRepository.getAllWithStore().first().single().id }
        val lastUsed = Instant.parse("2026-12-01T10:00:00Z")
        runBlocking { cardRepository.restoreUsage(id, CardUsage(useCount = 4, lastUsedAt = lastUsed)) }
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performTouchInput { longClick() }

        composeRule.onNodeWithContentDescription("More options").performClick()
        composeRule.onNodeWithText("Reset usage").performClick()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { goldCardUses == 0 }
        composeRule.activityRule.scenario.recreate()
        waitForText("Usage reset")
        composeRule.onNodeWithText("Undo").performClick()

        composeRule.waitUntil(WAIT_TIMEOUT_MS) { goldCardUses == 4 }
        assertThat(runBlocking { cardRepository.getAllWithStore().first().single() }.lastUsedAt).isEqualTo(lastUsed)
    }

    @Test
    fun leavingTheListForSettings_forgetsTheUsageResetsUndo() { // #292 slice 3
        val id = runBlocking { cardRepository.getAllWithStore().first().single().id }
        runBlocking { cardRepository.restoreUsage(id, CardUsage(useCount = 4, lastUsedAt = Instant.parse("2026-12-01T10:00:00Z"))) }
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performTouchInput { longClick() }
        composeRule.onNodeWithContentDescription("More options").performClick()
        composeRule.onNodeWithText("Reset usage").performClick()
        waitForText("Usage reset")

        composeRule.onNodeWithContentDescription("Settings").performClick()
        waitForText("About")
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("Gold card")

        composeRule.onNodeWithText("Usage reset").assertDoesNotExist()
        assertThat(goldCardUses).isEqualTo(0)
    }

    @Test
    fun onAPhone_onlyTheCardRotates() { // #63
        waitForText("Gold card")
        assertThat(requestedOrientation).isEqualTo(SCREEN_ORIENTATION_PORTRAIT)

        composeRule.onNodeWithText("Gold card").performClick()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { requestedOrientation == SCREEN_ORIENTATION_UNSPECIFIED }

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { requestedOrientation == SCREEN_ORIENTATION_PORTRAIT }
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Choose store")
        assertThat(requestedOrientation).isEqualTo(SCREEN_ORIENTATION_PORTRAIT)
    }

    @Test
    fun about_opensFromSettings_saysLoyScanIsNotAffiliated_andBackReturnsToSettings_thenTheList() { // #150, #19
        waitForText("Gold card")
        composeRule.onNodeWithContentDescription("Settings").performClick()
        waitForText("About")
        composeRule.onNodeWithText("About").performClick()
        waitForText("Version ${BuildConfig.VERSION_NAME}")

        composeRule.onNodeWithText("not affiliated with or endorsed by the retailers", substring = true).assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForTextToGo("Version ${BuildConfig.VERSION_NAME}")
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("Gold card")
    }

    @Test
    fun addCard_opensTheStorePicker_pickingAStoreOpensTheScanner_andBackReturnsToThePicker() {
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Choose store")

        composeRule.pickStore("Test Store")
        waitForText("Scan card")

        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("Choose store")
        composeRule.onNodeWithText("Scan card").assertDoesNotExist()
    }

    @Test
    fun otherCard_opensTheScanner_andBackFromTheNewStoreForm_returnsToThePicker() { // #188
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Other card")
        composeRule.onNodeWithText("Other card").performClick()
        waitForText("Scan card")
        composeRule.onNodeWithText("Enter manually").performClick()
        waitForText("New store")

        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("Choose store")
        composeRule.onNodeWithText("New store").assertDoesNotExist()
        composeRule.onNodeWithText("Scan card").assertDoesNotExist()
    }

    @Test
    fun backFromTheCardFormOfANewStore_returnsToThePicker_whichListsTheStore() { // #188
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Other card")
        composeRule.onNodeWithText("Other card").performClick()
        waitForText("Enter manually")
        composeRule.onNodeWithText("Enter manually").performClick()
        waitForText("New store")
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithText("Create").performScrollTo().performClick()
        waitForText("Card number")

        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("Choose store")
        waitForTextToGo("Card number")
        composeRule.onNodeWithText("New store").assertDoesNotExist()
        waitForText("My Shop") // the picker's rows load after its title (#217)
        composeRule.onNodeWithText("My Shop").assertIsDisplayed()
    }

    @Test
    fun aNewStoreNamedAsAListedStore_useOpensThatStoresCardForm_andBackReturnsToThePicker() { // #188
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Other card")
        composeRule.onNodeWithText("Other card").performClick()
        waitForText("Enter manually")
        composeRule.onNodeWithText("Enter manually").performClick()
        waitForText("New store")
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("test store")
        waitForText("Test Store is already in the store list")
        composeRule.onNodeWithText("Use Test Store").performClick()
        waitForText("Card number")
        composeRule.onNodeWithText("New store").assertDoesNotExist()
        composeRule.onNodeWithText("Test Store").assertExists()

        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("Choose store")
        waitForTextToGo("Card number")
        composeRule.onNodeWithText("test store").assertDoesNotExist() // no store was created
    }

    @Test
    fun addingACardByHand_savesIt_opensIt_andBackReturnsToTheListWithIt() {
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForText("Enter manually")
        composeRule.onNodeWithText("Enter manually").performClick()
        waitForText("Card number")

        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Silver card")
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("777")
        composeRule.onNodeWithText("Save").performClick()

        waitForTheCardFormToClose()
        waitForText("Silver card")
        composeRule.onNodeWithText("777").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("My Cards")
        // Both tiles: each is described as its store and label.
        assertThat(composeRule.onAllNodesWithContentDescription("Test Store, ", substring = true).fetchSemanticsNodes()).hasSize(2)
    }

    @Test
    fun addingACard_offersAnother_whichOpensThePicker_andBackReturnsToTheNewCard() { // #6
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForText("Enter manually")
        composeRule.onNodeWithText("Enter manually").performClick()
        waitForText("Card number")
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("777")
        composeRule.onNodeWithText("Save").performClick()
        waitForTheCardFormToClose()

        waitForText("Add another")
        composeRule.onNodeWithText("Add another").performClick()
        waitForText("Choose store")
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText("Choose store")).fetchSemanticsNodes().isEmpty() }
        composeRule.onNodeWithText("777").assertIsDisplayed()
        composeRule.onNodeWithText("Card added").assertDoesNotExist() // offered once
    }

    @Test
    fun addingACardForANewCustomStore_createsTheStore_savesTheCard_andTheListShowsIt() { // #6, #188: scan first
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Other card")
        composeRule.onNodeWithText("Other card").performClick()
        waitForText("Enter manually")
        composeRule.onNodeWithText("Enter manually").performClick()
        waitForText("New store")

        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithText("Create").performScrollTo().performClick()
        waitForText("Card number")
        composeRule.onNodeWithText("My Shop").assertIsDisplayed()
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("4242")
        composeRule.onNodeWithText("Save").performClick()

        waitForTheCardFormToClose()
        waitForText("4242")
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("My Cards")
        composeRule.onNodeWithContentDescription("My Shop").assertIsDisplayed() // the tile, read as its store (#183)
    }

    @Test
    fun editingACardsLabel_savesIt_showsTheCard_andBackReturnsToTheList() { // #8
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")

        composeRule.onNodeWithContentDescription("Edit").performClick()
        waitForTheCardFormToLoad()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextClearance()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Silver card")
        composeRule.onNodeWithText("Save").performClick()

        waitForTheCardFormToClose()
        waitForText("Silver card")
        composeRule.onNodeWithText("0042").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("My Cards")
        assertThat(runBlocking { db.loyaltyCardDao().getAllWithStore().first() }.single().loyaltyCard.label).isEqualTo("Silver card")
    }

    @Test
    fun backFromAnEditedCardForm_asksToSaveChanges_andDiscardReturnsToTheCardAsItWas() { // #209
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")
        composeRule.onNodeWithContentDescription("Edit").performClick()
        waitForTheCardFormToLoad()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextReplacement("Silver card")

        composeRule.waitForIdle()
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        waitForText("Save changes?")
        composeRule.onNodeWithText("Discard").performClick()

        waitForTheCardFormToClose()
        waitForText("Gold card")
        composeRule.onNodeWithText("0042").assertIsDisplayed()
        assertThat(runBlocking { db.loyaltyCardDao().getAllWithStore().first() }.single().loyaltyCard.label).isEqualTo("Gold card")
    }

    @Test
    fun aNoteWrittenInTheCardForm_isShownOnTheCard_andKeptByTheNextEdit() { // #9
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")

        composeRule.onNodeWithContentDescription("Edit").performClick()
        waitForTheCardFormToLoad()
        composeRule.onNodeWithTag(CARD_NOTE_TAG).performScrollTo().performTextInput("PIN hint: birthday")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        waitForTheCardFormToClose()
        waitForText("PIN hint: birthday")

        composeRule.onNodeWithContentDescription("Edit").performClick()
        waitForTheCardFormToLoad()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextClearance()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Silver card")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        waitForTheCardFormToClose()
        waitForText("Silver card")

        composeRule.onNodeWithTag(CARD_NOTE_TAG).performScrollTo().assertTextEquals("PIN hint: birthday")
        assertThat(runBlocking { db.loyaltyCardDao().getAllWithStore().first() }.single().loyaltyCard.note)
            .isEqualTo("PIN hint: birthday")
    }

    @Test
    fun movingACardToAnotherStore_savesIt_andTheCardShowsThatStore() { // #8
        runBlocking { db.storeDao().insert(aStoreEntity(id = "other", name = "Other Store")) }
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")

        composeRule.onNodeWithContentDescription("Edit").performClick()
        waitForText("Change store")
        composeRule.onNodeWithText("Change store").performClick()
        waitForText("Other Store")
        composeRule.onNodeWithText("Other Store").performClick()
        composeRule.onNodeWithText("Save").performClick()

        waitForTheCardFormToClose()
        waitForText("Other Store")
        composeRule.onNodeWithText("Test Store").assertDoesNotExist()
        assertThat(runBlocking { db.loyaltyCardDao().getAllWithStore().first() }.single().loyaltyCard.storeId).isEqualTo("other")
    }

    @Test
    fun deletingACard_afterConfirming_returnsToTheListWithoutIt() { // #8
        waitForText("Gold card")
        composeRule.onNodeWithText("Gold card").performClick()
        waitForText("0042")

        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete").performClick()

        waitForText("My Cards")
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText("Gold card")).fetchSemanticsNodes().isEmpty() }
        assertThat(runBlocking { db.loyaltyCardDao().getAllWithStore().first() }).isEmpty()
    }

    @Test
    fun aCardsPhoto_isShownOnTheCard() { // #10
        storedPhoto("front")
        runBlocking { db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), label = "Photo card", frontPhotoPath = "front", showPhotoOnList = true)) }
        waitForText("Photo card")

        composeRule.onNodeWithText("Photo card").performClick()

        composeRule.waitUntil(WAIT_TIMEOUT_MS) {
            composeRule.onAllNodes(hasContentDescription("Front photo")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun aCardsFrontPhoto_isLoadedOntoItsTile_byTheAppsImageLoader() { // #10
        storedPhoto("front")
        runBlocking { db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), label = "Photo card", frontPhotoPath = "front", showPhotoOnList = true)) }

        // Only the app's loader can map a card photo to its file; Coil's default one would fail it and cache nothing.
        waitForThePhotoToLoad()
        composeRule.onNodeWithTag(CARD_TILE_PHOTO_TAG, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun deletingACardFromTheList_deletesItsPhotoFiles() { // #10
        val photo = storedPhoto("front")
        runBlocking { db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), label = "Photo card", frontPhotoPath = "front", showPhotoOnList = true)) }
        waitForText("Photo card")
        // Windows can't delete a file the loader is still reading: the tile's load has to be done first.
        waitForThePhotoToLoad()

        composeRule.onNodeWithText("Photo card").performTouchInput { longClick() }
        waitForText("1 selected")
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()

        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText("Photo card")).fetchSemanticsNodes().isEmpty() }
        // The file goes once the repository resumes after the rows' delete, on the main looper.
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { ShadowLooper.idleMainLooper(); !photo.exists() }
    }

    @Test
    fun selectingCardsOnTheList_andDeletingThem_keepsTheOthers() { // #7: multi-select
        runBlocking {
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), label = "Silver card"))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(3), label = "Bronze card"))
        }
        waitForText("Bronze card")

        composeRule.onNodeWithText("Gold card").performTouchInput { longClick() }
        composeRule.onNodeWithText("Bronze card").performClick()
        waitForText("2 selected")
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()

        waitForText("My Cards")
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText("Gold card")).fetchSemanticsNodes().isEmpty() }
        assertThat(runBlocking { db.loyaltyCardDao().getAllWithStore().first() }.map { it.loyaltyCard.label }).containsExactly("Silver card")
    }

    @Test
    fun editingTheOneSelectedCard_fromTheList_savesIt_andShowsTheCard() { // #7
        waitForText("Gold card")

        composeRule.onNodeWithText("Gold card").performTouchInput { longClick() }
        composeRule.onNodeWithContentDescription("Edit").performClick()
        waitForTheCardFormToLoad()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextClearance()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Silver card")
        composeRule.onNodeWithText("Save").performClick()

        waitForTheCardFormToClose()
        waitForText("0042")
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("My Cards")
        composeRule.onNodeWithText("Silver card").assertIsDisplayed()
        composeRule.onNodeWithText("1 selected").assertDoesNotExist()
    }

    @Test
    fun editingACustomStore_fromThePicker_renamesItForItsCards() { // #53
        runBlocking {
            db.storeDao().insert(aStoreEntity(id = "custom", name = "My Shop", isCustom = true))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), storeId = "custom", number = "4242"))
        }
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("My Shop")

        composeRule.onNodeWithContentDescription("Edit My Shop").performClick()
        waitForTheStoreFormToLoad()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextClearance()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Gym")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        waitForTheStoreFormToClose()
        waitForText("Choose store")
        waitForText("My Gym") // the picker's row can recompose after its title shows (#118)
        composeRule.onNodeWithText("My Gym").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForTextToGo("Choose store")
        waitForTile("My Gym")
        waitForTileToGo("My Shop") // #62
    }

    @Test
    fun aCatalogueStoresLogoScreen_opensFromThePicker_andBackReturnsToIt() { // #151
        runBlocking { db.storeDao().insert(aStoreEntity(id = "hu-shop", name = "Shop")) }
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Shop")

        composeRule.onNodeWithContentDescription("Logo of Shop").performClick()
        waitForText("Store logo")
        waitForText("Every card of this store shows this logo.")
        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForTextToGo("Store logo")
        waitForText("Choose store")
    }

    @Test
    fun aCustomStoresLogoScreen_opensFromItsForm_andBackReturnsToTheFormAsLeft() { // #151
        runBlocking { db.storeDao().insert(aStoreEntity(id = "custom", name = "My Shop", isCustom = true)) }
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("My Shop")
        composeRule.onNodeWithContentDescription("Edit My Shop").performClick()
        waitForTheStoreFormToLoad()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("My Shop 2") // not saved

        composeRule.onNodeWithText("Change logo").performScrollTo().performClick()
        waitForText("Every card of this store shows this logo.")
        composeRule.onNodeWithText("Store logo").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForTextToGo("Store logo")
        waitForTheStoreFormToLoad()
        composeRule.onNodeWithText("Edit store").assertIsDisplayed()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).assert(hasText("My Shop 2"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the crop decodes the real picture
    fun aNewStoreWithALogo_isCreatedWithIt_andItsCardsTileShowsIt() { // #188
        openTheNewStoreFormByHand()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        chooseALogoPicture()
        composeRule.onNodeWithText("Crop").performClick()
        waitForText("Remove logo")

        composeRule.onNodeWithText("Create").performScrollTo().performClick()
        waitForText("Card number")
        val store = runBlocking { db.storeDao().getAll().first() }.single { it.name == "My Shop" }
        assertThat(photos.file(store.logo!!).exists()).isTrue()
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("4242")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        waitForTheCardFormToClose()
        waitForText("4242") // the saved card opens
        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForTile("My Shop")
        composeRule.waitUntil(WAIT_TIMEOUT_MS) {
            ShadowLooper.idleMainLooper()
            composeRule.onAllNodes(hasTestTag(CARD_TILE_LOGO_TAG), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the crop decodes the real picture
    fun backFromANewStoreWithALogo_andDiscard_deletesTheLogoFile() { // #188
        openTheNewStoreFormByHand()
        chooseALogoPicture()
        composeRule.onNodeWithText("Crop").performClick()
        waitForText("Remove logo")
        // Windows can't delete a file the loader is still reading: the slot's load has to be done first.
        waitForThePhotoToLoad()
        assertThat(photos.file("x").parentFile!!.listFiles().orEmpty()).isNotEmpty()

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNode(hasText("Discard") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()

        waitForText("Choose store")
        // A discard runs in the background, its own scope.
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { ShadowLooper.idleMainLooper(); photos.file("x").parentFile!!.listFiles().orEmpty().isEmpty() }
    }

    /** "Other card", then "Enter manually": the new-store form (#188). */
    private fun openTheNewStoreFormByHand() {
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Other card")
        composeRule.onNodeWithText("Other card").performClick()
        waitForText("Enter manually")
        composeRule.onNodeWithText("Enter manually").performClick()
        waitForText("New store")
    }

    /**
     * Taps Choose image on the new-store form and answers the system photo picker it starts with a real 1×1 PNG, as
     * Robolectric hands an activity its result; the crop opens on the copy (#188).
     */
    private fun chooseALogoPicture() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val picture = Uri.parse("content://media/picker/0/logo")
        val bytes = File(context.cacheDir, "logo.png").writeOnePixelPng().readBytes()
        shadowOf(context.contentResolver).registerInputStream(picture, ByteArrayInputStream(bytes))
        composeRule.onNodeWithText("Choose image").performScrollTo().performClick()
        composeRule.runOnIdle {
            val activity = shadowOf(composeRule.activity)
            val request = activity.nextStartedActivityForResult
            activity.receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(picture))
        }
        waitForText("Crop")
    }

    @Test
    fun aTypePickedOnTheCardForm_ofANewCustomStore_isTheTypeTheCardIsSavedIn() { // #187
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Other card")
        composeRule.onNodeWithText("Other card").performClick()
        waitForText("Enter manually")
        composeRule.onNodeWithText("Enter manually").performClick() // #188: scan first
        waitForText("New store")
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithText("Create").performScrollTo().performClick()
        waitForText("Card number")
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("4242")

        composeRule.onNodeWithText("Barcode: Code 128").performScrollTo().performClick() // a new custom store's start
        composeRule.onNodeWithText("QR code").performScrollTo().performClick()
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        waitForTheCardFormToClose()
        waitForText("4242")

        val saved = runBlocking { cardRepository.getAllWithStore().first() }.single { it.number == "4242" }
        assertThat(saved.barcodeFormat).isEqualTo(BarcodeFormat.QR_CODE)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun aCustomStoresNewColour_isShownOnItsOpenCard_onReturnFromThePicker() { // #226
        runBlocking { db.storeDao().insert(aStoreEntity(id = "custom", name = "My Shop", color = "#1E5AA8", isCustom = true)) }
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("Choose store")
        composeRule.pickStore("My Shop")
        waitForText("Enter manually")
        composeRule.onNodeWithText("Enter manually").performClick()
        waitForText("Card number")
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("777")
        composeRule.onNodeWithText("Save").performClick()
        waitForTheCardFormToClose()

        // The card's "Add another" leaves it on the back stack under the picker.
        waitForText("Add another")
        composeRule.onNodeWithText("Add another").performClick()
        waitForText("Choose store")
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { // the picker's rows load after its title (#217)
            composeRule.onAllNodes(hasContentDescription("Edit My Shop")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Edit My Shop").performClick()
        waitForTheStoreFormToLoad()
        composeRule.onNodeWithContentDescription("Orange").performScrollTo().performClick() // #EF6C00
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        waitForTheStoreFormToClose()
        waitForText("Choose store")
        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForTextToGo("Choose store")
        waitForText("777")
        composeRule.waitForIdle()
        val header = composeRule.onNodeWithTag(STORE_HEADER_TAG).captureToImage().toPixelMap()
        assertThat(header[4, 4].toArgb()).isEqualTo(0xFFEF6C00.toInt()) // the corner, clear of the store's name
    }

    @Test
    fun deletingACustomStore_fromThePicker_deletesItsCardsToo() { // #53
        runBlocking {
            db.storeDao().insert(aStoreEntity(id = "custom", name = "My Shop", isCustom = true))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), storeId = "custom", number = "4242"))
        }
        composeRule.onNodeWithContentDescription("Add card").performClick()
        waitForText("My Shop")

        composeRule.onNodeWithContentDescription("Edit My Shop").performClick()
        waitForTheStoreFormToLoad()
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Its card is deleted with it.").assertIsDisplayed()
        composeRule.onNodeWithText("Delete").performClick()

        waitForTheStoreFormToClose()
        waitForText("Choose store")
        waitForTextToGo("My Shop")
        assertThat(runBlocking { db.loyaltyCardDao().getAllWithStore().first() }.map { it.loyaltyCard.storeId })
            .containsExactly(STORE_ID)
    }

    /**
     * The card form shows "Edit card" as soon as it knows it is editing, before the card has loaded and its fields are
     * drawn, so typing right after the title can find no field (#123). Only the loaded form has the label field.
     */
    private fun waitForTheCardFormToLoad() = waitForTag(CARD_LABEL_TAG)

    /** As [waitForTheCardFormToLoad], for the custom store form: "Edit store" shows before the store has loaded. */
    private fun waitForTheStoreFormToLoad() = waitForTag(CUSTOM_STORE_NAME_TAG)

    private fun waitForTag(tag: String) =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    /**
     * The form's own fields hold the label and number the card screen then shows, so waiting for those can pass on the
     * form. Back pressed there while the save runs leaves the form, and the save then opens the card over the list.
     */
    private fun waitForTheCardFormToClose() =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText("Card number")).fetchSemanticsNodes().isEmpty() }

    /**
     * As [waitForTheCardFormToClose], for the custom store form: its field holds the store's name. Keyed on the title,
     * which stays until the form leaves; the fields go as soon as the store is deleted.
     */
    private fun waitForTheStoreFormToClose() = waitForTextToGo("Edit store")

    private fun waitForText(text: String) =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** A screen that is leaving can still show [text] for a while, so asserting it is gone at once is racy (#62). */
    private fun waitForTextToGo(text: String) =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    /** A list tile is read as its store's name, and an unlabelled card's tile draws no text (#183). */
    private fun waitForTile(store: String) =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasContentDescription(store)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForTileToGo(store: String) =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasContentDescription(store)).fetchSemanticsNodes().isEmpty() }

    /** Waits until the app's image loader has decoded a photo and closed its file. Its result comes on the main looper. */
    private fun waitForThePhotoToLoad() =
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { ShadowLooper.idleMainLooper(); (imageLoader.memoryCache?.size ?: 0) > 0 }

    /** A photo file where the app keeps card photos, named [name]: a real 1×1 PNG, so the card screen can show it. */
    private fun storedPhoto(name: String) = photos.file(name).writeOnePixelPng()

    private val requestedOrientation get() = composeRule.activity.requestedOrientation

    private val brightness get() = composeRule.activity.window.attributes.screenBrightness
}
