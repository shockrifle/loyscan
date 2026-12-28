package app.bdaniel.loyscan

import android.net.Uri
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import app.bdaniel.loyscan.CardFormState.NumberCheck
import app.bdaniel.loyscan.data.photos.PhotoCrop
import app.bdaniel.loyscan.data.repository.StoreRepository
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.domain.cardnumber.CheckDigitAlgorithm
import app.bdaniel.loyscan.domain.cardnumber.Validation
import app.bdaniel.loyscan.testing.FakeCardPhotos
import app.bdaniel.loyscan.testing.FakeLoyaltyCardRepository
import app.bdaniel.loyscan.testing.FakeStoreRepository
import app.bdaniel.loyscan.testing.MainDispatcherRule
import app.bdaniel.loyscan.testing.SOME_INSTANT
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.cardId
import app.bdaniel.loyscan.testing.keep
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileNotFoundException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class CardFormViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    // Example rule: 8 digits shown in two groups, the last one a Luhn check digit (12345674 is valid).
    private val rule = CardNumberRule(
        id = "example",
        format = BarcodeFormat.CODE_128,
        minLength = 8,
        maxLength = 8,
        checkDigit = CardNumberRule.CheckDigit(CheckDigitAlgorithm.LUHN, CardNumberRule.CheckDigit.Mode.VERIFY),
        display = CardNumberRule.Display(pattern = "#### ####"),
    )
    private val store = aStore(id = "ruled", name = "Ruled Store", color = "#112233", cardNumberRule = rule)
    private val plainStore = aStore(id = "plain", name = "Plain Store", defaultBarcodeFormat = BarcodeFormat.QR_CODE)
    // The same rule, but the number must start with 9; for GS1-128; and for QR codes.
    private val nineStore = aStore(id = "nine", name = "Nine Store", cardNumberRule = rule.copy(coreStartsWith = listOf("9")))
    private val gs1Store = aStore(id = "gs1", name = "Gs1 Store", cardNumberRule = rule.copy(format = BarcodeFormat.GS1_128))
    private val qrStore = aStore(id = "qr", name = "A QR Store", cardNumberRule = rule.copy(format = BarcodeFormat.QR_CODE))
    private val eanStore = aStore(id = "ean", name = "Ean Store", defaultBarcodeFormat = BarcodeFormat.EAN_13)
    private val stores = FakeStoreRepository(listOf(store, plainStore, nineStore, gs1Store, qrStore, eanStore))
    private val photos = FakeCardPhotos()
    private val cards = FakeLoyaltyCardRepository(photos = photos, stores = stores)

    /** The store [MY_GYMS_CARD] brings (#349), as it is saved. */
    private val myGym = aStore(
        id = MY_GYM, name = "My Gym", color = "#AA0011", logo = null, countryCodes = emptyList(),
        defaultBarcodeFormat = BarcodeFormat.QR_CODE, isCustom = true, updatedAt = NOW,
        cardNumberRule = CardNumberRule(id = "example", format = BarcodeFormat.CODE_128, minLength = 4, maxLength = 4, prefix = "99"),
    )

    @Test
    fun typedForm_startsEmpty_andCantBeSaved() = runTest {
        viewModel(CardForm("ruled")).state.test {
            val state = awaitLoaded()
            assertThat(state.store).isEqualTo(store)
            assertThat(state.number).isEmpty()
            assertThat(state.check).isEqualTo(NumberCheck.Empty)
            assertThat(state.canSave).isFalse()
        }
    }

    @Test
    fun aValidNumber_canBeSaved_andIsShownFormattedByTheRule() = runTest {
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")

            val state = awaitItem()
            assertThat(state.check).isEqualTo(NumberCheck.Valid)
            assertThat(state.canSave).isTrue()
            assertThat(state.shownAs).isEqualTo("1234 5674")
            assertThat(state.barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
        }
    }

    @Test
    fun aTypedNumberTheFormatOfAStoreWithoutARuleCantHold_saysSo_andCanStillBeSavedAnyway() = runTest { // #47 review
        val viewModel = viewModel(CardForm("ean"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("5901234123458") // wrong EAN-13 check digit

            val state = awaitItem()
            assertThat(state.check).isEqualTo(NumberCheck.DoesNotFitFormat(BarcodeFormat.EAN_13))
            assertThat(state.canSave).isTrue()
        }
    }

    @Test
    fun aTypedNumberTooLongForAReadableBarcodeOfAStoreWithoutARule_saysSo_andCanStillBeSavedAnyway() = runTest { // #285
        stores.add(aStore(id = "code128", name = "Code Store", defaultBarcodeFormat = BarcodeFormat.CODE_128))
        val viewModel = viewModel(CardForm("code128"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("A".repeat(48)) // 585 modules: fits the card screen
            assertThat(awaitItem().check).isEqualTo(NumberCheck.Valid)
            viewModel.onNumberChange("A".repeat(49)) // 596 modules: drawn as a QR code instead

            val state = awaitItem()
            assertThat(state.check).isEqualTo(NumberCheck.TooLongForFormat(BarcodeFormat.CODE_128))
            assertThat(state.canSave).isTrue()
        }
    }

    @Test
    fun aTypedNumberOneDigitShortOfAnEan13_isFlagged_notCompletedWithACheckDigit() = runTest { // #47 review, round 2
        val viewModel = viewModel(CardForm("ean"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("590123412345")

            assertThat(awaitItem().check).isEqualTo(NumberCheck.DoesNotFitFormat(BarcodeFormat.EAN_13))
        }
    }

    @Test
    fun aTypedNumberTheFormatOfAStoreWithoutARuleHolds_isValid() = runTest {
        val viewModel = viewModel(CardForm("ean"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("5901234123457")

            assertThat(awaitItem().check).isEqualTo(NumberCheck.Valid)
        }
    }

    @Test
    fun anInvalidNumber_saysWhy_andCanStillBeSavedAnyway() = runTest {
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345675")
            assertThat(awaitItem().check).isEqualTo(NumberCheck.Invalid(setOf(Validation.Error.BAD_CHECK_DIGIT)))

            viewModel.onNumberChange("123")
            val state = awaitItem()
            assertThat(state.check).isEqualTo(NumberCheck.Invalid(setOf(Validation.Error.TOO_SHORT)))
            assertThat(state.canSave).isTrue()
        }
    }

    @Test
    fun aNumberAlreadyInTheRulesFormat_isNotShownTwice() = runTest {
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("1234 5674")

            assertThat(awaitItem().shownAs).isNull()
        }
    }

    @Test
    fun aScan_isShownAsTheStoresNumber_andKeepsItsFormat() = runTest {
        viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)).state.test {
            val state = awaitLoaded()
            assertThat(state.number).isEqualTo("1234 5674")
            assertThat(state.scannedFormat).isEqualTo(BarcodeFormat.CODE_128)
            assertThat(state.check).isEqualTo(NumberCheck.Valid)
            assertThat(state.canSave).isTrue()
        }
    }

    @Test
    fun aScanTheStoresRuleDoesNotMatch_isFlagged_andCanStillBeSavedAnyway() = runTest {
        viewModel(CardForm("ruled", scannedContent = "ABC-123", scannedFormat = BarcodeFormat.QR_CODE)).state.test {
            val state = awaitLoaded()
            assertThat(state.number).isEqualTo("ABC-123")
            assertThat(state.check).isEqualTo(NumberCheck.ScanDoesNotMatchStore)
            assertThat(state.canSave).isTrue()
        }
    }

    @Test
    fun aGs1ScanOfARulesNumber_isNotFlaggedForItsFormat() = runTest { // #47
        viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.GS1_128)).state.test {
            assertThat(awaitLoaded().check).isEqualTo(NumberCheck.Valid)
        }
    }

    @Test
    fun aScanForAStoreWithoutARule_isValid() = runTest {
        viewModel(CardForm("plain", scannedContent = "anything", scannedFormat = BarcodeFormat.AZTEC)).state.test {
            val state = awaitLoaded()
            assertThat(state.check).isEqualTo(NumberCheck.Valid)
            assertThat(state.barcodeFormat).isEqualTo(BarcodeFormat.AZTEC)
        }
    }

    @Test
    fun editingAScannedNumber_makesItATypedNumber() = runTest {
        val viewModel = viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("1234 567")

            val state = awaitItem()
            assertThat(state.number).isEqualTo("1234 567")
            assertThat(state.scannedFormat).isNull()
            assertThat(state.check).isEqualTo(NumberCheck.Invalid(setOf(Validation.Error.TOO_SHORT)))
            assertThat(state.barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
        }
    }

    @Test
    fun editingAScanTheRuleReadsInAnotherFormat_startsAtTheRulesType_soTheRuleBuildsTheBarcode() = runTest { // #187 review
        // The field shows the rule's core ("1234 5674"), not the QR content: kept in QR with the rule off, the core text
        // itself would become the barcode.
        val viewModel = viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.QR_CODE))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("1234 567")

            val state = awaitItem()
            assertThat(state.barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
            assertThat(state.check).isEqualTo(NumberCheck.Invalid(setOf(Validation.Error.TOO_SHORT)))
            assertThat(state.numberDigitsOnly).isTrue()
        }
    }

    @Test
    fun editingAPlainReadOfAGs1RulesCard_isSavedInTheRulesGs1Type_builtByTheRule() = runTest { // #187 review: a Tesco card read without its GS1 mark
        val viewModel = viewModel(CardForm("gs1", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("1234 5682")
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved.barcodeFormat).isEqualTo(BarcodeFormat.GS1_128)
            assertThat(saved.barcodeContent).isEqualTo("12345682") // by the rule: the spaces go
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun savingATypedNumber_storesANewCard_andReportsItsId() = runTest {
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onLabelChange("  Gold card ")
            viewModel.onNumberChange(" 1234 5674 ")
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved).isEqualTo(
                LoyaltyCard.EMPTY.copy(
                    id = saved.id,
                    store = store,
                    label = "Gold card",
                    number = "1234 5674",
                    createdAt = NOW,
                    updatedAt = NOW,
                )
            )
            assertThat(expectMostRecentItem().savedCardId).isEqualTo(saved.id)
        }
    }

    @Test
    fun savingAnUntouchedScan_storesTheScannedContentVerbatim_withItsFormat() = runTest {
        val viewModel = viewModel(CardForm("plain", scannedContent = "10ABC\u001D97", scannedFormat = BarcodeFormat.GS1_128))

        viewModel.state.test {
            awaitLoaded()
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved.number).isEqualTo("10ABC\u001D97")
            assertThat(saved.scannedFormat).isEqualTo(BarcodeFormat.GS1_128)
            assertThat(saved.label).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun savingAnEditedScan_storesTheTypedNumber_withoutTheScannedFormat() = runTest {
        val viewModel = viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.QR_CODE))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("1234 5682")
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved.number).isEqualTo("1234 5682")
            assertThat(saved.scannedFormat).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aScanShownDifferentlyFromItsContent_cantBeEdited_soItsRenderingNeverBecomesTheNumber() = runTest {
        // A GS1 scan for a store without a rule is shown as printed, (01)…(10)…; that text isn't the barcode content.
        val viewModel = viewModel(CardForm("plain", scannedContent = "0109501101530003\u001D10ABC", scannedFormat = BarcodeFormat.GS1_128))

        viewModel.state.test {
            val state = awaitLoaded()
            assertThat(state.number).isEqualTo("(01)09501101530003(10)ABC")
            assertThat(state.numberEditable).isFalse()

            viewModel.onNumberChange("(01)09501101530003(10)ABD")
            assertThat(viewModel.number).isEqualTo("(01)09501101530003(10)ABC") // #60: the field's text too
            viewModel.save()

            assertThat(cards.cards.value.single().number).isEqualTo("0109501101530003\u001D10ABC")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aScanShownDifferentlyFromItsContent_cantBeEdited_beforeTheStoresHaveLoaded() = runTest { // #50 review
        val lateStores = object : StoreRepository by stores {
            override fun getAll() = flow { delay(1); emitAll(stores.getAll()) } // as Room's, not on construction
        }
        val viewModel = CardFormViewModel(
            SavedStateHandle(route = CardForm("plain", scannedContent = "0109501101530003\u001D10ABC", scannedFormat = BarcodeFormat.GS1_128)),
            lateStores, cards, Clock.fixed(NOW, ZoneOffset.UTC), photos,
        )

        viewModel.onNumberChange("(01)09501101530003(10)ABD")
        assertThat(viewModel.number).isEmpty() // #60: the field's text isn't written either

        viewModel.state.test {
            awaitLoaded()
            assertThat(viewModel.number).isEqualTo("(01)09501101530003(10)ABC")
            viewModel.save()

            assertThat(cards.cards.value.single().number).isEqualTo("0109501101530003\u001D10ABC")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aNumberTypedInsteadOfAScan_canBeEdited_afterTheScreenStoppedObservingTheForm() = runTest { // #50 review
        val viewModel = viewModel(CardForm("plain", scannedContent = "0109501101530003\u001D10ABC", scannedFormat = BarcodeFormat.GS1_128))
        viewModel.state.test { awaitLoaded(); cancelAndIgnoreRemainingEvents() }
        advanceTimeBy(10_000)

        viewModel.typeNumberInstead()
        viewModel.onNumberChange("12345")

        assertThat(viewModel.state.value.number).isEqualTo("12345")
    }

    @Test
    fun typingInsteadOfAScan_clearsTheNumber_andMakesItTyped() = runTest {
        val viewModel = viewModel(CardForm("plain", scannedContent = "0109501101530003\u001D10ABC", scannedFormat = BarcodeFormat.GS1_128))

        viewModel.state.test {
            awaitLoaded()
            viewModel.typeNumberInstead()

            val state = expectMostRecentItem()
            assertThat(state.number).isEmpty()
            assertThat(state.numberEditable).isTrue()
            assertThat(state.scannedFormat).isNull()
            assertThat(state.check).isEqualTo(NumberCheck.Empty)
        }
        assertThat(viewModel.number).isEmpty() // #60: typed, so a store switch doesn't bring the scan back
        viewModel.switchStore("ruled")
        assertThat(viewModel.number).isEmpty()
    }

    @Test
    fun aScanTheRuleReadsBack_orShownAsScanned_canBeEdited() = runTest {
        viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)).state.test {
            assertThat(awaitLoaded().numberEditable).isTrue()
        }
        viewModel(CardForm("plain", scannedContent = "ABC-123", scannedFormat = BarcodeFormat.QR_CODE)).state.test {
            assertThat(awaitLoaded().numberEditable).isTrue()
        }
    }

    @Test
    fun theLabelAndAnEditedScan_areRestoredAfterProcessDeath() = runTest {
        val handle = SavedStateHandle(route = CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.QR_CODE))
        viewModel(handle).run {
            onLabelChange("Gold card")
            onNumberChange("1234")
        }
        val restored = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })

        viewModel(restored).state.test {
            val state = awaitLoaded()
            assertThat(state.label).isEqualTo("Gold card")
            assertThat(state.number).isEqualTo("1234")
            assertThat(state.scannedFormat).isNull()
        }
        assertThat(viewModel(restored).label).isEqualTo("Gold card") // #60: the field's text too
        assertThat(viewModel(restored).number).isEqualTo("1234")
    }

    @Test
    fun savingTwice_storesOneCard() = runTest {
        val viewModel = viewModel(CardForm("plain", scannedContent = "123", scannedFormat = BarcodeFormat.QR_CODE))

        viewModel.state.test {
            awaitLoaded()
            viewModel.save()
            viewModel.save()

            assertThat(cards.cards.value).hasSize(1)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aFailedSave_keepsTheFormOpen_saysSo_andCanBeSavedAgain() = runTest { // #49
        val viewModel = viewModel(CardForm("plain", scannedContent = "123", scannedFormat = BarcodeFormat.QR_CODE))
        cards.addFailure = IllegalStateException("insert failed")

        viewModel.state.test {
            awaitLoaded()
            viewModel.save()

            val failed = expectMostRecentItem()
            assertThat(failed.saveFailed).isTrue()
            assertThat(failed.savedCardId).isNull()
            assertThat(failed.canSave).isTrue()

            cards.addFailure = null
            viewModel.save()

            val saved = expectMostRecentItem()
            assertThat(saved.saveFailed).isFalse()
            assertThat(saved.savedCardId).isEqualTo(cards.cards.value.single().id)
        }
    }

    @Test
    fun aScanThePickedStoresRuleRejects_suggestsEveryStoreWhoseRuleReadsIt_exactFormatFirst() = runTest { // #6
        viewModel(CardForm("nine", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)).state.test {
            val state = awaitLoaded()
            assertThat(state.check).isEqualTo(NumberCheck.ScanDoesNotMatchStore)
            assertThat(state.suggestedStores).containsExactly(store, gs1Store, qrStore).inOrder()
        }
    }

    @Test
    fun aScanThePickedStoreReadsInItsExactFormat_suggestsNothing() = runTest {
        viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)).state.test {
            assertThat(awaitLoaded().suggestedStores).isEmpty()
        }
    }

    @Test
    fun aScanThePickedStoreReadsOnlyByItsSymbology_suggestsTheStoresWhoseRuleNamesTheExactFormat() = runTest {
        // A GS1-128 scan: the picked Code 128 rule reads it, but the GS1-128 store's rule names its exact format.
        viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.GS1_128)).state.test {
            val state = awaitLoaded()
            assertThat(state.check).isEqualTo(NumberCheck.Valid)
            assertThat(state.suggestedStores).containsExactly(gs1Store)
        }
    }

    @Test
    fun aScanWithoutTheGs1MarkThePickedGs1RuleReads_suggestsNothing() = runTest { // review of #6, #47
        // A plain Code 128 read of a GS1-128 store's card: another store's Code 128 rule reading it isn't a better match.
        viewModel(CardForm("gs1", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)).state.test {
            val state = awaitLoaded()
            assertThat(state.check).isEqualTo(NumberCheck.Valid)
            assertThat(state.suggestedStores).isEmpty()
        }
    }

    @Test
    fun aScanThePickedRuleReadsInAnotherSymbology_suggestsNothing() = runTest { // review of #6
        viewModel(CardForm("qr", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)).state.test {
            val state = awaitLoaded()
            assertThat(state.check).isEqualTo(NumberCheck.Valid)
            assertThat(state.suggestedStores).isEmpty()
        }
    }

    @Test
    fun aScanForAStoreWithoutARule_suggestsEveryStoreWhoseRuleReadsIt() = runTest {
        viewModel(CardForm("plain", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)).state.test {
            val state = awaitLoaded()
            assertThat(state.check).isEqualTo(NumberCheck.Valid)
            assertThat(state.suggestedStores).containsExactly(store, gs1Store, qrStore).inOrder()
        }
    }

    @Test
    fun aCardFormAfterTheNewStoreForm_doesntSuggestTheStoresPassedOverThere() = runTest { // #188
        viewModel(CardForm("plain", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128, passedOver = listOf("ruled", "qr")))
            .state.test {
                assertThat(awaitLoaded().suggestedStores).containsExactly(gs1Store)
            }
    }

    @Test
    fun aTypedNumber_suggestsNothing() = runTest {
        val viewModel = viewModel(CardForm("nine"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")

            val state = awaitItem()
            assertThat(state.check).isEqualTo(NumberCheck.Invalid(setOf(Validation.Error.WRONG_START)))
            assertThat(state.suggestedStores).isEmpty()
        }
    }

    @Test
    fun switchingToASuggestedStore_keepsTheScanAndTheLabel_andSavesTheCardForThatStore() = runTest {
        val viewModel = viewModel(CardForm("nine", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onLabelChange("Mine")
            viewModel.switchStore("ruled")

            val state = expectMostRecentItem()
            assertThat(state.store).isEqualTo(store)
            assertThat(state.label).isEqualTo("Mine")
            assertThat(state.number).isEqualTo("1234 5674")
            assertThat(state.scannedFormat).isEqualTo(BarcodeFormat.CODE_128)
            assertThat(state.check).isEqualTo(NumberCheck.Valid)
            assertThat(state.suggestedStores).isEmpty()

            viewModel.save()
            expectMostRecentItem()
            val saved = cards.cards.value.single()
            assertThat(saved.store.id).isEqualTo("ruled")
            assertThat(saved.number).isEqualTo("12345674")
            assertThat(saved.scannedFormat).isEqualTo(BarcodeFormat.CODE_128)
            assertThat(saved.label).isEqualTo("Mine")
        }
    }

    @Test
    fun aSwitchedStore_isRestoredAfterProcessDeath() = runTest {
        val handle = SavedStateHandle(route = CardForm("nine", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        viewModel(handle).switchStore("ruled")

        val restored = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })

        viewModel(restored).state.test {
            assertThat(awaitLoaded().store).isEqualTo(store)
        }
    }

    @Test
    fun anUnknownStore_cantBeSaved() = runTest {
        val viewModel = viewModel(CardForm("missing", scannedContent = "123", scannedFormat = BarcodeFormat.QR_CODE))

        viewModel.state.test {
            assertThat(awaitItem().canSave).isFalse()
            viewModel.save()

            assertThat(cards.cards.value).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aStoreRemovedWhileTheFormIsOpen_saysSo_andCantBeSaved() = runTest { // #51
        val viewModel = viewModel(CardForm("plain"))

        viewModel.state.test {
            assertThat(awaitItem().storeGone).isFalse() // still loading
            viewModel.onNumberChange("4242")
            assertThat(expectMostRecentItem().canSave).isTrue()

            stores.stores.value = stores.stores.value.filterNot { it.id == "plain" }
            val state = expectMostRecentItem()
            assertThat(state.storeGone).isTrue()
            assertThat(state.canSave).isFalse()
            viewModel.save()

            assertThat(cards.cards.value).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingATypedCard_startsWithItsStoreLabelNumberAndNote() = runTest { // #8, note: #9
        cards.cards.value = listOf(
            aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674", note = "Expires in May")
        )

        viewModel(CardForm("ruled", cardId = cardId(1))).state.test {
            val state = awaitLoaded()
            assertThat(state.editing).isTrue()
            assertThat(state.store).isEqualTo(store)
            assertThat(state.label).isEqualTo("Gold card")
            assertThat(state.note).isEqualTo("Expires in May")
            assertThat(state.number).isEqualTo("12345674")
            assertThat(state.scannedFormat).isNull()
            assertThat(state.check).isEqualTo(NumberCheck.Valid)
            assertThat(state.canSave).isTrue()
        }
        val fields = viewModel(CardForm("ruled", cardId = cardId(1)))
        assertThat(fields.label).isEqualTo("Gold card") // #60: the fields' text, seeded from the card
        assertThat(fields.note).isEqualTo("Expires in May")
        assertThat(fields.number).isEqualTo("12345674")
    }

    @Test
    fun editingAScannedCard_startsAsItsUntouchedScan() = runTest { // #8
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", scannedFormat = BarcodeFormat.QR_CODE))

        viewModel(CardForm("ruled", cardId = cardId(1))).state.test {
            val state = awaitLoaded()
            assertThat(state.number).isEqualTo("1234 5674")
            assertThat(state.scannedFormat).isEqualTo(BarcodeFormat.QR_CODE)
            assertThat(state.label).isEmpty()
        }
        assertThat(viewModel(CardForm("ruled", cardId = cardId(1))).number).isEqualTo("1234 5674") // #60: the field's text
    }

    @Test
    fun savingAnEdit_updatesTheCard_keepingItsIdCreationUseAndNote() = runTest { // #8
        val original = aLoyaltyCard(
            id = cardId(1),
            store = store,
            label = "Gold card",
            number = "12345674",
            createdAt = SOME_INSTANT,
            lastUsedAt = SOME_INSTANT,
            useCount = 3,
            note = "Expires in May",
            updatedAt = SOME_INSTANT,
        )
        cards.cards.value = listOf(original)
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onLabelChange("  ")
            viewModel.onNumberChange("1234 5682")
            viewModel.save()

            assertThat(cards.cards.value).containsExactly(original.copy(label = null, number = "1234 5682", updatedAt = NOW))
            assertThat(expectMostRecentItem().savedCardId).isEqualTo(cardId(1))
        }
    }

    @Test
    fun aNote_isSavedWithANewCard_trimmed() = runTest { // #9
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.onNoteChange("  PIN hint: birthday\nGold tier \n")
            viewModel.save()

            assertThat(cards.cards.value.single().note).isEqualTo("PIN hint: birthday\nGold tier")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingTheNote_savesIt() = runTest { // #9
        val original = aLoyaltyCard(id = cardId(1), store = store, number = "12345674", note = "Expires in May")
        cards.cards.value = listOf(original)
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNoteChange("Expires in June")
            assertThat(awaitItem().note).isEqualTo("Expires in June")
            viewModel.save()

            assertThat(cards.cards.value).containsExactly(original.copy(note = "Expires in June", updatedAt = NOW))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aBlankNote_isSavedAsNull() = runTest { // #9
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", note = "Expires in May"))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNoteChange(" \n ")
            viewModel.save()

            assertThat(cards.cards.value.single().note).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingAScannedCardsNumberByHand_savesItAsTyped_withoutItsScannedFormat() = runTest { // #8, data-model-v2
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", scannedFormat = BarcodeFormat.QR_CODE))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("1234 5682")
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved.number).isEqualTo("1234 5682")
            assertThat(saved.scannedFormat).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun savingAScannedCardWithOnlyItsLabelEdited_keepsItAsScanned() = runTest { // #8
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", scannedFormat = BarcodeFormat.QR_CODE))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onLabelChange("Gold card")
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved.label).isEqualTo("Gold card")
            assertThat(saved.number).isEqualTo("12345674")
            assertThat(saved.scannedFormat).isEqualTo(BarcodeFormat.QR_CODE)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingACard_offersEveryOtherStore_byName() = runTest { // #8
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674"))

        viewModel(CardForm("ruled", cardId = cardId(1))).state.test {
            assertThat(awaitLoaded().otherStores.map { it.id }).containsExactly("qr", "ean", "gs1", "nine", "plain").inOrder()
        }
    }

    @Test
    fun addingACard_offersNoOtherStore() = runTest { // #8: back returns to the picker
        viewModel(CardForm("ruled")).state.test {
            assertThat(awaitLoaded().otherStores).isEmpty()
        }
    }

    @Test
    fun movingATypedCardToAnotherStore_checksItsNumberAgainstThatStoresRule_andSavesItThere() = runTest { // #8
        val original = aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674", useCount = 3)
        cards.cards.value = listOf(original)
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.switchStore("nine")

            val state = expectMostRecentItem()
            assertThat(state.store).isEqualTo(nineStore)
            assertThat(state.label).isEqualTo("Gold card")
            assertThat(state.number).isEqualTo("12345674")
            assertThat(state.check).isEqualTo(NumberCheck.Invalid(setOf(Validation.Error.WRONG_START)))
            assertThat(state.otherStores.map { it.id }).containsExactly("qr", "ean", "gs1", "plain", "ruled").inOrder()

            viewModel.save()
            assertThat(expectMostRecentItem().savedCardId).isEqualTo(cardId(1))
            assertThat(cards.cards.value).containsExactly(original.copy(store = nineStore, updatedAt = NOW))
        }
    }

    @Test
    fun movingAScannedCardToAStoreWhoseRuleRejectsIt_saysSo_offersItsStoreBack_andSavesTheScanAsItWas() = runTest { // #8 review
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.switchStore("nine")

            val state = expectMostRecentItem()
            assertThat(state.check).isEqualTo(NumberCheck.ScanDoesNotMatchStore)
            assertThat(state.scannedFormat).isEqualTo(BarcodeFormat.CODE_128)
            assertThat(state.suggestedStores).contains(store)

            viewModel.save()
            expectMostRecentItem()
            val saved = cards.cards.value.single()
            assertThat(saved.store.id).isEqualTo("nine")
            assertThat(saved.number).isEqualTo("12345674")
            assertThat(saved.scannedFormat).isEqualTo(BarcodeFormat.CODE_128)
        }
    }

    @Test
    fun theStoreCantBeSwitchedWhileTheCardIsSaving() = runTest { // #8 review: the card would open in the other store's colour
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674"))
        val gate = CompletableDeferred<Unit>()
        cards.updateGate = gate
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.save()
            viewModel.switchStore("nine")
            gate.complete(Unit)

            val state = expectMostRecentItem()
            assertThat(state.savedCardId).isEqualTo(cardId(1))
            assertThat(state.store).isEqualTo(store)
            viewModel.switchStore("nine") // nor once it is saved, while the card opens
            assertThat(viewModel.state.value.store).isEqualTo(store)
            assertThat(cards.cards.value.single().store).isEqualTo(store)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anEdit_isRestoredAfterProcessDeath() = runTest { // #8, note: #9
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674"))
        val handle = SavedStateHandle(route = CardForm("ruled", cardId = cardId(1)))
        viewModel(handle).run {
            state.test {
                awaitLoaded()
                onLabelChange("")
                onNumberChange("1234")
                onNoteChange("Expires in June")
                cancelAndIgnoreRemainingEvents()
            }
        }
        val restored = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })

        viewModel(restored).state.test {
            val state = awaitLoaded()
            assertThat(state.label).isEmpty()
            assertThat(state.number).isEqualTo("1234")
            assertThat(state.note).isEqualTo("Expires in June")
        }
        viewModel(restored).run { // #60: the fields' text, as typed, not seeded again from the card
            assertThat(label).isEmpty()
            assertThat(note).isEqualTo("Expires in June")
            assertThat(number).isEqualTo("1234")
        }
    }

    @Test
    fun anUntouchedEdit_isRestoredAsTheCard() = runTest { // #60: seeding leaves the saved keys null
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674", note = "Expires in May"))
        val handle = SavedStateHandle(route = CardForm("ruled", cardId = cardId(1)))
        viewModel(handle).state.test {
            awaitLoaded()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(handle.get<String>("label")).isNull()
        assertThat(handle.get<String>("note")).isNull()
        assertThat(handle.get<String>("typedNumber")).isNull()
        val restored = viewModel(handle.snapshot())
        assertThat(restored.label).isEqualTo("Gold card")
        assertThat(restored.note).isEqualTo("Expires in May")
        assertThat(restored.number).isEqualTo("12345674")
        restored.state.test { assertThat(awaitLoaded().hasChanges).isFalse() }
    }

    @Test
    fun anUntouchedScannedEdit_isRestoredAsItsShownScan() = runTest { // #60: following the shown number leaves the key null
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", scannedFormat = BarcodeFormat.QR_CODE))
        val handle = SavedStateHandle(route = CardForm("ruled", cardId = cardId(1)))
        viewModel(handle).state.test {
            awaitLoaded()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(handle.get<String>("typedNumber")).isNull()
        val restored = viewModel(handle.snapshot())
        assertThat(restored.number).isEqualTo("1234 5674")
        restored.state.test { assertThat(awaitLoaded().hasChanges).isFalse() }
    }

    @Test
    fun theNumber_isComposeState_writtenAndReadBackAtOnce() = runTest { // #60
        val viewModel = viewModel(CardForm("ruled"))
        viewModel.state.test { awaitLoaded(); cancelAndIgnoreRemainingEvents() } // onNumberChange refuses until loaded
        val writes = mutableListOf<Any>()
        val reads = mutableListOf<Any>()

        Snapshot.observe(writeObserver = { writes += it }) { viewModel.onNumberChange("1234") }
        val text = Snapshot.observe(readObserver = { reads += it }) { viewModel.number }

        assertThat(text).isEqualTo("1234")
        assertThat(writes).isNotEmpty()
        assertThat(reads).isNotEmpty()
    }

    @Test
    fun anAddForm_startsWithNoNumber() { // #60
        assertThat(viewModel(CardForm("ruled")).number).isEmpty()
    }

    @Test
    fun anUntouchedScan_followsTheStoresReading_whenTheStoreIsSwitched() = runTest { // #60: rewritten with its source
        val handle = SavedStateHandle(route = CardForm("nine", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        val viewModel = viewModel(handle)
        viewModel.state.test { awaitLoaded(); cancelAndIgnoreRemainingEvents() }
        assertThat(viewModel.number).isEqualTo("12345674") // the nine store's rule doesn't read it: shown as scanned

        viewModel.switchStore("ruled")

        assertThat(viewModel.number).isEqualTo("1234 5674")
        assertThat(viewModel.state.value.number).isEqualTo("1234 5674")
        assertThat(handle.get<String>("typedNumber")).isNull()
    }

    @Test
    fun anUntouchedTypedNumber_followsTheCard_whenItChanges() = runTest { // #60: rewritten with its source
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674"))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))
        assertThat(viewModel.number).isEqualTo("12345674")

        cards.cards.value = listOf(cards.cards.value.single().copy(number = "12345682"))

        assertThat(viewModel.number).isEqualTo("12345682")
    }

    @Test
    fun aTypedNumber_isNotRewritten_byACardOrStoreUpdate_orAStoreSwitch() = runTest { // #60
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674"))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))
        viewModel.state.test { awaitLoaded(); cancelAndIgnoreRemainingEvents() }
        viewModel.onNumberChange("1234")

        cards.cards.value = listOf(cards.cards.value.single().copy(number = "12345682"))
        stores.stores.value = stores.stores.value.map { if (it.id == store.id) it.copy(name = "Renamed") else it }
        viewModel.switchStore("nine")

        assertThat(viewModel.number).isEqualTo("1234")
    }

    @Test
    fun aRestoredTypedNumber_isNotRewritten_byTheStateBeforeTheFormLoads() = runTest { // #60: the key is checked per write
        val lateStores = object : StoreRepository by stores {
            override fun getAll() = flow { delay(1); emitAll(stores.getAll()) } // as Room's, not on construction
        }
        val handle = SavedStateHandle(route = CardForm("ruled"))
        handle["typedNumber"] = "1234"

        val viewModel = CardFormViewModel(handle, lateStores, cards, Clock.fixed(NOW, ZoneOffset.UTC), photos)

        assertThat(viewModel.number).isEqualTo("1234") // the not-loaded state's number is ""
        viewModel.state.test { awaitLoaded(); cancelAndIgnoreRemainingEvents() }
        assertThat(viewModel.number).isEqualTo("1234")
    }

    @Test
    fun theLabelAndNote_areComposeState_writtenAndReadBackAtOnce() { // #60
        val viewModel = viewModel(CardForm("ruled"))
        val writes = mutableListOf<Any>()
        val reads = mutableListOf<Any>()

        Snapshot.observe(writeObserver = { writes += it }) {
            viewModel.onLabelChange("Gold card")
            viewModel.onNoteChange("Expires in May")
        }
        val texts = Snapshot.observe(readObserver = { reads += it }) { viewModel.label to viewModel.note }

        // The text fields reading them recompose on the write itself, with no flow collected in between.
        assertThat(texts).isEqualTo("Gold card" to "Expires in May")
        assertThat(writes).isNotEmpty()
        assertThat(reads).isNotEmpty()
    }

    @Test
    fun anAddForm_startsWithNoLabelOrNote() { // #60
        val viewModel = viewModel(CardForm("ruled"))

        assertThat(viewModel.label).isEmpty()
        assertThat(viewModel.note).isEmpty()
    }

    @Test
    fun aTypedLabelAndNote_areNotOverwritten_whenTheCardChanges() = runTest { // #60: seeded once, not per update
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674", note = "Expires in May"))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))
        viewModel.onLabelChange("Silver card")
        viewModel.onNoteChange("Expires in June")

        cards.cards.value = listOf(cards.cards.value.single().copy(label = "Platinum", note = "Never"))
        stores.stores.value = stores.stores.value.map { if (it.id == store.id) it.copy(name = "Renamed") else it }

        assertThat(viewModel.label).isEqualTo("Silver card")
        assertThat(viewModel.note).isEqualTo("Expires in June")
    }

    @Test
    fun anUntouchedLabelAndNote_keepTheirSeededText_whenTheCardChanges() = runTest { // #60: seeded once, not per update
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674", note = "Expires in May"))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        cards.cards.value = listOf(cards.cards.value.single().copy(label = "Platinum", note = "Never"))

        assertThat(viewModel.label).isEqualTo("Gold card")
        assertThat(viewModel.note).isEqualTo("Expires in May")
    }

    @Test
    fun aLabelAndNoteTypedBeforeTheCardLoads_winOverTheSeeding() = runTest { // #60
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674", note = "Expires in May"))
        val gate = CompletableDeferred<Unit>()
        cards.cardLoadGate = gate
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))
        viewModel.onLabelChange("Silver card")
        viewModel.onNoteChange("Expires in June")

        gate.complete(Unit)

        assertThat(viewModel.label).isEqualTo("Silver card")
        assertThat(viewModel.note).isEqualTo("Expires in June")
    }

    @Test
    fun aLabelAndNoteClearedToEmpty_stayEmpty_onTheEditForm() = runTest { // #60: "" is typed, not untouched
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674", note = "Expires in May"))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))
        viewModel.onLabelChange("")
        viewModel.onNoteChange("")

        cards.cards.value = listOf(cards.cards.value.single().copy(label = "Platinum", note = "Never"))

        assertThat(viewModel.label).isEmpty()
        assertThat(viewModel.note).isEmpty()
        viewModel.state.test {
            val state = awaitLoaded()
            assertThat(state.label).isEmpty()
            assertThat(state.note).isEmpty()
        }
    }

    @Test
    fun editingACardThatIsGone_cantBeSaved() = runTest { // #8: deleted, or a stale route
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(99)))

        viewModel.state.test {
            val state = awaitItem()
            assertThat(state.store).isNull()
            assertThat(state.canSave).isFalse()
            viewModel.save()

            assertThat(cards.cards.value).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aFailedEdit_keepsTheFormOpen_andSaysSo() = runTest { // #8, as a failed add (#49)
        val original = aLoyaltyCard(id = cardId(1), store = store, number = "12345674")
        cards.cards.value = listOf(original)
        cards.updateFailure = IllegalStateException("update failed")
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onLabelChange("Gold card")
            viewModel.save()

            val failed = expectMostRecentItem()
            assertThat(failed.saveFailed).isTrue()
            assertThat(failed.savedCardId).isNull()
            assertThat(cards.cards.value).containsExactly(original)
        }
    }

    @Test
    fun aSaveStillRunningWhenTheFormCloses_isStillSaved() = runTest { // #64: Back pressed during the save
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        val owner = ViewModelStore()
        val viewModel = owner.keep { viewModel(CardForm("ruled")) }
        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        owner.clear()
        gate.complete(Unit)

        assertThat(cards.cards.value.single().number).isEqualTo("12345674")
    }

    @Test
    fun anEditStillSavingWhenTheFormCloses_isStillSaved() = runTest { // #64
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674"))
        val gate = CompletableDeferred<Unit>()
        cards.updateGate = gate
        val owner = ViewModelStore()
        val viewModel = owner.keep { viewModel(CardForm("ruled", cardId = cardId(1))) }
        viewModel.state.test {
            awaitLoaded()
            viewModel.onLabelChange("Gold card")
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        owner.clear()
        gate.complete(Unit)

        assertThat(cards.cards.value.single().label).isEqualTo("Gold card")
    }

    @Test
    fun aPickedFrontPhoto_isShown_andSavedWithTheNewCard() = runTest { // #10
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            assertThat(viewModel.state.value.frontPhoto).isEqualTo("photo-1")

            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(photos.staged).containsExactly(PICKED)
        assertThat(photos.cropped).containsExactly("staged-1" to PhotoCrop.WHOLE)
        assertThat(cards.cards.value.single().frontPhotoPath).isEqualTo("photo-1")
        assertThat(cards.cards.value.single().backPhotoPath).isNull()
    }

    @Test
    fun editingACard_startsWithItsPhotos_andAPickedBackPhotoReplacesItsOwnOnSave() = runTest { // #10
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", backPhotoPath = "back"))
        photos.stored += setOf("front", "back")
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            val state = awaitLoaded()
            assertThat(state.frontPhoto).isEqualTo("front")
            assertThat(state.backPhoto).isEqualTo("back")

            viewModel.pickAndCrop(CardPhotoSide.BACK)
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isEqualTo("front")
        assertThat(cards.cards.value.single().backPhotoPath).isEqualTo("photo-1")
        // The card's own back photo is the repository's to delete, once the edit is saved.
        assertThat(photos.stored).containsExactly("front", "photo-1")
    }

    @Test
    fun editingACardWhosePhotoFileIsMissing_startsWithThatSideEmpty_andSavingClearsItsName() = runTest { // #87
        // A cloud restore brings the row back without the photo files.
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", backPhotoPath = "lost"))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            val state = awaitLoaded()
            assertThat(state.frontPhoto).isEqualTo("front")
            assertThat(state.backPhoto).isNull()

            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isEqualTo("front")
        assertThat(cards.cards.value.single().backPhotoPath).isNull()
    }

    @Test
    fun removingACardsPhoto_savesTheCardWithoutIt() = runTest { // #10
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.removePhoto(CardPhotoSide.FRONT)
            assertThat(expectMostRecentItem().frontPhoto).isNull()
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isNull()
    }

    @Test
    fun aPhotoPickedInTheForm_isDeleted_whenAnotherReplacesIt_orItIsRemoved() = runTest { // #10
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.pickAndCrop(CardPhotoSide.BACK)
            viewModel.removePhoto(CardPhotoSide.BACK)
            assertThat(expectMostRecentItem().frontPhoto).isEqualTo("photo-2")
        }

        assertThat(photos.stored).containsExactly("photo-2")
    }

    @Test
    fun aFormClosedWithoutSaving_leavesItsPicksToTheSweep_andKeepsTheCardsOwn() = runTest { // #10, #95
        // onCleared can't tell a real close from the activity being destroyed with the form still on the
        // back stack (both clear the ViewModel), so it deletes no picked photo: an abandoned pick is left
        // to the orphan sweep (#95). The card's own photo must never be deleted here either.
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"
        val owner = ViewModelStore()
        val viewModel = owner.keep { viewModel(CardForm("ruled", cardId = cardId(1))) }
        viewModel.state.test {
            awaitLoaded()
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.pickAndCrop(CardPhotoSide.BACK)
            cancelAndIgnoreRemainingEvents()
        }

        owner.clear()

        assertThat(photos.stored).containsExactly("front", "photo-1", "photo-2")
    }

    @Test
    fun aFormClearedWithoutClosing_keepsItsPicks_soTheRestoredFormStillSavesThem() = runTest { // #95
        // The activity destroyed with the form still on the back stack, its process alive ("Don't keep
        // activities", or a background kill): the ViewModel is cleared, but the form comes back from the
        // same saved state still naming the picks, so their files must survive.
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val owner = ViewModelStore()
        val first = owner.keep { viewModel(handle) }
        first.state.test {
            awaitLoaded()
            first.pickAndCrop(CardPhotoSide.FRONT)
            first.pickAndCrop(CardPhotoSide.BACK)
            cancelAndIgnoreRemainingEvents()
        }
        owner.clear()

        val restored = viewModel(handle)
        restored.state.test {
            val state = awaitLoaded()
            assertThat(state.frontPhoto).isEqualTo("photo-1")
            assertThat(state.backPhoto).isEqualTo("photo-2")
            restored.onNumberChange("12345674")
            restored.save()
            assertThat(expectMostRecentItem().savedCardId).isNotNull()
        }

        assertThat(photos.stored).containsExactly("photo-1", "photo-2")
        val saved = cards.cards.value.single()
        assertThat(saved.frontPhotoPath).isEqualTo("photo-1")
        assertThat(saved.backPhotoPath).isEqualTo("photo-2")
    }

    @Test
    fun aSavedForm_keepsItsPhotos_whenItCloses() = runTest { // #10
        val owner = ViewModelStore()
        val viewModel = owner.keep { viewModel(CardForm("ruled")) }
        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        owner.clear()

        assertThat(photos.stored).containsExactly("photo-1")
    }

    @Test
    fun aSaveThatEndsAfterTheFormWasCleared_isNotSavedAgainByTheRestoredForm() = runTest { // #99
        // The activity destroyed with the form on the back stack while its save runs: the form comes back from the
        // state saved when the activity stopped, which is before the save ends. The snapshot is taken before save(),
        // so nothing the form writes during or after the save reaches the restored form.
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val owner = ViewModelStore()
        val first = owner.keep { viewModel(handle) }
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        first.state.test {
            awaitLoaded()
            first.onNumberChange("12345674")
            cancelAndIgnoreRemainingEvents()
        }
        val saved = handle.snapshot()
        first.save()
        owner.clear()
        gate.complete(Unit)
        val firstCard = cards.cards.value.single()

        val restored = viewModel(saved)
        restored.state.test {
            awaitLoaded()
            restored.save()
            assertThat(expectMostRecentItem().savedCardId).isEqualTo(firstCard.id)
        }

        assertThat(cards.cards.value.map { it.id }).containsExactly(firstCard.id)
    }

    @Test
    fun aFormRestoredAfterItsCardWasSaved_savesLaterChangesToThatCard() = runTest { // #99
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val owner = ViewModelStore()
        val first = owner.keep { viewModel(handle) }
        first.state.test {
            awaitLoaded()
            first.onLabelChange("Gold card")
            first.onNumberChange("12345674")
            cancelAndIgnoreRemainingEvents()
        }
        val saved = handle.snapshot()
        first.save()
        owner.clear()

        val restored = viewModel(saved)
        restored.state.test {
            awaitLoaded()
            restored.onLabelChange("Silver card")
            restored.save()
            cancelAndIgnoreRemainingEvents()
        }

        val card = cards.cards.value.single()
        assertThat(card.label).isEqualTo("Silver card")
        assertThat(card.number).isEqualTo("12345674")
    }

    @Test
    fun twoAddForms_saveTwoCards() = runTest { // #99: the form's kept id is per form
        val forms = List(2) { viewModel(CardForm("ruled")) }

        forms.forEach { form ->
            form.state.test {
                awaitLoaded()
                form.onNumberChange("12345674")
                form.save()
                cancelAndIgnoreRemainingEvents()
            }
        }

        assertThat(cards.cards.value.map { it.id }.distinct()).hasSize(2)
    }

    @Test
    fun aFormRestoredAfterItsCardWasSaved_removingItsPhotoWithoutSaving_keepsThePhoto() = runTest { // #141
        cards.addGate = CompletableDeferred()
        val saved = snapshotWhileTheSaveRuns(CardForm("ruled"), cards.addGate!!)
        val owner = ViewModelStore()

        owner.keep { viewModel(saved) }.removePhoto(CardPhotoSide.FRONT)
        owner.clear()

        assertTheCardShowsItsFrontPhoto(cards.cards.value.single().id, "photo-1")
    }

    @Test
    fun aFormRestoredAfterItsCardWasSaved_reCroppingItsPhotoWithoutSaving_keepsThePhoto() = runTest { // #141
        cards.addGate = CompletableDeferred()
        val saved = snapshotWhileTheSaveRuns(CardForm("ruled"), cards.addGate!!)
        val owner = ViewModelStore()

        owner.keep { viewModel(saved) }.pickAndCrop(CardPhotoSide.FRONT)
        owner.clear()

        assertTheCardShowsItsFrontPhoto(cards.cards.value.single().id, "photo-1")
    }

    @Test
    fun aFormRestoredAfterItsCardWasSaved_savingItsPhotoRemoval_deletesThePhoto() = runTest { // #141
        cards.addGate = CompletableDeferred()
        val saved = snapshotWhileTheSaveRuns(CardForm("ruled"), cards.addGate!!)
        val restored = viewModel(saved)

        restored.state.test {
            awaitLoaded()
            restored.removePhoto(CardPhotoSide.FRONT)
            restored.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isNull()
        assertThat(photos.stored).doesNotContain("photo-1")
    }

    @Test
    fun anEditFormRestoredAfterItsSave_removingThePickedPhotoWithoutSaving_keepsThePhoto() = runTest { // #141
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674"))
        cards.updateGate = CompletableDeferred()
        val saved = snapshotWhileTheSaveRuns(CardForm("ruled", cardId = cardId(1)), cards.updateGate!!)
        val owner = ViewModelStore()

        owner.keep { viewModel(saved) }.removePhoto(CardPhotoSide.FRONT)
        owner.clear()

        assertTheCardShowsItsFrontPhoto(cardId(1), "photo-1")
    }

    @Test
    fun aFormRestoredAfterItsCardWasSaved_whoseOwnSaveFails_stillKeepsThePhotoOnRemoval() = runTest { // #141
        cards.addGate = CompletableDeferred()
        val saved = snapshotWhileTheSaveRuns(CardForm("ruled"), cards.addGate!!)
        cards.updateFailure = IllegalStateException("disk full")
        val owner = ViewModelStore()
        val restored = owner.keep { viewModel(saved) }

        restored.state.test {
            awaitLoaded()
            restored.save()
            restored.removePhoto(CardPhotoSide.FRONT)
            cancelAndIgnoreRemainingEvents()
        }
        owner.clear()

        assertThat(restored.state.value.saveFailed).isTrue()
        assertTheCardShowsItsFrontPhoto(cards.cards.value.single().id, "photo-1")
    }

    @Test
    fun aFailedSave_thenRemovingItsPhoto_deletesItAtOnce() = runTest { // #141: only a save that may have stored it keeps it
        cards.addFailure = IllegalStateException("disk full")
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.save()
            viewModel.removePhoto(CardPhotoSide.FRONT)
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(viewModel.state.value.saveFailed).isTrue()
        assertThat(photos.stored).isEmpty()
    }

    @Test
    fun aSaveStillRunningWhenTheFormCloses_keepsItsPhoto() = runTest { // #10, #64
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        val owner = ViewModelStore()
        val viewModel = owner.keep { viewModel(CardForm("ruled")) }
        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        owner.clear()
        gate.complete(Unit)

        assertThat(photos.stored).containsExactly("photo-1")
    }

    @Test
    fun aSaveThatFailsAfterTheFormClosed_leavesItsPickToTheSweep_notLostFromARestoredForm() = runTest { // #10, #64, #95
        // A save runs NonCancellable even after the form is cleared. It can't tell a real close from an activity
        // destroyed with the form still on the back stack, so a save that then fails deletes no pick: the restored
        // form still names it, so its file must survive, and an abandoned one is left to the orphan sweep (#95).
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        cards.addFailure = IllegalStateException("disk full")
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val owner = ViewModelStore()
        val viewModel = owner.keep { viewModel(handle) }
        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        owner.clear()
        gate.complete(Unit)

        val restored = viewModel(handle)
        restored.state.test {
            assertThat(awaitLoaded().frontPhoto).isEqualTo("photo-1")
        }
        assertThat(photos.stored).contains("photo-1")
    }

    @Test
    fun aFailedSave_keepsThePhotos_soTheFormCanTryAgain() = runTest { // #10, #49
        cards.addFailure = IllegalStateException("disk full")
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(viewModel.state.value.saveFailed).isTrue()
        assertThat(viewModel.state.value.frontPhoto).isEqualTo("photo-1")
        assertThat(photos.stored).containsExactly("photo-1")
    }

    @Test
    fun whileAPhotoIsCopiedIn_theCardCantBeSaved_norAnotherPhotoPicked() = runTest { // #10
        val gate = CompletableDeferred<Unit>()
        photos.importGate = gate
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.onPhotoPicked(CardPhotoSide.FRONT, PICKED)
            viewModel.onPhotoPicked(CardPhotoSide.BACK, PICKED) // ignored while the first is copied in
            val importing = expectMostRecentItem()
            assertThat(importing.importingPhoto).isEqualTo(CardPhotoSide.FRONT)
            assertThat(importing.canSave).isFalse()

            gate.complete(Unit)
            val cropping = expectMostRecentItem()
            assertThat(cropping.importingPhoto).isNull()
            // The copy done, the photo opens in the crop screen; it still can't be saved until it is framed.
            assertThat(cropping.cropping).isEqualTo(CardFormState.Cropping("staged-1", CardPhotoSide.FRONT))
            assertThat(cropping.canSave).isFalse()
            assertThat(cropping.backPhoto).isNull()
        }
        assertThat(photos.staged).hasSize(1)
    }

    @Test
    fun aPictureThatCantBeCopiedIn_saysSo_andTheNextPickClearsIt() = runTest { // #10
        photos.importFailure = FileNotFoundException("gone")
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onPhotoPicked(CardPhotoSide.FRONT, PICKED)
            val failed = expectMostRecentItem()
            assertThat(failed.photoFailed).isTrue()
            assertThat(failed.frontPhoto).isNull()

            photos.importFailure = null
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            val picked = expectMostRecentItem()
            assertThat(picked.photoFailed).isFalse()
            assertThat(picked.frontPhoto).isEqualTo("photo-1")
        }
    }

    @Test
    fun aPickedSvg_isNotACardPhoto_andSaysSo() = runTest { // #211: only a store's logo may be an SVG
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onPhotoPicked(CardPhotoSide.FRONT, Uri.parse("content://media/picker/0/logo.svg"))
            val failed = expectMostRecentItem()

            assertThat(failed.photoFailed).isTrue()
            assertThat(failed.cropping).isNull()
            assertThat(failed.frontPhoto).isNull()
        }
    }

    @Test
    fun aCancelledPick_changesNothing() = runTest { // #10
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onPhotoPicked(CardPhotoSide.FRONT, null)
            expectNoEvents()
        }
        assertThat(photos.staged).isEmpty()
    }

    @Test
    fun noPhotoCanBePickedOrRemoved_onceSavingHasStarted() = runTest { // #10: the saved card would lose it
        cards.addGate = CompletableDeferred()
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.save()
            viewModel.onPhotoPicked(CardPhotoSide.BACK, PICKED) // ignored once saving has started
            viewModel.removePhoto(CardPhotoSide.FRONT)
            assertThat(viewModel.state.value.frontPhoto).isEqualTo("photo-1")
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(photos.staged).hasSize(1)
        assertThat(photos.stored).containsExactly("photo-1")
    }

    @Test
    fun aPickedPhotoWhoseFileIsGone_isNotSaved() = runTest { // #10: swept while the form waited after process death
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.pickAndCrop(CardPhotoSide.BACK)
            photos.stored -= "photo-1"
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isNull()
        assertThat(cards.cards.value.single().backPhotoPath).isEqualTo("photo-2")
    }

    @Test
    fun anEditWhosePickedPhotoIsGone_keepsTheCardsOwnPhoto() = runTest { // #10 review: not delete it
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            photos.stored -= "photo-1"
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isEqualTo("front")
    }

    @Test
    fun aNewCardWithAFrontPhoto_startsNotShowingItOnTheList_andIsSavedSo() = runTest { // #184; a guard, paired with the next
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            assertThat(viewModel.state.value.showPhotoOnList).isFalse()
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().showPhotoOnList).isFalse()
    }

    @Test
    fun turningOnShowPhotoOnMyCards_savesItWithTheNewCard() = runTest { // #184
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.onShowPhotoOnListChange(true)
            assertThat(viewModel.state.value.showPhotoOnList).isTrue()
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().showPhotoOnList).isTrue()
    }

    @Test
    fun editingACard_startsWithItsShowPhotoSetting_andTurningItOffSavesThat() = runTest { // #184
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", showPhotoOnList = true))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            assertThat(awaitLoaded().showPhotoOnList).isTrue()
            viewModel.onShowPhotoOnListChange(false)
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().showPhotoOnList).isFalse()
    }

    @Test
    fun editingACard_keepsItsShowPhotoSetting_whenOtherFieldsChange() = runTest { // #184
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", showPhotoOnList = true))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onLabelChange("Gold")
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().showPhotoOnList).isTrue()
    }

    @Test
    fun showPhotoOnMyCards_isRestoredAfterProcessDeath() = runTest { // #184
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val first = viewModel(handle)
        first.state.test {
            awaitLoaded()
            first.pickAndCrop(CardPhotoSide.FRONT)
            first.onShowPhotoOnListChange(true)
            cancelAndIgnoreRemainingEvents()
        }

        val restored = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
        viewModel(restored).state.test {
            assertThat(awaitLoaded().showPhotoOnList).isTrue()
        }
    }

    @Test
    fun removingTheFrontPhoto_turnsShowPhotoOnMyCardsOff_soANewPhotoStartsOff() = runTest { // #184, the user's call
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", showPhotoOnList = true))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.removePhoto(CardPhotoSide.FRONT)
            assertThat(expectMostRecentItem().showPhotoOnList).isFalse()
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            assertThat(viewModel.state.value.frontPhoto).isEqualTo("photo-1")
            assertThat(viewModel.state.value.showPhotoOnList).isFalse()
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().showPhotoOnList).isFalse()
    }

    @Test
    fun removingTheBackPhoto_keepsShowPhotoOnMyCards() = runTest { // #184: only the front photo is the tile
        cards.cards.value = listOf(
            aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", backPhotoPath = "back", showPhotoOnList = true),
        )
        photos.stored += setOf("front", "back")
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.removePhoto(CardPhotoSide.BACK)
            assertThat(expectMostRecentItem().showPhotoOnList).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aSweptFrontPick_isSavedNotShowingAPhotoOnTheList() = runTest { // #184: no photo, so the setting is off
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.onShowPhotoOnListChange(true)
            photos.stored -= "photo-1"
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isNull()
        assertThat(cards.cards.value.single().showPhotoOnList).isFalse()
    }

    @Test
    fun anEditWhoseSweptFrontPickFallsBackToTheCardsPhoto_keepsThatPhotosSetting() = runTest { // review of #184
        // The user replaced the photo and showed the new one; the pick was swept, so the card's own photo stays, and
        // its setting with it: the user never chose to show that photo.
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.onShowPhotoOnListChange(true)
            photos.stored -= "photo-1"
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isEqualTo("front")
        assertThat(cards.cards.value.single().showPhotoOnList).isFalse()
    }

    @Test
    fun turningOnShowPhotoOnWidget_savesItWithTheNewCard_andLeavesMyCardsOff() = runTest { // #185: two separate switches
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            assertThat(viewModel.state.value.showPhotoOnWidget).isFalse()
            viewModel.onShowPhotoOnWidgetChange(true)
            assertThat(viewModel.state.value.showPhotoOnWidget).isTrue()
            assertThat(viewModel.state.value.showPhotoOnList).isFalse()
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().showPhotoOnWidget).isTrue()
        assertThat(cards.cards.value.single().showPhotoOnList).isFalse()
    }

    @Test
    fun editingACard_startsWithItsWidgetSetting_andTurningItOffKeepsMyCards() = runTest { // #185
        cards.cards.value = listOf(
            aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", showPhotoOnList = true, showPhotoOnWidget = true),
        )
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            assertThat(awaitLoaded().showPhotoOnWidget).isTrue()
            viewModel.onShowPhotoOnWidgetChange(false)
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().showPhotoOnWidget).isFalse()
        assertThat(cards.cards.value.single().showPhotoOnList).isTrue()
    }

    @Test
    fun editingACard_keepsItsWidgetSetting_whenOtherFieldsChange() = runTest { // #185
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", showPhotoOnWidget = true))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onLabelChange("Gold")
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().showPhotoOnWidget).isTrue()
    }

    @Test
    fun showPhotoOnWidget_isRestoredAfterProcessDeath() = runTest { // #185
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val first = viewModel(handle)
        first.state.test {
            awaitLoaded()
            first.pickAndCrop(CardPhotoSide.FRONT)
            first.onShowPhotoOnWidgetChange(true)
            cancelAndIgnoreRemainingEvents()
        }

        val restored = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
        viewModel(restored).state.test {
            assertThat(awaitLoaded().showPhotoOnWidget).isTrue()
        }
    }

    @Test
    fun removingTheFrontPhoto_turnsShowPhotoOnWidgetOff_soANewPhotoStartsOff() = runTest { // #185, as on My cards
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", showPhotoOnWidget = true))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.removePhoto(CardPhotoSide.FRONT)
            assertThat(expectMostRecentItem().showPhotoOnWidget).isFalse()
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            assertThat(viewModel.state.value.frontPhoto).isEqualTo("photo-1")
            assertThat(viewModel.state.value.showPhotoOnWidget).isFalse()
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().showPhotoOnWidget).isFalse()
    }

    @Test
    fun aSweptFrontPick_isSavedNotShowingAPhotoOnTheWidget() = runTest { // #185: no photo, so the setting is off
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.onShowPhotoOnWidgetChange(true)
            photos.stored -= "photo-1"
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isNull()
        assertThat(cards.cards.value.single().showPhotoOnWidget).isFalse()
    }

    @Test
    fun anEditWhoseSweptFrontPickFallsBackToTheCardsPhoto_keepsThatPhotosWidgetSetting() = runTest { // #185
        // The card's photo is on the widget; the user replaced it and turned the switch off for the new one. The pick
        // was swept, so the card's own photo stays, and its own setting with it.
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", showPhotoOnWidget = true))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.pickAndCrop(CardPhotoSide.FRONT)
            viewModel.onShowPhotoOnWidgetChange(false)
            photos.stored -= "photo-1"
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(cards.cards.value.single().frontPhotoPath).isEqualTo("front")
        assertThat(cards.cards.value.single().showPhotoOnWidget).isTrue()
    }

    @Test
    fun aPickedPhoto_isRestoredAfterProcessDeath() = runTest { // #10
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val first = viewModel(handle)
        first.state.test {
            awaitLoaded()
            first.pickAndCrop(CardPhotoSide.BACK)
            cancelAndIgnoreRemainingEvents()
        }

        viewModel(handle).state.test {
            assertThat(awaitLoaded().backPhoto).isEqualTo("photo-1")
        }
    }

    @Test
    fun aPhotoStagedForTheCropScreen_isRestoredAfterProcessDeath() = runTest { // #10: the staged file is on disk, as a capture is
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val first = viewModel(handle)
        first.state.test {
            awaitLoaded()
            first.onPhotoPicked(CardPhotoSide.BACK, PICKED) // staged, crop screen open, not yet framed
            cancelAndIgnoreRemainingEvents()
        }

        val restored = viewModel(handle)
        restored.state.test {
            assertThat(awaitLoaded().cropping).isEqualTo(CardFormState.Cropping("staged-1", CardPhotoSide.BACK))
            restored.confirmCrop(PhotoCrop.WHOLE)
            assertThat(expectMostRecentItem().backPhoto).isEqualTo("photo-1")
        }
        assertThat(photos.stored).containsExactly("photo-1") // the staged file framed and stored
    }

    @Test
    fun cancellingTheCropScreen_dropsTheStagedPhoto_andAddsNone() = runTest { // #10
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onPhotoPicked(CardPhotoSide.FRONT, PICKED)
            assertThat(viewModel.state.value.cropping).isEqualTo(CardFormState.Cropping("staged-1", CardPhotoSide.FRONT))

            viewModel.cancelCrop()
            assertThat(viewModel.state.value.cropping).isNull()
            assertThat(viewModel.state.value.frontPhoto).isNull()
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(photos.stored).isEmpty() // the staged file is dropped
    }

    @Test
    fun aPhotoTaken_opensTheCropScreen_andIsStoredFramed_itsCaptureTheStagedSource() = runTest { // #10
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            val target = viewModel.startCapture(CardPhotoSide.FRONT)
            viewModel.onPhotoTaken(taken = true)
            // The capture file the camera app wrote is the crop screen's staged source.
            assertThat(expectMostRecentItem().cropping).isEqualTo(CardFormState.Cropping(photos.captures.single().name, CardPhotoSide.FRONT))
            viewModel.confirmCrop(PhotoCrop.WHOLE)
            assertThat(expectMostRecentItem().frontPhoto).isEqualTo("photo-1")
            assertThat(target).isEqualTo(photos.captures.single().uri)
        }

        assertThat(photos.cropped).containsExactly(photos.captures.single().name to PhotoCrop.WHOLE)
        assertThat(photos.stored).containsExactly("photo-1")
    }

    @Test
    fun aCameraThatTookNoPhoto_deletesItsCapture_andKeepsThePhoto() = runTest { // #10: Back in the camera app
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.startCapture(CardPhotoSide.FRONT)
            viewModel.onPhotoTaken(taken = false)
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(viewModel.state.value.frontPhoto).isEqualTo("front")
        assertThat(viewModel.state.value.cropping).isNull()
        assertThat(photos.cropped).isEmpty()
        assertThat(photos.stored).containsExactly("front")
    }

    @Test
    fun aPhotoTakenThatCantBeStored_saysSo_andItsCaptureIsDeleted() = runTest { // #10
        photos.cropFailure = FileNotFoundException("the camera app wrote nothing")
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.startCapture(CardPhotoSide.BACK)
            viewModel.onPhotoTaken(taken = true)
            viewModel.confirmCrop(PhotoCrop.WHOLE)
            val state = expectMostRecentItem()
            assertThat(state.photoFailed).isTrue()
            assertThat(state.backPhoto).isNull()
        }

        assertThat(photos.stored).isEmpty()
    }

    @Test
    fun aPhotoTaken_opensTheCropScreen_afterProcessDeathWhileTheCameraWasOpen() = runTest { // #10: the camera app is in front
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val first = viewModel(handle)
        first.state.test {
            awaitLoaded()
            first.startCapture(CardPhotoSide.BACK)
            cancelAndIgnoreRemainingEvents()
        }

        val restored = viewModel(handle)
        restored.state.test {
            awaitLoaded()
            restored.onPhotoTaken(taken = true)
            restored.confirmCrop(PhotoCrop.WHOLE)
            assertThat(expectMostRecentItem().backPhoto).isEqualTo("photo-1")
        }

        assertThat(photos.stored).containsExactly("photo-1")
    }

    @Test
    fun noCaptureStarts_whileAPhotoIsCopiedIn_whileItIsCropped_orOnceSavingHasStarted() = runTest { // #10
        val gate = CompletableDeferred<Unit>()
        photos.importGate = gate
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            viewModel.onPhotoPicked(CardPhotoSide.FRONT, PICKED)
            assertThat(viewModel.startCapture(CardPhotoSide.BACK)).isNull() // while the pick is copied in
            gate.complete(Unit)
            assertThat(viewModel.startCapture(CardPhotoSide.BACK)).isNull() // while the crop screen is open
            viewModel.confirmCrop(PhotoCrop.WHOLE)
            viewModel.save()
            assertThat(viewModel.startCapture(CardPhotoSide.BACK)).isNull() // once saving has started
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(photos.captures).isEmpty()
    }

    @Test
    fun aPhotoTaken_opensTheCropScreen_whenTheFormWasClearedBehindTheCameraApp() = runTest { // #10 review
        // The activity destroyed while the camera app is in front, its process alive ("Don't keep activities"):
        // the form's ViewModel is cleared, but the form comes back from its saved state.
        val handle = SavedStateHandle(route = CardForm("ruled"))
        val owner = ViewModelStore()
        val first = owner.keep { viewModel(handle) }
        first.state.test {
            awaitLoaded()
            first.startCapture(CardPhotoSide.FRONT)
            cancelAndIgnoreRemainingEvents()
        }
        owner.clear()

        val restored = viewModel(handle)
        restored.state.test {
            awaitLoaded()
            restored.onPhotoTaken(taken = true)
            restored.confirmCrop(PhotoCrop.WHOLE)
            assertThat(expectMostRecentItem().frontPhoto).isEqualTo("photo-1")
        }

        assertThat(photos.cropped).containsExactly(photos.captures.single().name to PhotoCrop.WHOLE)
    }

    @Test
    fun addingACard_isNotEditing() = runTest {
        viewModel(CardForm("ruled")).state.test {
            assertThat(awaitLoaded().editing).isFalse()
        }
    }

    @Test
    fun aPassesLabel_isTheNewCardsLabel_andIsSaved() = runTest { // #22 slice 2
        val viewModel = viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.QR_CODE, passLabel = "Rewards"))

        viewModel.state.test {
            assertThat(awaitLoaded().label).isEqualTo("Rewards")
            assertThat(viewModel.label).isEqualTo("Rewards")
            viewModel.save()

            assertThat(cards.cards.value.single().label).isEqualTo("Rewards")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aPassesLabel_isKept_whenTheStoreIsSwitched_andAfterProcessDeath() = runTest { // #22 slice 2
        val handle = SavedStateHandle(route = CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.QR_CODE, passLabel = "Rewards"))
        val viewModel = viewModel(handle)

        viewModel.state.test {
            awaitLoaded()
            viewModel.switchStore("plain")
            assertThat(expectMostRecentItem().label).isEqualTo("Rewards")
        }
        val restored = viewModel(handle.snapshot())

        restored.state.test { assertThat(awaitLoaded().label).isEqualTo("Rewards") }
    }

    @Test
    fun anUntouchedPassLabel_isNoChange_butAnEditIs() = runTest { // #22 slice 2, #209
        val viewModel = viewModel(CardForm("ruled", passLabel = "Rewards"))

        viewModel.state.test {
            assertThat(awaitLoaded().hasChanges).isFalse()
            viewModel.onLabelChange("Rewards plus")
            assertThat(expectMostRecentItem().hasChanges).isTrue()
            viewModel.onLabelChange(" Rewards ")
            assertThat(expectMostRecentItem().hasChanges).isFalse()
        }
    }

    @Test
    fun aSharedTypedNumber_opensTheFormWithItInItsType_andIsSavedAsTyped() = runTest { // #25
        val viewModel = viewModel(CardForm("ruled", sharedNumber = "12345674", sharedFormat = BarcodeFormat.CODE_128))

        viewModel.state.test {
            val loaded = awaitLoaded()
            assertThat(loaded.number).isEqualTo("12345674")
            assertThat(viewModel.number).isEqualTo("12345674")
            assertThat(loaded.scannedFormat).isNull()
            assertThat(loaded.barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
            assertThat(loaded.check).isEqualTo(NumberCheck.Valid)
            assertThat(loaded.shownAs).isEqualTo("1234 5674")
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved.number).isEqualTo("12345674")
            assertThat(saved.scannedFormat).isNull()
            assertThat(saved.barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aSharedTypedNumber_inAnotherTypeThanTheRules_keepsThatType_withTheRuleOff() = runTest { // #25, #187
        val viewModel = viewModel(CardForm("ruled", sharedNumber = "ABC-1", sharedFormat = BarcodeFormat.QR_CODE))

        viewModel.state.test {
            val loaded = awaitLoaded()
            assertThat(loaded.barcodeFormat).isEqualTo(BarcodeFormat.QR_CODE)
            assertThat(loaded.check).isEqualTo(NumberCheck.Valid)
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved.number).isEqualTo("ABC-1")
            assertThat(saved.barcodeFormat).isEqualTo(BarcodeFormat.QR_CODE)
            assertThat(saved.barcodeContent).isEqualTo("ABC-1")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anUntouchedSharedNumberAndType_areNoChange_butAnEditIs() = runTest { // #25, #209
        val viewModel = viewModel(CardForm("ruled", sharedNumber = "12345674", sharedFormat = BarcodeFormat.QR_CODE))

        viewModel.state.test {
            assertThat(awaitLoaded().hasChanges).isFalse()
            viewModel.onNumberChange("12345675")
            assertThat(expectMostRecentItem().hasChanges).isTrue()
            viewModel.onNumberChange("12345674")
            viewModel.onBarcodeFormatChange(BarcodeFormat.CODE_128)
            assertThat(expectMostRecentItem().hasChanges).isTrue()
            viewModel.onBarcodeFormatChange(BarcodeFormat.QR_CODE)
            assertThat(expectMostRecentItem().hasChanges).isFalse()
        }
    }

    @Test
    fun aSharedCardsNewStore_isShownWithItsRule_andNotSavedBeforeTheCard() = runTest { // #349
        val before = stores.stores.value

        viewModel(MY_GYMS_CARD).state.test {
            val loaded = awaitLoaded()
            assertThat(loaded.store?.name).isEqualTo("My Gym")
            assertThat(loaded.check).isEqualTo(NumberCheck.Valid) // the rule's 4 digits
            assertThat(loaded.storeGone).isFalse()
            assertThat(loaded.hasChanges).isFalse()
            assertThat(loaded.canSave).isTrue()
            assertThat(stores.stores.value).isEqualTo(before)
        }
    }

    @Test
    fun savingASharedCard_makesItsCustomStore_underTheSendersId() = runTest { // #349
        val before = stores.stores.value

        viewModel(MY_GYMS_CARD).savedOnce()

        assertThat(stores.stores.value - before.toSet()).containsExactly(myGym)
        val card = cards.cards.value.single()
        assertThat(card.store.id).isEqualTo(MY_GYM)
        assertThat(card.barcodeContent).isEqualTo("991234") // worked out by hand: the prefix, then the number
    }

    @Test
    fun savingASharedCard_makesItsCatalogueStoreACustomOne_underTheRoutesId_notItsSlug() = runTest { // #349
        val before = stores.stores.value
        val id = "fea4fd44-bd36-3db7-bf30-4b555da30ea3"
        val route = CardForm(
            id, sharedNumber = "1234", sharedFormat = BarcodeFormat.CODE_128,
            sharedStore = """{"id":"hu-example","custom":false,"name":"Example","color":"#112233","format":"EAN_13"}""",
        )

        viewModel(route).savedOnce()

        assertThat(stores.stores.value - before.toSet()).containsExactly(
            aStore(
                id = id, name = "Example", color = "#112233", logo = null, countryCodes = emptyList(),
                defaultBarcodeFormat = BarcodeFormat.EAN_13, cardNumberRule = null, isCustom = true, updatedAt = NOW,
            ),
        )
        assertThat(cards.cards.value.single().store.id).isEqualTo(id)
    }

    @Test
    fun twoSharedCardsOfTheSameNewStore_savedTogether_makeItOnce() = runTest { // #349
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        val first = viewModel(MY_GYMS_CARD)
        val second = viewModel(MY_GYMS_CARD.copy(sharedNumber = "5678"))
        first.save()
        second.save()
        assertThat(first.state.value.saving).isTrue()
        assertThat(second.state.value.saving).isTrue()

        gate.complete(Unit)

        assertThat(first.state.first { it.savedCardId != null }.saveFailed).isFalse()
        assertThat(second.state.first { it.savedCardId != null }.saveFailed).isFalse()
        assertThat(stores.stores.value.filter { it.id == MY_GYM }).containsExactly(myGym)
        assertThat(cards.cards.value.map { it.number }).containsExactly("1234", "5678")
    }

    @Test
    fun aFailedSaveOfASharedCard_leavesNoStore_andCanBeTriedAgain() = runTest { // #349
        val before = stores.stores.value
        cards.addFailure = IllegalStateException("disk full")
        val viewModel = viewModel(MY_GYMS_CARD)

        viewModel.save()

        assertThat(viewModel.state.first { it.saveFailed }.store?.name).isEqualTo("My Gym")
        assertThat(stores.stores.value).isEqualTo(before)

        cards.addFailure = null
        viewModel.savedOnce()

        assertThat(stores.stores.value - before.toSet()).containsExactly(myGym)
    }

    @Test
    fun aSharedCardSavedUnderAnotherStore_makesNoStore() = runTest { // #349
        val before = stores.stores.value
        val viewModel = viewModel(MY_GYMS_CARD)

        viewModel.switchStore("plain")
        viewModel.savedOnce()

        assertThat(cards.cards.value.single().store).isEqualTo(plainStore)
        assertThat(stores.stores.value).isEqualTo(before)
    }

    @Test
    fun aStoreMadeMeanwhileUnderASharedStoresId_isUsedAsItIs() = runTest { // #349: another link to it was saved
        val viewModel = viewModel(MY_GYMS_CARD)
        val here = myGym.copy(name = "Gym, renamed here")
        stores.stores.value += here

        assertThat(viewModel.state.value.store).isEqualTo(here)
        viewModel.savedOnce()

        assertThat(stores.stores.value.filter { it.id == MY_GYM }).containsExactly(here)
        assertThat(cards.cards.value.single().store).isEqualTo(here)
    }

    @Test
    fun aSharedCardsFormRestored_stillHasItsNewStore() = runTest { // #349
        val handle = SavedStateHandle(route = MY_GYMS_CARD)
        viewModel(handle).onLabelChange("Mine")

        val restored = viewModel(handle.snapshot())
        restored.savedOnce()

        assertThat(cards.cards.value.single().label).isEqualTo("Mine")
        assertThat(stores.stores.value.filter { it.id == MY_GYM }).containsExactly(myGym)
    }

    @Test
    fun aRestoredFormWhoseCardWasSavedElsewhere_switchedBackToTheSharedStore_makesItWithTheEdit() = runTest { // #349, #99
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        val handle = SavedStateHandle(route = MY_GYMS_CARD)
        val form = viewModel(handle)
        form.switchStore("plain")
        form.save()
        val saved = handle.snapshot()
        gate.complete(Unit)
        assertThat(cards.cards.value.single().store).isEqualTo(plainStore)

        val restored = viewModel(saved)
        restored.switchStore(MY_GYM)
        restored.savedOnce()

        assertThat(stores.stores.value.filter { it.id == MY_GYM }).containsExactly(myGym)
        assertThat(cards.cards.value.single().store.id).isEqualTo(MY_GYM)
    }

    private suspend fun CardFormViewModel.savedOnce() {
        save()
        assertThat(state.value.savedCardId).isNotNull()
    }

    @Test
    fun anUntouchedForm_hasNoChanges() = runTest { // #209
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"

        for (route in listOf(
            CardForm("ruled"),
            CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.QR_CODE),
            CardForm("ruled", cardId = cardId(1)),
        )) {
            viewModel(route).state.test { assertThat(awaitLoaded().hasChanges).isFalse() }
        }
    }

    @Test
    fun everyValueTheFormSaves_isAChange_whenItDiffersFromTheEditedCard() = runTest { // #209
        cards.cards.value = listOf(
            aLoyaltyCard(id = cardId(1), store = store, number = "12345674", label = "Gold", note = "PIN", frontPhotoPath = "front"),
            aLoyaltyCard(id = cardId(2), store = store, number = "12345674", scannedFormat = BarcodeFormat.QR_CODE),
        )
        photos.stored += "front"
        val edits: List<Pair<String, CardFormViewModel.() -> Unit>> = listOf(
            "label" to { onLabelChange("Silver") },
            "note" to { onNoteChange("No PIN") },
            "number" to { onNumberChange("12345682") },
            "store" to { switchStore("plain") },
            "front photo replaced" to { pickAndCrop(CardPhotoSide.FRONT) },
            "front photo removed" to { removePhoto(CardPhotoSide.FRONT) },
            "back photo added" to { pickAndCrop(CardPhotoSide.BACK) },
            "shown on My cards" to { onShowPhotoOnListChange(true) },
            "shown on the widget" to { onShowPhotoOnWidgetChange(true) },
        )

        for ((what, edit) in edits) {
            viewModel(CardForm("ruled", cardId = cardId(1))).run {
                state.test {
                    awaitLoaded()
                    edit()
                    assertWithMessage(what).that(state.value.hasChanges).isTrue()
                    cancelAndIgnoreRemainingEvents()
                }
            }
        }
        viewModel(CardForm("ruled", cardId = cardId(2))).run { // the barcode type: the scan's goes with it
            state.test {
                awaitLoaded()
                typeNumberInstead()
                onNumberChange("12345674")
                assertWithMessage("scan typed instead").that(state.value.hasChanges).isTrue()
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun aValueChangedAndChangedBack_orOnlyPaddedWithSpaces_isNoChange() = runTest { // #209
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", label = "Gold"))
        val form = viewModel(CardForm("ruled", cardId = cardId(1)))

        form.state.test {
            awaitLoaded()
            form.onLabelChange("Silver")
            form.onLabelChange("Gold ")
            form.onNumberChange("1234567")
            form.onNumberChange("12345674")
            form.switchStore("plain")
            form.switchStore("ruled")
            form.onNoteChange("  ")
            form.pickAndCrop(CardPhotoSide.BACK)
            form.removePhoto(CardPhotoSide.BACK)

            assertThat(form.state.value.hasChanges).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun addingACard_anythingTypedIsAChange_butTheRoutedScanIsNot() = runTest { // #209
        val scanned = viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.QR_CODE))
        val typed = viewModel(CardForm("ruled"))

        scanned.state.test {
            awaitLoaded()
            assertThat(scanned.state.value.hasChanges).isFalse()
            scanned.onLabelChange("Gold")
            assertThat(scanned.state.value.hasChanges).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
        typed.state.test {
            awaitLoaded()
            typed.onNumberChange("1")
            assertThat(typed.state.value.hasChanges).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aChange_isStillAChange_afterProcessDeath_andARevertedOneIsNot() = runTest { // #209
        val changed = SavedStateHandle(route = CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.QR_CODE))
        val reverted = SavedStateHandle(route = CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.QR_CODE))
        viewModel(changed).onLabelChange("Gold")
        viewModel(reverted).run {
            onLabelChange("Gold")
            onLabelChange("")
        }

        viewModel(changed.snapshot()).state.test { assertThat(awaitLoaded().hasChanges).isTrue() }
        viewModel(reverted.snapshot()).state.test { assertThat(awaitLoaded().hasChanges).isFalse() }
    }

    @Test
    fun onceSavingHasStarted_theFormHasNoChangesToAskAbout() = runTest { // #209: Back during a save leaves (#64)
        cards.addGate = CompletableDeferred()
        val form = viewModel(CardForm("ruled"))

        form.state.test {
            awaitLoaded()
            form.onNumberChange("12345674")
            form.save()

            assertThat(form.state.value.saving).isTrue()
            assertThat(form.state.value.hasChanges).isFalse()
            cards.addGate!!.complete(Unit)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun discarding_deletesThePhotosPickedInTheForm_butNotTheCardsOwn() = runTest { // #209
        cards.cards.value = listOf(
            aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", backPhotoPath = "back")
        )
        photos.stored += setOf("front", "back")
        val form = viewModel(CardForm("ruled", cardId = cardId(1)))

        form.state.test {
            awaitLoaded()
            form.pickAndCrop(CardPhotoSide.FRONT)
            form.removePhoto(CardPhotoSide.BACK)
            assertThat(photos.stored).contains("photo-1")

            form.discard()

            assertThat(photos.stored).containsExactly("front", "back")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun discarding_aFormRestoredWhileItsSaveRan_keepsThePhotoThatSaveWasHanded() = runTest { // #209, as #141
        cards.addGate = CompletableDeferred()
        val saved = snapshotWhileTheSaveRuns(CardForm("ruled"), cards.addGate!!)
        val restored = viewModel(saved)

        restored.state.test {
            awaitLoaded()
            restored.discard()

            assertThat(photos.stored).contains("photo-1")
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** Picks a photo and frames it in the crop screen (#10). Synchronous under the unconfined test dispatcher. */
    private fun CardFormViewModel.pickAndCrop(side: CardPhotoSide, picture: Uri = PICKED, crop: PhotoCrop = PhotoCrop.WHOLE) {
        onPhotoPicked(side, picture)
        confirmCrop(crop)
    }

    // The type each card is saved in (#187). qrStore's rule is QR, its default Code 128; plainStore has no rule, default QR.

    @Test
    fun aNewTypedCard_startsAtItsStoresRuleType_andIsSavedInIt() = runTest { // #187
        val viewModel = viewModel(CardForm("qr"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345674")
            assertThat(expectMostRecentItem().barcodeFormat).isEqualTo(BarcodeFormat.QR_CODE)

            viewModel.save()
            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.QR_CODE)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aNewTypedCard_ofAStoreWithoutARule_isSavedInTheStoresDefault() = runTest { // #187
        val viewModel = viewModel(CardForm("plain"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("ABC-1")
            viewModel.save()

            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.QR_CODE)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingATypedCard_keepsTheTypeItWasSavedWith_notItsStoresDefault() = runTest { // #187
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = plainStore, number = "ABC-1", barcodeFormat = BarcodeFormat.CODE_39))
        val viewModel = viewModel(CardForm("plain", cardId = cardId(1)))

        viewModel.state.test {
            assertThat(awaitLoaded().barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)
            viewModel.onNumberChange("ABC-2")
            viewModel.save()

            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aTypedCardInAnotherTypeThanItsStoresRule_isCheckedAsTyped_notByTheRule() = runTest { // #187
        // The rule wants 8 digits; in EAN-13 the number is checked as an EAN-13 instead.
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "5901234123457", barcodeFormat = BarcodeFormat.EAN_13))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            assertThat(awaitLoaded().check).isEqualTo(NumberCheck.Valid)
            viewModel.onNumberChange("5901234123458") // wrong EAN-13 check digit

            assertThat(expectMostRecentItem().check).isEqualTo(NumberCheck.DoesNotFitFormat(BarcodeFormat.EAN_13))
        }
    }

    @Test
    fun theNumberField_asksForDigits_onlyWhileTheStoresDigitsRuleApplies() = runTest { // #187
        viewModel(CardForm("ruled")).state.test {
            assertThat(awaitLoaded().numberDigitsOnly).isTrue()
        }
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "AB12", barcodeFormat = BarcodeFormat.QR_CODE))
        viewModel(CardForm("ruled", cardId = cardId(1))).state.test {
            assertThat(awaitLoaded().numberDigitsOnly).isFalse()
        }
    }

    @Test
    fun editingAScansNumber_startsAtTheScansType_whenTheSelectorOffersIt() = runTest { // #187
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = qrStore, number = "5901234123457", scannedFormat = BarcodeFormat.EAN_13))
        val viewModel = viewModel(CardForm("qr", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("5901234123464")
            assertThat(expectMostRecentItem().barcodeFormat).isEqualTo(BarcodeFormat.EAN_13)

            viewModel.save()
            val saved = cards.cards.value.single()
            assertThat(saved.scannedFormat).isNull()
            assertThat(saved.barcodeFormat).isEqualTo(BarcodeFormat.EAN_13)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingANewScansNumber_startsAtTheScansType_whenTheSelectorOffersIt() = runTest { // #187
        val viewModel = viewModel(CardForm("qr", scannedContent = "5901234123457", scannedFormat = BarcodeFormat.EAN_13))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("5901234123464")
            viewModel.save()

            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.EAN_13)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingAGs1ScansNumber_startsAtTheStoresStartingType() = runTest { // #187: the selector offers no GS1 type
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = qrStore, number = "12345674", scannedFormat = BarcodeFormat.GS1_128))
        val viewModel = viewModel(CardForm("qr", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("12345682")
            viewModel.save()

            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.QR_CODE)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aScan_isSavedInItsScannedFormat_alsoAfterASwitchToAnotherStore() = runTest { // #187
        val viewModel = viewModel(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_39))

        viewModel.state.test {
            awaitLoaded()
            viewModel.switchStore("qr")
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved.scannedFormat).isEqualTo(BarcodeFormat.CODE_39)
            assertThat(saved.barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun movingATypedCardToAnotherStore_keepsItsType() = runTest { // #187, the owner's choice
        // eanStore has no rule and starts at EAN-13: in that type "12345674" wouldn't fit, in Code 128 it does.
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", barcodeFormat = BarcodeFormat.CODE_128))
        val viewModel = viewModel(CardForm("ruled", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.switchStore("ean")
            val state = expectMostRecentItem()
            assertThat(state.barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
            assertThat(state.check).isEqualTo(NumberCheck.Valid)

            viewModel.save()
            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aTypedNumber_offersEveryCustomStoreType_plusItsStoresGs1RuleType_butAnUntouchedScanNone() = runTest { // #187
        viewModel(CardForm("gs1")).state.test {
            assertThat(awaitLoaded().barcodeFormatChoices).containsExactly(
                BarcodeFormat.AZTEC, BarcodeFormat.CODABAR, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93,
                BarcodeFormat.CODE_128, BarcodeFormat.DATA_MATRIX, BarcodeFormat.EAN_8, BarcodeFormat.EAN_13,
                BarcodeFormat.ITF, BarcodeFormat.PDF_417, BarcodeFormat.QR_CODE, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
                BarcodeFormat.GS1_128,
            ).inOrder()
        }
        viewModel(CardForm("gs1", scannedContent = "12345674", scannedFormat = BarcodeFormat.GS1_128)).state.test {
            assertThat(awaitLoaded().barcodeFormatChoices).isEmpty()
        }
    }

    @Test
    fun aTypedNumber_ofAStoreWhoseTypeIsAmongThem_offersTheCustomStoreTypesOnly() = runTest { // #187
        viewModel(CardForm("plain")).state.test {
            assertThat(awaitLoaded().barcodeFormatChoices).containsExactly(
                BarcodeFormat.AZTEC, BarcodeFormat.CODABAR, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93,
                BarcodeFormat.CODE_128, BarcodeFormat.DATA_MATRIX, BarcodeFormat.EAN_8, BarcodeFormat.EAN_13,
                BarcodeFormat.ITF, BarcodeFormat.PDF_417, BarcodeFormat.QR_CODE, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
            ).inOrder()
        }
    }

    @Test
    fun aPickedType_isSavedWithTheCard_andTurnsTheStoresRuleOff() = runTest { // #187
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("AB12") // the rule wants 8 digits
            assertThat(expectMostRecentItem().check).isInstanceOf(NumberCheck.Invalid::class.java)
            viewModel.onBarcodeFormatChange(BarcodeFormat.QR_CODE)
            val state = expectMostRecentItem()
            assertThat(state.barcodeFormat).isEqualTo(BarcodeFormat.QR_CODE)
            assertThat(state.check).isEqualTo(NumberCheck.Valid)

            viewModel.save()
            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.QR_CODE)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun pickingTheRulesTypeAgain_turnsTheRuleBackOn() = runTest { // #187
        val viewModel = viewModel(CardForm("ruled"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("AB12")
            viewModel.onBarcodeFormatChange(BarcodeFormat.QR_CODE)
            viewModel.onBarcodeFormatChange(BarcodeFormat.CODE_128)

            val state = expectMostRecentItem()
            assertThat(state.barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
            assertThat(state.check).isInstanceOf(NumberCheck.Invalid::class.java)
            assertThat(state.numberDigitsOnly).isTrue()
        }
    }

    @Test
    fun aPickOnAnUntouchedScan_isIgnored_alsoOnceItsNumberIsEdited() = runTest { // #187: a scan has no selector
        val viewModel = viewModel(CardForm("plain", scannedContent = "ABC-1", scannedFormat = BarcodeFormat.CODE_39))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onBarcodeFormatChange(BarcodeFormat.EAN_13)
            viewModel.onNumberChange("ABC-2")
            viewModel.save()

            // The edited scan starts at its own type, which plainStore offers, not at the pick made on the scan.
            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingAScansNumber_thenPickingAType_savesThatType() = runTest { // #187
        val viewModel = viewModel(CardForm("plain", scannedContent = "ABC-1", scannedFormat = BarcodeFormat.CODE_39))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("ABC-2")
            assertThat(expectMostRecentItem().barcodeFormatChoices).contains(BarcodeFormat.CODE_93)
            viewModel.onBarcodeFormatChange(BarcodeFormat.CODE_93)
            viewModel.save()

            val saved = cards.cards.value.single()
            assertThat(saved.scannedFormat).isNull()
            assertThat(saved.barcodeFormat).isEqualTo(BarcodeFormat.CODE_93)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingACardInATypeItsStoreDoesntOffer_listsThatTypeAmongTheChoices() = runTest { // #187, the owner's choice
        // Moved here from a store whose rule is GS1-128 (the card keeps its type); plainStore offers no GS1 type.
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = plainStore, number = "12345674", barcodeFormat = BarcodeFormat.GS1_128))

        viewModel(CardForm("plain", cardId = cardId(1))).state.test {
            val state = awaitLoaded()
            assertThat(state.barcodeFormat).isEqualTo(BarcodeFormat.GS1_128)
            assertThat(state.barcodeFormatChoices).containsExactly(
                BarcodeFormat.AZTEC, BarcodeFormat.CODABAR, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93,
                BarcodeFormat.CODE_128, BarcodeFormat.DATA_MATRIX, BarcodeFormat.EAN_8, BarcodeFormat.EAN_13,
                BarcodeFormat.ITF, BarcodeFormat.PDF_417, BarcodeFormat.QR_CODE, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
                BarcodeFormat.GS1_128,
            ).inOrder()
        }
    }

    @Test
    fun aPickedType_isKeptAfterASwitchToAnotherStore() = runTest { // #187, as an edited card's own type
        val viewModel = viewModel(CardForm("plain"))

        viewModel.state.test {
            awaitLoaded()
            viewModel.onNumberChange("ABC-1")
            viewModel.onBarcodeFormatChange(BarcodeFormat.CODE_39)
            viewModel.switchStore("ean")
            assertThat(expectMostRecentItem().barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)

            viewModel.save()
            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aPickedType_isRestoredAfterProcessDeath() = runTest { // #187
        val handle = SavedStateHandle(route = CardForm("plain"))
        viewModel(handle).run {
            state.test {
                awaitLoaded()
                onNumberChange("ABC-1")
                onBarcodeFormatChange(BarcodeFormat.CODE_39)
                cancelAndIgnoreRemainingEvents()
            }
        }

        viewModel(handle.snapshot()).state.test {
            assertThat(awaitLoaded().barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)
        }
    }

    @Test
    fun aChangedType_isAChange_andPickingTheOpeningTypeAgainIsNot() = runTest { // #187, #209
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = plainStore, number = "ABC-1", barcodeFormat = BarcodeFormat.CODE_39))
        val viewModel = viewModel(CardForm("plain", cardId = cardId(1)))

        viewModel.state.test {
            assertThat(awaitLoaded().hasChanges).isFalse()
            viewModel.onBarcodeFormatChange(BarcodeFormat.QR_CODE)
            assertThat(expectMostRecentItem().hasChanges).isTrue()
            viewModel.onBarcodeFormatChange(BarcodeFormat.CODE_39)
            assertThat(expectMostRecentItem().hasChanges).isFalse()
        }
    }

    @Test
    fun theTypeCantBePicked_whileTheCardIsSaving() = runTest { // #187, as the store can't be switched (#8 review)
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = plainStore, number = "ABC-1", barcodeFormat = BarcodeFormat.CODE_39))
        val gate = CompletableDeferred<Unit>()
        cards.updateGate = gate
        val viewModel = viewModel(CardForm("plain", cardId = cardId(1)))

        viewModel.state.test {
            awaitLoaded()
            viewModel.save()
            viewModel.onBarcodeFormatChange(BarcodeFormat.QR_CODE)
            gate.complete(Unit)

            assertThat(expectMostRecentItem().savedCardId).isEqualTo(cardId(1))
            assertThat(viewModel.state.value.barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)
            assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theScanCantBeTypedInstead_whileTheCardIsSaving() = runTest { // #70, as the store can't be switched
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        val viewModel = viewModel(CardForm("plain", scannedContent = "0109501101530003\u001D10ABC", scannedFormat = BarcodeFormat.GS1_128))

        viewModel.state.test {
            awaitLoaded()
            val scanned = viewModel.state.value.number
            viewModel.save()
            viewModel.typeNumberInstead()
            assertThat(viewModel.state.value.number).isEqualTo(scanned)
            gate.complete(Unit)

            assertThat(expectMostRecentItem().savedCardId).isNotNull()
            viewModel.typeNumberInstead() // nor once it is saved, while the card opens
            assertThat(viewModel.state.value.number).isEqualTo(scanned)
            assertThat(viewModel.state.value.numberEditable).isFalse()
            assertThat(cards.cards.value.single().number).isEqualTo("0109501101530003\u001D10ABC")
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun viewModel(route: CardForm) = viewModel(SavedStateHandle(route = route))

    private fun viewModel(handle: SavedStateHandle) =
        CardFormViewModel(handle, stores, cards, Clock.fixed(NOW, ZoneOffset.UTC), photos)

    /**
     * A form for [route] given a number (when adding) and a front photo (`photo-1`), saved while [gate] holds the save:
     * returns the snapshot of its handle the activity keeps when it stops after Save is tapped, then clears the form and
     * lets the save end (#141).
     */
    private suspend fun snapshotWhileTheSaveRuns(route: CardForm, gate: CompletableDeferred<Unit>): SavedStateHandle {
        val handle = SavedStateHandle(route = route)
        val owner = ViewModelStore()
        val form = owner.keep { viewModel(handle) }
        form.state.test {
            awaitLoaded()
            if (route.cardId == null) form.onNumberChange("12345674")
            form.pickAndCrop(CardPhotoSide.FRONT)
            form.save()
            cancelAndIgnoreRemainingEvents()
        }
        val saved = handle.snapshot()
        owner.clear()
        gate.complete(Unit)
        return saved
    }

    /** The card [id] names [photo] for its front, the file is there, and a form opened on the card shows it (#87). */
    private suspend fun assertTheCardShowsItsFrontPhoto(id: String, photo: String) {
        assertThat(photos.stored).contains(photo)
        assertThat(cards.cards.value.single { it.id == id }.frontPhotoPath).isEqualTo(photo)
        val opened = viewModel(CardForm("ruled", cardId = id))
        opened.state.test { assertThat(awaitLoaded().frontPhoto).isEqualTo(photo) }
    }

    /** What `onSaveInstanceState` keeps of [this] now: a new handle, so later writes to this one don't reach it. */
    private fun SavedStateHandle.snapshot() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    /** The first state with the store loaded. */
    private suspend fun ReceiveTurbine<CardFormState>.awaitLoaded(): CardFormState {
        var state = awaitItem()
        while (state.store == null) state = awaitItem()
        return state
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-05-05T05:05:05Z")
        val PICKED: Uri = Uri.parse("content://media/picker/0/1")

        const val MY_GYM = "0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01"

        /** A shared typed card of a store this phone lacks (#349); the store's JSON is written out by hand. */
        val MY_GYMS_CARD = CardForm(
            MY_GYM, sharedNumber = "1234", sharedFormat = BarcodeFormat.CODE_128,
            sharedStore = """{"id":"$MY_GYM","custom":true,"name":"My Gym","color":"#AA0011","format":"QR_CODE",""" +
                """"rule":{"id":"example","format":"CODE_128","minLength":4,"maxLength":4,"prefix":"99"}}""",
        )
    }
}
