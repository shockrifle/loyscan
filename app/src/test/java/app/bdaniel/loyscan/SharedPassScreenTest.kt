package app.bdaniel.loyscan

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.pass.BundledPass
import app.bdaniel.loyscan.data.pass.PassDetails
import app.bdaniel.loyscan.data.pass.PassScan
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import app.bdaniel.loyscan.testing.FakePassReader
import app.bdaniel.loyscan.testing.ShownTexts
import app.bdaniel.loyscan.testing.WithFontScale
import app.bdaniel.loyscan.testing.assertTextFitsAndDoesNotOverlap
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A Wallet pass opened with or shared to LoyScan, while it is read and when it gives no barcode (#22). */
@RunWith(AndroidJUnit4::class)
class SharedPassScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val reader = FakePassReader()
    private val scanned = mutableListOf<ScannedBarcode>()
    private val scannedDetails = mutableListOf<PassDetails>()
    private val manualEntryDetails = mutableListOf<PassDetails>()
    private val manualEntries get() = manualEntryDetails.size
    private val bundledPicked = mutableListOf<BundledPass>()
    private var backs = 0
    private val directions = SharedPassDirections(
        onScanned = { barcode, details -> scanned += barcode; scannedDetails += details },
        toManualEntry = { manualEntryDetails += it },
        toBundledPass = { bundledPicked += it },
        toBack = { backs++ },
    )

    @Test
    fun whileThePassIsRead_saysSo_andHandsOnNothing() {
        reader.gate = CompletableDeferred()

        setScreen()

        composeRule.onNodeWithText("Reading the pass…").assertIsDisplayed()
        composeRule.onNodeWithText("Enter the number by hand").assertDoesNotExist()
        composeRule.runOnIdle { assertThat(scanned).isEmpty() }
    }

    @Test
    fun aPassWithABarcode_handsItOnOnce() {
        val barcode = ScannedBarcode("123", BarcodeFormat.CODE_128)
        reader.result = PassScan.Found(barcode)

        setScreen()

        composeRule.runOnIdle { assertThat(scanned).containsExactly(barcode) }
    }

    @Test
    fun aPassWithABarcode_handsOnItsDetailsWithIt() { // #22 slice 2
        reader.result = PassScan.Found(ScannedBarcode("123", BarcodeFormat.CODE_128), EXAMPLE_DETAILS)

        setScreen()

        composeRule.runOnIdle { assertThat(scannedDetails).containsExactly(EXAMPLE_DETAILS) }
    }

    @Test
    fun enterByHand_afterAPassWithoutABarcode_handsOnItsDetails() { // #22 slice 2: the owner's choice
        reader.result = PassScan.NoBarcode(EXAMPLE_DETAILS)
        setScreen()

        composeRule.onNodeWithText("Enter the number by hand").performClick()

        composeRule.runOnIdle { assertThat(manualEntryDetails).containsExactly(EXAMPLE_DETAILS) }
    }

    @Test
    fun enterByHand_afterAFileThatIsNotAPass_handsOnNoDetails() { // #22 slice 2: nothing was read from it
        reader.result = PassScan.NotAPass
        setScreen()

        composeRule.onNodeWithText("Enter the number by hand").performClick()

        composeRule.runOnIdle { assertThat(manualEntryDetails).containsExactly(PassDetails()) }
    }

    @Test
    fun aPassWithoutAUsableBarcode_saysSo_andOffersToEnterTheNumberByHand() {
        assertProblemSaid(PassScan.NoBarcode(), "This pass has no barcode LoyScan can show. You can enter the number from the card by hand.")
    }

    @Test
    fun aFileThatIsNotAPass_saysSo_andOffersToEnterTheNumberByHand() {
        assertProblemSaid(PassScan.NotAPass, "That file isn't a Wallet pass, or it is damaged. You can enter the number from the card by hand.")
    }

    @Test
    fun aPassThatCannotBeOpened_saysSo_andOffersToEnterTheNumberByHand() {
        assertProblemSaid(PassScan.Unreadable, "That pass couldn't be opened. You can enter the number from the card by hand.")
    }

    @Test
    fun aPassThatTakesTooLong_saysSo_andOffersToEnterTheNumberByHand() {
        assertProblemSaid(
            PassScan.TimedOut,
            "That pass took too long to open. Open it again with a better connection, or enter the number from the card by hand.",
        )
    }

    @Test
    fun back_goesBack() {
        reader.gate = CompletableDeferred()
        setScreen()

        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.runOnIdle { assertThat(backs).isEqualTo(1) }
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_whileThePassIsRead_saysSo() {
        reader.gate = CompletableDeferred()
        setScreen()
        val shown = ShownTexts(composeRule)

        shown.collect()

        shown.assertEveryTextIsTranslated()
        shown.assertSeen("Kártya hozzáadása", "Vissza", "A Wallet-kártya beolvasása…")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aPassWithoutAUsableBarcode_saysSo() {
        assertSaidInHungarian(
            PassScan.NoBarcode(),
            "Ebben a Wallet-kártyában nincs olyan vonalkód, amit a LoyScan meg tud jeleníteni. A kártyán lévő számot kézzel is beírhatod.",
        )
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aFileThatIsNotAPass_saysSo() {
        assertSaidInHungarian(
            PassScan.NotAPass,
            "Ez a fájl nem Wallet-kártya, vagy sérült. A kártyán lévő számot kézzel is beírhatod.",
        )
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aPassThatCannotBeOpened_saysSo() {
        assertSaidInHungarian(
            PassScan.Unreadable,
            "Nem sikerült megnyitni a Wallet-kártyát. A kártyán lévő számot kézzel is beírhatod.",
        )
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aPassThatTakesTooLong_saysSo() {
        assertSaidInHungarian(
            PassScan.TimedOut,
            "Túl sokáig tartott megnyitni a Wallet-kártyát. Nyisd meg újra jobb internetkapcsolattal, vagy írd be kézzel a kártyán lévő számot.",
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun atFontScale2_onANarrowScreen_theLongestProblemFits() {
        reader.result = PassScan.TimedOut
        val viewModel = SharedPassViewModel(SavedStateHandle(route = SharedPass(PASS_URI)), reader)
        composeRule.setContent { WithFontScale(2f) { SharedPassScreen(directions = directions, viewModel = viewModel) } }

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    // A bundle of passes (#22 slice 4).

    @Test
    fun aBundle_listsItsPasses_nameOverDescription_oneAlone_orPassN() {
        reader.result = BUNDLE
        setScreen()

        composeRule.onNodeWithText("Example Market").assertIsDisplayed()
        composeRule.onNodeWithText("Rewards").assertIsDisplayed()
        composeRule.onNodeWithText("Only a name").assertIsDisplayed()
        composeRule.onNodeWithText("Only a description").assertIsDisplayed()
        composeRule.onNodeWithText("Pass 4").assertIsDisplayed()
        composeRule.onNodeWithText("Reading the pass…").assertDoesNotExist()
        composeRule.runOnIdle {
            assertThat(scanned).isEmpty()
            assertThat(manualEntries).isEqualTo(0)
        }
    }

    @Test
    fun tappingABundledPass_handsItOn_withABarcodeOrWithout() {
        reader.result = BUNDLE
        setScreen()

        composeRule.onNodeWithText("Only a description").performClick()
        composeRule.onNodeWithText("Example Market").performClick()

        composeRule.runOnIdle { assertThat(bundledPicked).containsExactly(BUNDLE.passes[2], BUNDLE.passes[0]).inOrder() }
    }

    @Test
    fun back_fromABundlesList_goesBack() {
        reader.result = BUNDLE
        setScreen()

        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.runOnIdle { assertThat(backs).isEqualTo(1) }
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aBundlesList_isTranslated() {
        reader.result = BUNDLE
        setScreen()
        val shown = ShownTexts(composeRule)

        shown.collect()

        shown.assertEveryTextIsTranslated("Example Market", "Rewards", "Only a name", "Only a description")
        shown.assertSeen("Kártya hozzáadása", "Wallet-kártya 4")
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun atFontScale2_onANarrowScreen_theLongestBundledPassesFit() {
        val name = "Example Market With A Very Long Name ".repeat(3).trim()
        val label = "A description long enough to need more lines than a row gives it ".repeat(4).trim()
        reader.result = PassScan.Bundle(List(2) { BundledPass(null, PassDetails(name = name, label = label)) })
        val viewModel = SharedPassViewModel(SavedStateHandle(route = SharedPass(PASS_URI)), reader)
        composeRule.setContent { WithFontScale(2f) { SharedPassScreen(directions = directions, viewModel = viewModel) } }

        composeRule.assertTextFitsAndDoesNotOverlap(fitsByDesign = setOf(name, label))
    }

    private fun assertProblemSaid(problem: PassScan, text: String) {
        reader.result = problem
        setScreen()

        composeRule.onNodeWithText(text).assertIsDisplayed()
        composeRule.onNodeWithText("Enter the number by hand").performClick()

        composeRule.runOnIdle {
            assertThat(manualEntries).isEqualTo(1)
            assertThat(scanned).isEmpty()
        }
    }

    private fun assertSaidInHungarian(problem: PassScan, text: String) {
        reader.result = problem
        setScreen()
        val shown = ShownTexts(composeRule)

        shown.collect()

        shown.assertEveryTextIsTranslated()
        shown.assertSeen(text, "A szám beírása kézzel")
    }

    private fun setScreen() {
        val viewModel = SharedPassViewModel(SavedStateHandle(route = SharedPass(PASS_URI)), reader)
        composeRule.setContent { SharedPassScreen(directions = directions, viewModel = viewModel) }
    }
}

private const val PASS_URI = "content://downloads/my_downloads/7"
private val EXAMPLE_DETAILS = PassDetails(name = "Example Market", color = "#142864", label = "Rewards")
private val BUNDLE = PassScan.Bundle(
    listOf(
        BundledPass(ScannedBarcode("1", BarcodeFormat.QR_CODE), EXAMPLE_DETAILS),
        BundledPass(ScannedBarcode("2", BarcodeFormat.QR_CODE), PassDetails(name = "Only a name")),
        BundledPass(null, PassDetails(label = "Only a description")),
        BundledPass(ScannedBarcode("4", BarcodeFormat.CODE_128), PassDetails()),
    ),
)
