package app.bdaniel.loyscan

import androidx.lifecycle.SavedStateHandle
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.testing.FakeStoreRepository
import app.bdaniel.loyscan.testing.MainDispatcherRule
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A shared card's link opened in LoyScan (#25): its store found or made, then the card form for it. */
@RunWith(AndroidJUnit4::class)
class SharedLinkViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val rule = CardNumberRule(id = "example", format = BarcodeFormat.CODE_128, minLength = 4, maxLength = 4, prefix = "99")
    private val sendersCatalogueStore = aStore(id = "hu-example", name = "Example", color = "#112233", cardNumberRule = rule)
    private val sendersCustomStore = aStore(
        id = "0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01", name = "My Gym", color = "#AA0011", isCustom = true,
        defaultBarcodeFormat = BarcodeFormat.QR_CODE, cardNumberRule = rule,
    )

    @Test
    fun aCardOfAStoreThisPhoneHas_opensTheFormForThatStore_withItsTypedNumberTypeAndLabel() = runTest {
        // This phone's own copy of the store, under another name: it is used as it is.
        val stores = FakeStoreRepository(listOf(sendersCatalogueStore.copy(name = "Example (this phone)")))
        val card = aLoyaltyCard(store = sendersCatalogueStore, label = "Mine", number = "1234", barcodeFormat = BarcodeFormat.CODE_128)

        val state = opened(card, stores)

        assertThat(state).isEqualTo(
            SharedLinkState.Open(CardForm("hu-example", sharedNumber = "1234", sharedFormat = BarcodeFormat.CODE_128, passLabel = "Mine")),
        )
        assertThat(stores.stores.value.map { it.name }).containsExactly("Example (this phone)")
    }

    @Test
    fun aScannedCard_opensTheFormWithItsScan() = runTest {
        val stores = FakeStoreRepository(listOf(sendersCatalogueStore))
        val card = aLoyaltyCard(store = sendersCatalogueStore, number = "https://example.com/m/42", scannedFormat = BarcodeFormat.QR_CODE)

        val state = opened(card, stores)

        assertThat(state).isEqualTo(
            SharedLinkState.Open(CardForm("hu-example", scannedContent = "https://example.com/m/42", scannedFormat = BarcodeFormat.QR_CODE)),
        )
    }

    @Test
    fun aCustomStoreThisPhoneLacks_isMadeUnderTheSendersId_withItsNameColourTypeAndRule() = runTest {
        val stores = FakeStoreRepository()
        val card = aLoyaltyCard(store = sendersCustomStore.copy(logo = "logo-1"), number = "1234", barcodeFormat = BarcodeFormat.CODE_128)

        val state = opened(card, stores)

        assertThat(state).isEqualTo(
            SharedLinkState.Open(CardForm("0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01", sharedNumber = "1234", sharedFormat = BarcodeFormat.CODE_128)),
        )
        assertThat(stores.stores.value).containsExactly(
            aStore(
                id = "0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01", name = "My Gym", color = "#AA0011", logo = null,
                countryCodes = emptyList(), defaultBarcodeFormat = BarcodeFormat.QR_CODE, cardNumberRule = rule,
                isCustom = true, updatedAt = NOW,
            ),
        )
    }

    @Test
    fun aCatalogueStoreThisPhoneLacks_becomesACustomStore_underAnIdFromItsSlug_andASecondLinkReusesIt() = runTest {
        val stores = FakeStoreRepository()

        val first = opened(aLoyaltyCard(store = sendersCatalogueStore, number = "1234"), stores)
        val second = opened(aLoyaltyCard(store = sendersCatalogueStore, number = "5678"), stores)

        // The name-based UUID (version 3) of "loyscan-shared-store:hu-example", worked out outside the app.
        val id = "fea4fd44-bd36-3db7-bf30-4b555da30ea3"
        assertThat((first as SharedLinkState.Open).form.storeId).isEqualTo(id)
        assertThat((second as SharedLinkState.Open).form.storeId).isEqualTo(id)
        assertThat(stores.stores.value).containsExactly(
            aStore(
                id = id, name = "Example", color = "#112233", countryCodes = emptyList(), cardNumberRule = rule,
                isCustom = true, updatedAt = NOW,
            ),
        )
    }

    @Test
    fun twoLinksToTheSameMissingStore_openedTogether_makeItOnce_andBothOpenTheForm() = runTest {
        val gate = CompletableDeferred<Unit>()
        val stores = FakeStoreRepository().apply { addGate = gate }
        val card = aLoyaltyCard(store = sendersCustomStore, number = "1234")
        val first = viewModel(CardLink.of(card)!!, stores)
        val second = viewModel(CardLink.of(card)!!, stores)

        gate.complete(Unit)

        assertThat(first.state.first { it !is SharedLinkState.Reading }).isInstanceOf(SharedLinkState.Open::class.java)
        assertThat(second.state.first { it !is SharedLinkState.Reading }).isInstanceOf(SharedLinkState.Open::class.java)
        assertThat(stores.stores.value).hasSize(1)
    }

    @Test
    fun whileTheStoreIsBeingMade_theLinkIsReading() = runTest {
        val stores = FakeStoreRepository().apply { addGate = CompletableDeferred() }

        val viewModel = viewModel(CardLink.of(aLoyaltyCard(store = sendersCustomStore))!!, stores)

        assertThat(viewModel.state.value).isEqualTo(SharedLinkState.Reading)
    }

    @Test
    fun aStoreThatCantBeMade_saysSo_andOpensNoForm() = runTest {
        val stores = FakeStoreRepository().apply { addFailure = IOException("disk full") }

        val state = opened(aLoyaltyCard(store = sendersCustomStore), stores)

        assertThat(state).isEqualTo(SharedLinkState.Refused(SharedLinkState.Problem.FAILED))
    }

    @Test
    fun aLinkFromANewerLoyScan_saysSo_andMakesNoStore() = runTest {
        val stores = FakeStoreRepository()

        // {"v":2,"anything":"new"}
        val state = viewModel("https://bdaniel.app/loyscan/add#eyJ2IjoyLCJhbnl0aGluZyI6Im5ldyJ9", stores).settled()

        assertThat(state).isEqualTo(SharedLinkState.Refused(SharedLinkState.Problem.NEWER))
        assertThat(stores.stores.value).isEmpty()
    }

    @Test
    fun aLinkThatIsNotACard_saysSo_andMakesNoStore() = runTest {
        val stores = FakeStoreRepository()

        val state = viewModel("https://bdaniel.app/loyscan/add#bm90IGpzb24", stores).settled() // "not json"

        assertThat(state).isEqualTo(SharedLinkState.Refused(SharedLinkState.Problem.NOT_A_CARD))
        assertThat(stores.stores.value).isEmpty()
    }

    private suspend fun opened(card: LoyaltyCard, stores: FakeStoreRepository) =
        viewModel(CardLink.of(card)!!, stores).settled()

    private suspend fun SharedLinkViewModel.settled() = state.first { it !is SharedLinkState.Reading }

    private fun viewModel(link: String, stores: FakeStoreRepository) =
        SharedLinkViewModel(SavedStateHandle(route = SharedLink(link.substringAfter('#'))), stores, Clock.fixed(NOW, ZoneOffset.UTC))

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-24T10:00:00Z")
    }
}
