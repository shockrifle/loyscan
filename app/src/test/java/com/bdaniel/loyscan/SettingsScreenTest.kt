package com.bdaniel.loyscan

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bdaniel.loyscan.data.backup.ImportResult
import com.bdaniel.loyscan.domain.CloudBackup
import com.bdaniel.loyscan.domain.RelockDelay
import com.bdaniel.loyscan.testing.FakeAuthenticator
import com.bdaniel.loyscan.testing.FakeBackup
import com.bdaniel.loyscan.testing.FakeCloudBackupSpace
import com.bdaniel.loyscan.testing.FakeDocuments
import com.bdaniel.loyscan.testing.FakeUserPreferencesRepository
import com.bdaniel.loyscan.testing.ShownTexts
import com.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import com.bdaniel.loyscan.testing.WithFontScale
import com.bdaniel.loyscan.testing.assertTextFitsAndDoesNotOverlap
import com.bdaniel.loyscan.ui.ExportPicker
import com.bdaniel.loyscan.ui.ImportPicker
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * The Settings screen (#19): backup and restore of the cards, the About entry moved there from My cards, and the app
 * lock (#20).
 */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var backs = 0
    private var abouts = 0
    private val backup = FakeBackup()
    private val documents = FakeDocuments().apply { contents[DOCUMENT] = "AN ARCHIVE".toByteArray() }
    private val viewModel by lazy {
        SettingsViewModel(
            backup, documents, Clock.fixed(Instant.parse("2026-12-03T10:00:00Z"), ZoneOffset.UTC), preferences, space,
        )
    }
    private val space = FakeCloudBackupSpace()
    private val preferences = FakeUserPreferencesRepository()
    private val authenticator = FakeAuthenticator()

    /** The names the export picker was opened with; the user picks [DOCUMENT] unless [pickNothing]. */
    private val exportNames = mutableListOf<String>()
    private var importPicks = 0
    private var pickNothing = false

    @Test
    fun about_opensAbout() {
        setScreen()

        composeRule.onNodeWithText("About").performScrollTo().performClick()

        assertThat(abouts).isEqualTo(1)
    }

    @Test
    fun back_goesBack() {
        setScreen()

        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        assertThat(backs).isEqualTo(1)
    }

    @Test
    fun export_saysTheFileIsUnencrypted() {
        setScreen()

        composeRule.onNodeWithText("The file isn't encrypted", substring = true).assertIsDisplayed()
    }

    @Test
    fun export_opensThePicker_onAFileNamedForToday_andSaysWhenItIsSaved() {
        setScreen()

        composeRule.onNodeWithText("Export cards").performClick()

        assertThat(exportNames).containsExactly("loyscan-backup-2026-12-03.zip")
        waitForText("Your cards were exported.")
        assertThat(documents.contents[DOCUMENT]).isEqualTo("ARCHIVE".toByteArray())
    }

    @Test
    fun aCancelledPicker_saysNothing() {
        pickNothing = true
        setScreen()

        composeRule.onNodeWithText("Export cards").performClick()
        composeRule.onNodeWithText("Import cards").performClick()

        composeRule.onNodeWithText("Your cards were exported.").assertDoesNotExist()
        assertThat(backup.exports).isEqualTo(0)
    }

    @Test
    fun anImport_showsHowManyWereAdded_andHowManyWereHereAlready() {
        backup.importResult = ImportResult.Imported(added = 2, alreadyHere = 1)
        setScreen()

        composeRule.onNodeWithText("Import cards").performClick()

        assertThat(importPicks).isEqualTo(1)
        waitForText("2 cards added, 1 already on this phone")
    }

    @Test
    fun anImportOfOneNewCard_saysOneCard() {
        backup.importResult = ImportResult.Imported(added = 1, alreadyHere = 0)
        setScreen()

        composeRule.onNodeWithText("Import cards").performClick()

        waitForText("1 card added, 0 already on this phone")
    }

    @Test
    fun aNewerBackup_saysToUpdateLoyScan() {
        backup.importResult = ImportResult.NewerVersion
        setScreen()

        composeRule.onNodeWithText("Import cards").performClick()

        waitForText("This backup was made by a newer LoyScan. Update the app to import it.")
    }

    @Test
    fun aFileThatIsntABackup_saysSo() {
        backup.importResult = ImportResult.NotAnArchive
        setScreen()

        composeRule.onNodeWithText("Import cards").performClick()

        waitForText("This file isn't a LoyScan backup, or it's damaged. Nothing was imported.")
    }

    @Test
    fun failures_saySo() {
        documents.failure = IOException("provider refused")
        setScreen()

        composeRule.onNodeWithText("Export cards").performClick()
        waitForText("The backup couldn't be saved. Try again, or pick another place.")
        composeRule.onNodeWithText("Import cards").performClick()
        waitForText("The file couldn't be read. Nothing was imported.")
    }

    @Test
    fun whileABackupRuns_bothActionsWait_andItSaysWhatItDoes() {
        val gate = CompletableDeferred<Unit>()
        backup.gate = gate
        setScreen()

        composeRule.onNodeWithText("Export cards").performClick()

        waitForText("Exporting…")
        composeRule.onNode(hasText("Export cards") and hasClickAction()).assertIsNotEnabled()
        composeRule.onNode(hasText("Import cards") and hasClickAction()).assertIsNotEnabled()
        gate.complete(Unit)
        waitForText("Your cards were exported.")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_noTextIsClippedOrOverlaps() { // Robolectric's default screen is 320dp wide
        backup.importResult = ImportResult.Imported(added = 12, alreadyHere = 3)
        setScreen(fontScale = 2f)
        composeRule.onNodeWithText("Import cards").performScrollTo().performClick() // below the app lock's rows
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText("12 cards added", substring = true)).fetchSemanticsNodes().isNotEmpty() }

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_everyTextIsTranslated() {
        val gate = CompletableDeferred<Unit>()
        setScreen()
        val shown = ShownTexts(composeRule)
        shown.collect()
        backup.gate = gate
        composeRule.onNodeWithText("Kártyák exportálása").performClick()
        shown.collect()
        gate.complete(Unit)
        waitForText("A kártyáid exportálva.")
        shown.collect()
        val imports = listOf(
            ImportResult.Imported(added = 2, alreadyHere = 1) to "2 kártya hozzáadva, 1 már a telefonon volt",
            ImportResult.NewerVersion to "Ezt a mentést a LoyScan egy újabb verziója készítette. Frissítsd az alkalmazást az importáláshoz.",
            ImportResult.NotAnArchive to "Ez a fájl nem LoyScan-mentés, vagy sérült. Semmi sem lett importálva.",
        )
        for ((result, message) in imports) {
            backup.importResult = result
            composeRule.onNodeWithText("Kártyák importálása").performClick()
            waitForText(message)
            shown.collect()
        }
        documents.failure = IOException("provider refused")
        composeRule.onNodeWithText("Kártyák exportálása").performClick()
        waitForText("Nem sikerült menteni a fájlt. Próbáld újra, vagy válassz másik helyet.")
        shown.collect()
        composeRule.onNodeWithText("Kártyák importálása").performClick()
        waitForText("Nem sikerült beolvasni a fájlt. Semmi sem lett importálva.")
        shown.collect()

        shown.assertSeen(
            "Beállítások", "Vissza", "Névjegy", "Biztonsági mentés és visszaállítás", "Kártyák exportálása",
            "Kártyák importálása", "Exportálás…", "A kártyáid exportálva.", "2 kártya hozzáadva, 1 már a telefonon volt",
            "Ezt a mentést a LoyScan egy újabb verziója készítette. Frissítsd az alkalmazást az importáláshoz.",
            "Ez a fájl nem LoyScan-mentés, vagy sérült. Semmi sem lett importálva.",
            "Nem sikerült menteni a fájlt. Próbáld újra, vagy válassz másik helyet.",
            "Nem sikerült beolvasni a fájlt. Semmi sem lett importálva.",
        )
        shown.assertEveryTextIsTranslated()
    }

    // ---- The Google backup (#24) ----

    @Test
    fun googleBackup_isOffUntilTurnedOn_andSaysWhatIsKeptWhere() {
        setScreen()

        googleBackupSwitch().performScrollTo().assertIsOff()
        composeRule.onNodeWithText(GOOGLE_BACKUP_NOTE).assertIsDisplayed()
        composeRule.onNodeWithText(PHONE_BACKUP_NOTE).assertDoesNotExist()
    }

    @Test
    fun turningGoogleBackupOn_storesIt_andSaysThePhonesBackupMustBeOnToo() {
        setScreen()

        googleBackupSwitch().performScrollTo().performClick()

        googleBackupSwitch().assertIsOn()
        assertThat(preferences.cloudBackup.value).isEqualTo(CloudBackup.ON)
        composeRule.onNodeWithText(PHONE_BACKUP_NOTE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(PHOTOS_LEFT_OUT_NOTE).assertDoesNotExist()

        googleBackupSwitch().performScrollTo().performClick()

        googleBackupSwitch().assertIsOff()
        assertThat(preferences.cloudBackup.value).isEqualTo(CloudBackup.TURNED_OFF)
        composeRule.onNodeWithText(PHONE_BACKUP_NOTE).assertDoesNotExist()
    }

    @Test
    fun photosThatDontFitInTheGoogleBackup_areSaid() {
        preferences.cloudBackup.value = CloudBackup.ON
        space.leftOut = 1
        setScreen()

        composeRule.onNodeWithText(PHOTOS_LEFT_OUT_NOTE).performScrollTo().assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_theGoogleBackupNotesFit() {
        preferences.cloudBackup.value = CloudBackup.ON
        space.leftOut = 1
        setScreen(fontScale = 2f)
        composeRule.onNodeWithText(PHOTOS_LEFT_OUT_NOTE).performScrollTo().assertExists()

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theGoogleBackupTextsAreTranslated() {
        preferences.cloudBackup.value = CloudBackup.ON
        space.leftOut = 1
        setScreen()
        val shown = ShownTexts(composeRule)
        shown.collect()

        shown.assertSeen(
            "Mentés a Google-fiókba",
            "A biztonsági mentésnek a telefon beállításaiban is bekapcsolva kell lennie. Az Android nagyjából naponta egyszer ment.",
            "Néhány fotó nem fér bele a Google biztonsági mentésébe. A kártyáid ezek nélkül kerülnek mentésre.",
        )
        shown.assertEveryTextIsTranslated()
    }

    private fun googleBackupSwitch() = composeRule.onNode(hasText("Back up to Google") and isToggleable())

    // ---- The app lock (#20) ----

    @Test
    fun theAppLock_isOffUntilTurnedOn_andOffersNoRelockTime() {
        setScreen()

        appLockSwitch().assertIsOff()
        composeRule.onNodeWithText("Ask for your fingerprint, face or screen lock to open LoyScan").assertIsDisplayed()
        composeRule.onNodeWithText("Lock after").assertDoesNotExist()
    }

    @Test
    fun turningTheAppLockOn_asksFirst_andOnlyARecognisedUserTurnsItOn() {
        setScreen()

        appLockSwitch().performClick()

        assertThat(authenticator.requests.map { it.title }).containsExactly("Confirm it's you")
        appLockSwitch().assertIsOff()

        composeRule.runOnIdle { authenticator.answer(recognised = true) }

        appLockSwitch().assertIsOn()
        assertThat(preferences.appLock.value).isTrue()
    }

    @Test
    fun aCancelledPrompt_leavesTheAppLockAsItWas() {
        setScreen()

        appLockSwitch().performClick()
        composeRule.runOnIdle { authenticator.answer(recognised = false) }

        appLockSwitch().assertIsOff()
        assertThat(preferences.appLock.value).isFalse()
    }

    @Test
    fun turningTheAppLockOff_asksFirstToo() {
        preferences.appLock.value = true
        setScreen()

        appLockSwitch().performClick()
        assertThat(authenticator.requests).hasSize(1)
        appLockSwitch().assertIsOn()

        composeRule.runOnIdle { authenticator.answer(recognised = true) }

        appLockSwitch().assertIsOff()
        assertThat(preferences.appLock.value).isFalse()
    }

    @Test
    fun withTheLockOn_lockAfterShowsTheTime_andItsDialogStoresThePick() {
        preferences.appLock.value = true
        setScreen()
        composeRule.onNodeWithText("30 seconds").assertIsDisplayed()

        composeRule.onNodeWithText("Lock after").performClick()
        listOf("Immediately", "1 minute", "5 minutes").forEach { composeRule.onNodeWithText(it).assertIsDisplayed() }
        composeRule.onNodeWithText("5 minutes").performClick()

        assertThat(preferences.relockAfter.value).isEqualTo(RelockDelay.MINUTES_5)
        composeRule.onNodeWithText("Immediately").assertDoesNotExist() // the dialog closed
        composeRule.onNodeWithText("5 minutes").assertIsDisplayed()
    }

    @Test
    fun withTheLockOn_theNoteAlsoSaysLoyScanIsHiddenInRecents_andScreenshotsAreBlocked() {
        preferences.appLock.value = true
        setScreen()

        composeRule.onNodeWithText("Ask for your fingerprint, face or screen lock to open LoyScan").assertIsDisplayed()
        composeRule.onNodeWithText("LoyScan is hidden in recent apps and screenshots are blocked").assertIsDisplayed()

        appLockSwitch().performClick()
        composeRule.runOnIdle { authenticator.answer(recognised = true) }

        composeRule.onNodeWithText("LoyScan is hidden in recent apps and screenshots are blocked").assertDoesNotExist()
    }

    @Test
    fun withTheLockOn_onAPhoneThatCantAuthenticate_itDoesntSayLoyScanIsHidden() {
        preferences.appLock.value = true
        authenticator.able = false
        setScreen()

        composeRule.onNodeWithText("LoyScan is hidden in recent apps and screenshots are blocked").assertDoesNotExist()
    }

    @Test
    fun onAPhoneThatCantAuthenticate_theSwitchIsOff_andSaysAScreenLockIsNeeded() {
        authenticator.able = false
        setScreen()

        appLockSwitch().assertIsOff().assertIsNotEnabled()
        composeRule.onNodeWithText("Set a screen lock on your phone to use this").assertIsDisplayed()
    }

    @Test
    fun withTheLockOn_onAPhoneThatCantAuthenticate_itSaysLoyScanOpensUnlocked_andTurnsOffWithoutAsking() {
        preferences.appLock.value = true
        authenticator.able = false
        setScreen()
        composeRule.onNodeWithText("Your phone has no screen lock, so LoyScan opens unlocked").assertIsDisplayed()

        appLockSwitch().performClick()

        assertThat(authenticator.requests).isEmpty()
        assertThat(preferences.appLock.value).isFalse()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_theAppLockRowsAndDialogFit() {
        preferences.appLock.value = true
        authenticator.able = false
        setScreen(fontScale = 2f)
        composeRule.assertTextFitsAndDoesNotOverlap()

        composeRule.onNodeWithText("Lock after").performClick()

        composeRule.assertTextFitsAndDoesNotOverlap(under = isDialog())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_theNotesOfTheLockOnFit() {
        preferences.appLock.value = true
        setScreen(fontScale = 2f)
        composeRule.onNodeWithText("LoyScan is hidden in recent apps and screenshots are blocked").assertExists()

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theAppLockTextsAreTranslated() {
        setScreen()
        val shown = ShownTexts(composeRule)
        shown.collect()
        appLockSwitch().performClick()
        composeRule.runOnIdle { authenticator.answer(recognised = true) }
        shown.collect()
        composeRule.onNodeWithText("Zárolás ennyi idő után").performClick()
        shown.collect()
        composeRule.onNodeWithText("Mégse").performClick()

        shown.assertSeen(
            "Alkalmazászár", "Ujjlenyomat, arc vagy képernyőzár kérése a LoyScan megnyitásához",
            "Zárolás ennyi idő után", "30 másodperc", "Azonnal", "1 perc", "5 perc", "Mégse",
            "A LoyScan rejtve van a legutóbbi alkalmazások között, és a képernyőképek le vannak tiltva",
        )
        shown.assertEveryTextIsTranslated()
        assertThat(authenticator.requests.map { it.title }).containsExactly("Erősítsd meg, hogy te vagy az")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theNotesOfAPhoneThatCantAuthenticateAreTranslated() {
        preferences.appLock.value = true
        authenticator.able = false
        setScreen()
        val shown = ShownTexts(composeRule)
        shown.collect()
        appLockSwitch().performClick() // off, without asking
        shown.collect()

        shown.assertSeen(
            "A telefonodon nincs képernyőzár, ezért a LoyScan zár nélkül nyílik meg",
            "Ehhez állíts be képernyőzárat a telefonodon",
        )
        shown.assertEveryTextIsTranslated()
    }

    private fun appLockSwitch() = composeRule.onNode(hasText("App lock").or(hasText("Alkalmazászár")) and isToggleable())

    private fun waitForText(text: String) {
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText(text).assertIsDisplayed()
    }

    private fun setScreen(fontScale: Float = 1f) {
        composeRule.setContent {
            WithFontScale(fontScale) {
                SettingsScreen(
                    directions = SettingsDirections(toBack = { backs++ }, toAbout = { abouts++ }),
                    viewModel = viewModel,
                    authenticator = authenticator,
                    exportPicker = ExportPicker { name ->
                        exportNames += name
                        viewModel.export(DOCUMENT.takeUnless { pickNothing })
                    },
                    importPicker = ImportPicker {
                        importPicks++
                        viewModel.import(DOCUMENT.takeUnless { pickNothing })
                    },
                )
            }
        }
    }

    private companion object {
        val DOCUMENT: Uri = Uri.parse("content://documents.test/document/1")
        const val GOOGLE_BACKUP_NOTE =
            "Keeps a copy of your cards, photos, logos and settings in your Google account, and brings them back when you install LoyScan again or on a new phone."
        const val PHONE_BACKUP_NOTE = "Backup must also be on in your phone's settings. Android backs up about once a day."
        const val PHOTOS_LEFT_OUT_NOTE = "Some photos don't fit in Google's backup. Your cards are backed up without them."
    }
}
