package app.bdaniel.loyscan

import androidx.lifecycle.SavedStateHandle
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.repository.StoreRepository
import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.data.share.SharedStore
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.testing.FakeStoreRepository
import app.bdaniel.loyscan.testing.MainDispatcherRule
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A shared card's link opened in LoyScan (#25): the card form for it, with its store when this phone lacks it (#349). */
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
    fun aCustomStoreThisPhoneLacks_goesWithTheForm_underTheSendersId_andIsNotSaved() = runTest { // #349
        val stores = FakeStoreRepository()
        val card = aLoyaltyCard(store = sendersCustomStore.copy(logo = "logo-1"), number = "1234", barcodeFormat = BarcodeFormat.CODE_128)

        val form = (opened(card, stores) as SharedLinkState.Open).form

        assertThat(form.copy(sharedStore = null)).isEqualTo(
            CardForm("0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01", sharedNumber = "1234", sharedFormat = BarcodeFormat.CODE_128),
        )
        assertThat(storeWith(form)).isEqualTo(
            SharedStore(
                id = "0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01", custom = true, name = "My Gym", color = "#AA0011",
                format = BarcodeFormat.QR_CODE, rule = rule,
            ),
        )
        assertThat(stores.stores.value).isEmpty()
    }

    @Test
    fun aCatalogueStoreThisPhoneLacks_goesWithTheForm_underAnIdFromItsSlug_andIsNotSaved() = runTest { // #349
        val stores = FakeStoreRepository()

        val form = (opened(aLoyaltyCard(store = sendersCatalogueStore, number = "1234"), stores) as SharedLinkState.Open).form

        assertThat(form.storeId).isEqualTo(MADE_FROM_THE_SLUG)
        assertThat(storeWith(form)?.name).isEqualTo("Example")
        assertThat(stores.stores.value).isEmpty()
    }

    @Test
    fun aCatalogueStoreMadeForAnEarlierLink_isUsedAsItIs() = runTest { // #349
        val stores = FakeStoreRepository(listOf(aStore(id = MADE_FROM_THE_SLUG, name = "Renamed here", isCustom = true)))

        val form = (opened(aLoyaltyCard(store = sendersCatalogueStore, number = "1234"), stores) as SharedLinkState.Open).form

        assertThat(form.storeId).isEqualTo(MADE_FROM_THE_SLUG)
        assertThat(form.sharedStore).isNull()
    }

    @Test
    fun untilTheStoresHaveLoaded_theLinkIsReading() = runTest {
        val loaded = CompletableDeferred<Unit>()
        val fake = FakeStoreRepository(listOf(sendersCatalogueStore))
        val slow = object : StoreRepository by fake {
            override fun getAll() = flow {
                loaded.await()
                emitAll(fake.getAll())
            }
        }

        val viewModel = viewModel(CardLink.of(aLoyaltyCard(store = sendersCatalogueStore))!!, slow)

        assertThat(viewModel.state.value).isEqualTo(SharedLinkState.Reading)
        loaded.complete(Unit)
        assertThat(viewModel.settled()).isInstanceOf(SharedLinkState.Open::class.java)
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

    /** The store the form's route carries, read as JSON apart from the app's own reading of it. */
    private fun storeWith(form: CardForm): SharedStore? = form.sharedStore?.let { Json.decodeFromString<SharedStore>(it) }

    private fun viewModel(link: String, stores: StoreRepository) =
        SharedLinkViewModel(SavedStateHandle(route = SharedLink(link.substringAfter('#'))), stores)

    private companion object {
        /** The name-based UUID (version 3) of "loyscan-shared-store:hu-example", worked out outside the app. */
        const val MADE_FROM_THE_SLUG = "fea4fd44-bd36-3db7-bf30-4b555da30ea3"
    }
}
