package com.bdaniel.loyscan

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bdaniel.loyscan.data.backup.ImportResult
import com.bdaniel.loyscan.testing.FakeBackup
import com.bdaniel.loyscan.testing.FakeDocuments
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

/** The Settings screen (#19): backup and restore of the cards, and the About entry moved there from My cards. */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var backs = 0
    private var abouts = 0
    private val backup = FakeBackup()
    private val documents = FakeDocuments().apply { contents[DOCUMENT] = "AN ARCHIVE".toByteArray() }
    private val viewModel by lazy {
        SettingsViewModel(backup, documents, Clock.fixed(Instant.parse("2026-12-03T10:00:00Z"), ZoneOffset.UTC))
    }

    /** The names the export picker was opened with; the user picks [DOCUMENT] unless [pickNothing]. */
    private val exportNames = mutableListOf<String>()
    private var importPicks = 0
    private var pickNothing = false

    @Test
    fun about_opensAbout() {
        setScreen()

        composeRule.onNodeWithText("About").performClick()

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
        composeRule.onNodeWithText("Import cards").performClick()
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
    }
}
