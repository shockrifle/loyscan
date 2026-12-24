package app.bdaniel.loyscan

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.testing.FakeStoreRepository
import app.bdaniel.loyscan.testing.ShownTexts
import app.bdaniel.loyscan.testing.WithFontScale
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.assertTextFitsAndDoesNotOverlap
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

/** A shared card's link opened in LoyScan (#25): the card form for it, or why not. */
@RunWith(AndroidJUnit4::class)
class SharedLinkScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val store = aStore(id = "hu-example", name = "Example")
    private val stores = FakeStoreRepository(listOf(store))
    private val forms = mutableListOf<CardForm>()
    private var backs = 0
    private val directions = SharedLinkDirections(toCardForm = { forms += it }, toBack = { backs++ })

    private val aCard = CardLink.of(aLoyaltyCard(store = store, label = "Mine", number = "1234", barcodeFormat = BarcodeFormat.CODE_128))!!

    @Test
    fun aCard_opensItsFormOnce() {
        setScreen(aCard)

        composeRule.runOnIdle {
            assertThat(forms).containsExactly(
                CardForm("hu-example", sharedNumber = "1234", sharedFormat = BarcodeFormat.CODE_128, passLabel = "Mine"),
            )
        }
    }

    @Test
    fun whileItsStoreIsMade_saysSo_andOpensNothing() {
        stores.stores.value = emptyList()
        stores.addGate = CompletableDeferred()

        setScreen(aCard)

        composeRule.onNodeWithText("Opening the shared card…").assertIsDisplayed()
        composeRule.runOnIdle { assertThat(forms).isEmpty() }
    }

    @Test
    fun aLinkThatIsNotACard_saysSo_andOpensNothing() {
        setScreen(NOT_A_CARD)

        composeRule.onNodeWithText("This link isn't a LoyScan card, or part of it is missing.").assertIsDisplayed()
        composeRule.runOnIdle { assertThat(forms).isEmpty() }
    }

    @Test
    fun aLinkFromANewerLoyScan_saysSo() {
        setScreen(NEWER)

        composeRule.onNodeWithText("This card was shared from a newer LoyScan. Update LoyScan to add it.").assertIsDisplayed()
    }

    @Test
    fun aStoreThatCantBeSaved_saysSo() {
        stores.stores.value = emptyList()
        stores.addFailure = IOException("disk full")

        setScreen(aCard)

        composeRule.onNodeWithText("Couldn't save this card's store. Open the link again to try again.").assertIsDisplayed()
        composeRule.runOnIdle { assertThat(forms).isEmpty() }
    }

    @Test
    fun back_goesBack() {
        setScreen(NOT_A_CARD)

        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.runOnIdle { assertThat(backs).isEqualTo(1) }
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_everyTextIsTranslated() {
        stores.stores.value = emptyList()
        stores.addGate = CompletableDeferred()
        setScreen(aCard)
        val shown = ShownTexts(composeRule)

        shown.collect()

        shown.assertEveryTextIsTranslated()
        shown.assertSeen("Kártya hozzáadása", "Vissza", "A megosztott kártya megnyitása…")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aLinkThatIsNotACard_saysSo() {
        setScreen(NOT_A_CARD)

        composeRule.onNodeWithText("Ez a link nem LoyScan-kártya, vagy hiányzik belőle egy rész.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aLinkFromANewerLoyScan_saysSo() {
        setScreen(NEWER)

        composeRule.onNodeWithText("Ezt a kártyát egy újabb LoyScanből osztották meg. A hozzáadásához frissítsd a LoyScant.")
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aStoreThatCantBeSaved_saysSo() {
        stores.stores.value = emptyList()
        stores.addFailure = IOException("disk full")

        setScreen(aCard)

        composeRule.onNodeWithText("Nem sikerült menteni a kártya áruházát. Az újrapróbáláshoz nyisd meg újra a linket.")
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun atFontScale2_onANarrowScreen_theLongestProblemFits() {
        stores.stores.value = emptyList()
        stores.addFailure = IOException("disk full")
        val viewModel = viewModel(aCard)
        composeRule.setContent { WithFontScale(2f) { SharedLinkScreen(directions = directions, viewModel = viewModel) } }

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    private fun setScreen(link: String) {
        val viewModel = viewModel(link)
        composeRule.setContent { SharedLinkScreen(directions = directions, viewModel = viewModel) }
    }

    private fun viewModel(link: String) =
        SharedLinkViewModel(SavedStateHandle(route = SharedLink(link.substringAfter('#'))), stores, Clock.fixed(NOW, ZoneOffset.UTC))

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-24T10:00:00Z")
        const val NOT_A_CARD = "https://bdaniel.app/loyscan/add#bm90IGpzb24" // "not json"
        const val NEWER = "https://bdaniel.app/loyscan/add#eyJ2IjoyLCJhbnl0aGluZyI6Im5ldyJ9" // {"v":2,"anything":"new"}
    }
}
