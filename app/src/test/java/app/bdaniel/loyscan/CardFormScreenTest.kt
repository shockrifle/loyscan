package app.bdaniel.loyscan

import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.bdaniel.loyscan.ui.PHOTO_CROP_FRAME_TAG
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import app.bdaniel.loyscan.ui.LEAVE_FORM_DIALOG_TAG
import app.bdaniel.loyscan.testing.SystemBack
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onRoot
import org.robolectric.annotation.GraphicsMode
import app.bdaniel.loyscan.testing.WithFontScale
import app.bdaniel.loyscan.testing.assertTextFitsAndDoesNotOverlap
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.testing.invoke
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.photos.PhotoCrop
import app.bdaniel.loyscan.di.CardPhotosModule
import app.bdaniel.loyscan.di.ImageLoaderEntryPoint
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.domain.cardnumber.CheckDigitAlgorithm
import app.bdaniel.loyscan.testing.FakeCardPhotos
import app.bdaniel.loyscan.testing.FakeLoyaltyCardRepository
import app.bdaniel.loyscan.testing.FakePhotoCamera
import app.bdaniel.loyscan.testing.FakeStoreRepository
import app.bdaniel.loyscan.testing.SOME_INSTANT
import app.bdaniel.loyscan.testing.ShownTexts
import app.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.cardId
import app.bdaniel.loyscan.testing.writeOnePixelPng
import app.bdaniel.loyscan.ui.CARD_ASPECT_RATIO
import app.bdaniel.loyscan.ui.PHOTO_CROP_TAG
import app.bdaniel.loyscan.ui.PhotoCamera
import app.bdaniel.loyscan.ui.scanner.PicturePicker
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileNotFoundException
import java.time.Clock
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class CardFormScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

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
    // The same rule, but the number must start with 9.
    private val nineStore = aStore(id = "nine", name = "Nine Store", cardNumberRule = rule.copy(coreStartsWith = listOf("9")))
    private val cards = FakeLoyaltyCardRepository()
    private val photos = FakeCardPhotos()
    private val stores = FakeStoreRepository(
        listOf(
            store,
            aStore(id = "plain", name = "Plain Store"),
            nineStore,
            aStore(id = "ean", name = "Ean Store", defaultBarcodeFormat = BarcodeFormat.EAN_13),
        )
    )
    private val opened = mutableListOf<Pair<String, String>>()
    private var backs = 0

    @Test
    fun showsTheStore_andAnEmptyNumberCantBeSaved() {
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithText("Ruled Store").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun aValidNumber_showsHowTheCardWillShowIt_andCanBeSaved() {
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345674")

        composeRule.onNodeWithText("Shown as 1234 5674").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun aWrongCheckDigit_saysSo_andOffersSaveAnyway() {
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345675")

        composeRule.onNodeWithText("The check digit doesn't match. Check the number for a typo.").assertIsDisplayed()
        composeRule.onNodeWithText("Save anyway").assertIsEnabled()
    }

    @Test
    fun aNumberTheStoresBarcodeCantHold_saysSo_andOffersSaveAnyway() { // #47 review
        setScreen(CardForm("ean"))

        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("1234")

        composeRule.onNodeWithText("This isn't a valid EAN-13 number.").assertIsDisplayed()
        composeRule.onNodeWithText("Save anyway").assertIsEnabled()
    }

    @Test
    fun aNumberTooLongForAReadableBarcode_saysSo_andOffersSaveAnyway() { // #285: not "isn't a valid" for a valid number
        setScreen(CardForm("plain")) // Code 128, no rule

        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("A".repeat(49))

        composeRule.onNodeWithText("Too long for a Code 128 barcode a till can read.").assertIsDisplayed()
        composeRule.onNodeWithText("Save anyway").assertIsEnabled()
    }

    @Test
    fun aNumberOneDigitShortOfTheStoresBarcode_isNotCalledUndrawable() { // #47 review, round 3: ZXing would draw it
        setScreen(CardForm("ean"))

        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("590123412345")

        composeRule.onNodeWithText("This isn't a valid EAN-13 number.").assertIsDisplayed()
    }

    @Test
    fun aScanAnotherStoresRuleReads_offersThatStore_andTappingItMakesTheFormThatStores() { // #6
        setScreen(CardForm("nine", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        composeRule.onNodeWithText("This barcode doesn't look like a Nine Store card.").assertIsDisplayed()
        composeRule.onNodeWithText("It looks like a card from:").assertIsDisplayed()

        composeRule.onNodeWithText("Ruled Store").performScrollTo().performClick()

        composeRule.onNodeWithText("Nine Store").assertDoesNotExist()
        composeRule.onNodeWithText("It looks like a card from:").assertDoesNotExist()
        composeRule.onNodeWithText("Ruled Store").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun aScanForAStoreWithoutARule_offersTheStoresWhoseRuleReadsIt_withoutAProblem() {
        setScreen(CardForm("plain", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))

        composeRule.onNodeWithText("It looks like a card from:").assertIsDisplayed()
        composeRule.onNodeWithText("Ruled Store").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun aScanTheStoreDoesNotUse_saysSo_andOffersSaveAnyway() {
        setScreen(CardForm("ruled", scannedContent = "ABC", scannedFormat = BarcodeFormat.QR_CODE))

        composeRule.onNodeWithText("This barcode doesn't look like a Ruled Store card.").assertIsDisplayed()
        composeRule.onNodeWithText("It looks like a card from:").assertDoesNotExist() // no other store reads it
        composeRule.onNodeWithText("Save anyway").assertIsEnabled()
    }

    @Test
    fun aScan_showsItsNumberAndFormat() {
        setScreen(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.EAN_13))

        composeRule.onNodeWithTag(CARD_NUMBER_TAG).assertTextContains("1234 5674")
        composeRule.onNodeWithText("Scanned · EAN-13").assertIsDisplayed()
    }

    @Test
    fun aScansType_isNoSelector_butOnceItsNumberIsEdited_theTypeIsCollapsed_andTappingItOffersTheTypes() { // #187
        setScreen(CardForm("plain", scannedContent = "ABC-1", scannedFormat = BarcodeFormat.CODE_39))

        composeRule.onNode(hasText("Scanned · Code 39") and hasClickAction()).assertDoesNotExist()
        composeRule.onNodeWithText("Scanned · Code 39").assertIsDisplayed()
        typeNumber("ABC-2")

        composeRule.onNode(hasText("Barcode: Code 39") and hasClickAction()).assertIsDisplayed()
        composeRule.onNodeWithText("Code 93").assertDoesNotExist() // collapsed
        composeRule.onNodeWithText("Barcode: Code 39").performClick()
        composeRule.onNodeWithText("Code 93").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("QR code").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pickingAType_collapsesTheSelector_andTheCardIsSavedInIt() { // #187
        setScreen(CardForm("plain"))
        typeNumber("ABC-1")

        composeRule.onNodeWithText("Barcode: Code 128").performScrollTo().performClick()
        composeRule.onNodeWithText("Code 39").performScrollTo().performClick()

        composeRule.onNodeWithText("Barcode: Code 39").assertIsDisplayed()
        composeRule.onNodeWithText("Code 93").assertDoesNotExist()
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertThat(cards.cards.value.single().barcodeFormat).isEqualTo(BarcodeFormat.CODE_39)
    }

    @Test
    fun whileAnEditSaves_andOnceItIsSaved_changeStoreIsDisabled() { // #70: switchStore refuses then
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674"))
        val gate = CompletableDeferred<Unit>()
        cards.updateGate = gate
        setScreen(CardForm("ruled", cardId = cardId(1)))
        composeRule.onNodeWithText("Change store").assertIsEnabled()

        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        composeRule.onNodeWithText("Change store").assertIsNotEnabled()
        gate.complete(Unit)
        composeRule.waitForIdle()
        assertThat(opened).containsExactly(cardId(1) to store.color)
        composeRule.onNodeWithText("Change store").assertIsNotEnabled()
    }

    @Test
    fun whileAScanSaves_andOnceItIsSaved_theSuggestedStore_isDisabled() { // #70
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        setScreen(CardForm("nine", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        composeRule.onNodeWithText("Ruled Store").performScrollTo().assertIsEnabled()

        composeRule.onNodeWithText("Save anyway").performScrollTo().performClick()

        composeRule.onNodeWithText("Ruled Store").assertIsNotEnabled()
        gate.complete(Unit)
        composeRule.waitForIdle()
        assertThat(opened).hasSize(1)
        composeRule.onNodeWithText("Ruled Store").assertIsNotEnabled()
    }

    @Test
    fun whileAScanShownAsPrintedSaves_andOnceItIsSaved_typeTheNumberInstead_isDisabled() { // #70
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        setScreen(CardForm("plain", scannedContent = "0109501101530003" + "\u001D" + "10ABC", scannedFormat = BarcodeFormat.GS1_128))
        composeRule.onNodeWithText("Type the number instead").performScrollTo().assertIsEnabled()

        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        composeRule.onNodeWithText("Type the number instead").assertIsNotEnabled()
        gate.complete(Unit)
        composeRule.waitForIdle()
        assertThat(opened).hasSize(1)
        composeRule.onNodeWithText("Type the number instead").assertIsNotEnabled()
    }

    @Test
    fun whileATypedCardSaves_andOnceItIsSaved_theBarcodeTypeAndItsChoices_areDisabled() { // #70
        val gate = CompletableDeferred<Unit>()
        cards.addGate = gate
        setScreen(CardForm("plain"))
        typeNumber("ABC-1")
        composeRule.onNodeWithText("Barcode: Code 128").performScrollTo().performClick()
        composeRule.onNodeWithText("Code 39").performScrollTo().assertIsEnabled()

        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        composeRule.onNodeWithText("Barcode: Code 128").assertIsNotEnabled()
        composeRule.onNodeWithText("Code 39").assertIsNotEnabled()
        gate.complete(Unit)
        composeRule.waitForIdle()
        assertThat(opened).hasSize(1)
        composeRule.onNodeWithText("Barcode: Code 128").assertIsNotEnabled()
        composeRule.onNodeWithText("Code 39").assertIsNotEnabled()
    }

    @Test
    fun theTypeSelector_isTallEnoughToTap() { // #187: 48dp laid out, as touch bounds are padded to 48dp regardless
        setScreen(CardForm("plain"))
        typeNumber("ABC-1")

        val row = composeRule.onNode(hasText("Barcode: Code 128") and hasClickAction()).fetchSemanticsNode()
        with(composeRule.density) { assertThat(row.boundsInRoot.height.toDp()).isAtLeast(48.dp) }
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aScannedQrCode_namesItsFormatInHungarian() { // #72
        setScreen(CardForm("plain", scannedContent = "ABC-123", scannedFormat = BarcodeFormat.QR_CODE))

        composeRule.onNodeWithText("Beolvasva · QR-kód").assertIsDisplayed()
    }

    @Test
    fun aScanShownAsPrinted_isReadOnly_andCanBeTypedInstead() {
        setScreen(CardForm("plain", scannedContent = "0109501101530003" + "\u001D" + "10ABC", scannedFormat = BarcodeFormat.GS1_128))

        composeRule.onNodeWithTag(CARD_NUMBER_TAG)
            .assertTextContains("(01)09501101530003(10)ABC")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))

        composeRule.onNodeWithText("Type the number instead").performClick()
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("777")
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).assertTextContains("777")
        composeRule.onNodeWithText("Type the number instead").assertDoesNotExist()
    }

    @Test
    fun saving_storesTheCard_andOpensIt() {
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Gold card")
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345674")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        composeRule.waitForIdle()
        val saved = cards.cards.value.single()
        assertThat(saved.label).isEqualTo("Gold card")
        assertThat(opened).containsExactly(saved.id to "#112233")
    }

    @Test
    fun aFailedSave_saysSo_andStaysOpen() { // #49
        cards.addFailure = IllegalStateException("insert failed")
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345674")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        composeRule.onNodeWithText("The card couldn't be saved. Try again.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertIsEnabled()
        assertThat(opened).isEmpty()
    }

    @Test
    fun editingACard_saysSo_andSavingOpensTheCard() { // #8
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674"))
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithText("Edit card").assertIsDisplayed()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).assertTextContains("Gold card")
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextClearance()
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345682")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        composeRule.waitForIdle()
        assertThat(cards.cards.value.single().number).isEqualTo("12345682")
        assertThat(opened).containsExactly(cardId(1) to "#112233")
    }

    @Test
    fun editingACard_typesIntoItsLabelAndNote_whereTheCursorStarts() { // #60: the fields show the card's text
        cards.cards.value = listOf(
            aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674", note = "Expires in May")
        )
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithTag(CARD_LABEL_TAG).assert(hasText("Gold card"))
        composeRule.onNodeWithTag(CARD_NOTE_TAG).performScrollTo().assert(hasText("Expires in May"))
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("2")
        composeRule.onNodeWithTag(CARD_NOTE_TAG).performTextInput("2")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        composeRule.waitForIdle()
        val saved = cards.cards.value.single()
        assertThat(saved.label).isEqualTo("2Gold card") // typed where the cursor starts
        assertThat(saved.note).isEqualTo("2Expires in May")
    }

    @Test
    fun editingACard_typesIntoItsNumber_whereTheCursorStarts() { // #60: the field shows the card's number
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674"))
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithTag(CARD_NUMBER_TAG).assert(hasText("12345674"))
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("1")
        composeRule.onNodeWithText("Save anyway").performScrollTo().performClick() // 9 digits break the rule

        composeRule.waitForIdle()
        assertThat(cards.cards.value.single().number).isEqualTo("112345674") // typed where the cursor starts
    }

    @Test
    fun editingACard_showsItsNote_andSavesTheChangedNote() { // #9
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", note = "Expires in May"))
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithTag(CARD_NOTE_TAG).performScrollTo().assertTextContains("Expires in May")
        composeRule.onNodeWithTag(CARD_NOTE_TAG).performTextClearance()
        composeRule.onNodeWithTag(CARD_NOTE_TAG).performTextInput("PIN hint: birthday")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        composeRule.waitForIdle()
        assertThat(cards.cards.value.single().note).isEqualTo("PIN hint: birthday")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theStoreChooser_isTranslated() { // #72
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674"))
        setScreen(CardForm("ruled", cardId = cardId(1)))
        val shown = ShownTexts(composeRule)

        composeRule.onNodeWithText("Másik bolt").performClick()
        composeRule.onNodeWithTag(STORE_SEARCH_TAG).performTextInput("xyz")
        shown.collect()

        shown.assertSeen("Válassz boltot", "Bezárás", "Nincs ilyen bolt: „xyz”")
    }

    @Test
    fun editingACard_canMoveItToAnotherStore_foundBySearch() { // #8
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674"))
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithText("Change store").performClick()
        composeRule.onNodeWithTag(STORE_SEARCH_TAG).performTextInput("nine")
        composeRule.onNodeWithText("Plain Store").assertDoesNotExist()
        composeRule.onNodeWithText("Nine Store").performClick()

        composeRule.onNodeWithTag(STORE_SEARCH_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("Ruled Store").assertDoesNotExist()
        composeRule.onNodeWithText("Nine Store card numbers don't start like this.").assertIsDisplayed()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).assertTextContains("Gold card")
        composeRule.onNodeWithText("Save anyway").performScrollTo().performClick()

        composeRule.waitForIdle()
        assertThat(cards.cards.value.single().store.id).isEqualTo("nine")
        assertThat(opened).containsExactly(cardId(1) to nineStore.color)
    }

    @Test
    fun theStoreChooser_showsAStoresLogoInItsRow() { // #186: its rows are the store picker's
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        File(context.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("logo").writeOnePixelPng()
        stores.stores.value = listOf(store, aStore(id = "logo", name = "Logo Store", logo = "logo"))
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674"))
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithText("Change store").performClick()
        val loader = EntryPointAccessors.fromApplication(context, ImageLoaderEntryPoint::class.java).getImageLoader()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { ShadowLooper.idleMainLooper(); (loader.memoryCache?.size ?: 0) > 0 }

        composeRule.onNodeWithTag(STORE_BADGE_LOGO_TAG, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun theStoreChooser_canBeClosedWithoutChangingTheStore() { // #8
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674"))
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithText("Change store").performClick()
        composeRule.onNodeWithText("Plain Store").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close").performClick()

        composeRule.onNodeWithText("Plain Store").assertDoesNotExist()
        composeRule.onNodeWithText("Ruled Store").assertIsDisplayed()
    }

    @Test
    fun addingACard_saysAddCard_andDoesNotOfferToChangeTheStore() { // #8: back returns to the picker
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithText("Add card").assertIsDisplayed()
        composeRule.onNodeWithText("Change store").assertDoesNotExist()
    }

    @Test
    fun back_goesBack() {
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithContentDescription("Back").performClick()

        assertThat(backs).isEqualTo(1)
    }

    @Test
    fun aStoreRemovedWhileTheFormIsOpen_saysItIsNoLongerAvailable_withoutSave() { // #51
        setScreen(CardForm("plain"))
        composeRule.onNodeWithText("Plain Store").assertIsDisplayed()

        stores.stores.value = stores.stores.value.filterNot { it.id == "plain" }

        composeRule.onNodeWithText("This store is no longer available.").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertDoesNotExist()
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).assertDoesNotExist()
    }

    @Test
    fun addingAFrontPhoto_picksAPicture_showsIt_andSavesItWithTheCard() { // #10
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345674")

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        // The gallery picks a picture; the crop screen opens on it, and framing it stores the photo.
        composeRule.onNodeWithText("Crop").performClick()

        composeRule.onNodeWithContentDescription("Front photo").assertExists()
        composeRule.onNodeWithText("Add front photo").assertDoesNotExist()
        composeRule.onNodeWithText("Add back photo").assertExists()
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertThat(cards.cards.value.single().frontPhotoPath).isEqualTo("photo-1")
    }

    @Test
    fun addingAFrontPhoto_offersShowPhotoOnMyCards_off_andTurningItOnSavesIt() { // #184
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345674")
        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).assertDoesNotExist()

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Crop").performClick()

        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).performScrollTo().assertIsOff().performClick()
        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).assertIsOn()
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertThat(cards.cards.value.single().showPhotoOnList).isTrue()
    }

    @Test
    fun editingACardShowingItsPhoto_showsTheSwitchOn_andRemovingThePhotoHidesIt() { // #184
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", showPhotoOnList = true))
        photos.stored += "front"
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).performScrollTo().assertIsOn()

        composeRule.onNodeWithContentDescription("Remove front photo").performScrollTo().performClick()
        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).assertDoesNotExist()
    }

    @Test
    fun showPhotoOnMyCards_isAtLeastA48dpTouchTarget() { // review of #184: the row toggles, the Switch has no handler
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).performScrollTo().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun addingAFrontPhoto_offersShowPhotoOnWidget_off_andTurningItOnSavesIt() { // #185
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345674")
        composeRule.onNodeWithText(SHOW_PHOTO_ON_WIDGET).assertDoesNotExist()

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Crop").performClick()

        composeRule.onNodeWithText(SHOW_PHOTO_ON_WIDGET).performScrollTo().assertIsOff().performClick()
        composeRule.onNodeWithText(SHOW_PHOTO_ON_WIDGET).assertIsOn()
        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).assertIsOff()
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertThat(cards.cards.value.single().showPhotoOnWidget).isTrue()
        assertThat(cards.cards.value.single().showPhotoOnList).isFalse()
    }

    @Test
    fun editingACardShowingItsPhotoOnTheWidget_showsThatSwitchOn_andRemovingThePhotoHidesIt() { // #185
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", showPhotoOnWidget = true))
        photos.stored += "front"
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithText(SHOW_PHOTO_ON_WIDGET).performScrollTo().assertIsOn()
        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).assertIsOff()

        composeRule.onNodeWithContentDescription("Remove front photo").performScrollTo().performClick()
        composeRule.onNodeWithText(SHOW_PHOTO_ON_WIDGET).assertDoesNotExist()
    }

    @Test
    fun showPhotoOnWidget_isAtLeastA48dpTouchTarget() { // #185, as the My Cards switch
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithText(SHOW_PHOTO_ON_WIDGET).performScrollTo().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun aCardWithOnlyABackPhoto_offersNoShowPhotoOnMyCards() { // #184: only the front photo can be the tile
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", backPhotoPath = "back"))
        photos.stored += "back"
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithContentDescription("Back photo").assertExists()
        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).assertDoesNotExist()
        composeRule.onNodeWithText(SHOW_PHOTO_ON_WIDGET).assertDoesNotExist()
    }

    @Test
    fun theCropScreen_framesAPhoto_toTheCardRatio() { // #10: the crop screen shows the picture and stores the framed part
        // A real staged file, so the crop screen's picture loads and Crop computes a frame of it.
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        File(context.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("staged-1").writeOnePixelPng()
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        val loader = EntryPointAccessors.fromApplication(context, ImageLoaderEntryPoint::class.java).getImageLoader()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { ShadowLooper.idleMainLooper(); (loader.memoryCache?.size ?: 0) > 0 }
        composeRule.onNodeWithText("Crop").performClick()

        composeRule.onNodeWithContentDescription("Front photo").assertExists()
        assertThat(photos.cropped.single().first).isEqualTo("staged-1")
    }

    @Test
    fun theCropScreen_zoomAndPan_storeACardRatioPartOfThePicture() { // #10
        // Exercises the gesture → crop path: a zoom and a pan, then Crop, store a framed part. This does not reproduce
        // the device-only stale-size bug (in Robolectric the picture loads before the gesture starts), so it isn't a
        // guard for it; the keyed `pointerInput` fix for that is reasoned, not checked here. See the decision page.
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        File(context.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("staged-1").writeOnePixelPng()
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        val loader = EntryPointAccessors.fromApplication(context, ImageLoaderEntryPoint::class.java).getImageLoader()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { ShadowLooper.idleMainLooper(); (loader.memoryCache?.size ?: 0) > 0 }

        // Zoom in (two fingers spread), then drag far past the edge.
        composeRule.onNodeWithTag(PHOTO_CROP_TAG).performTouchInput {
            down(0, center - Offset(20f, 0f))
            down(1, center + Offset(20f, 0f))
            moveTo(0, center - Offset(160f, 0f))
            moveTo(1, center + Offset(160f, 0f))
            up(0)
            up(1)
        }
        composeRule.onNodeWithTag(PHOTO_CROP_TAG).performTouchInput {
            down(center)
            moveTo(center + Offset(2000f, 2000f))
            up()
        }
        composeRule.onNodeWithText("Crop").performClick()

        val crop = photos.cropped.single().second
        assertThat(crop.right - crop.left).isLessThan(1f) // zoomed in, so less than the whole width is kept
        val ratio = (crop.right - crop.left) / (crop.bottom - crop.top) // the 1×1 picture makes this the crop's own ratio
        assertThat(ratio).isWithin(0.03f).of(CARD_ASPECT_RATIO) // the pan stayed in the picture, so the frame kept its ratio
    }

    @Test
    fun theCropScreen_showsThePhotoAroundACardRatioFrame() { // #108
        // A square picture: shown to cover the card-ratio frame, it reaches past the frame's top and bottom.
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        File(context.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("staged-1").writeOnePixelPng()
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        val loader = EntryPointAccessors.fromApplication(context, ImageLoaderEntryPoint::class.java).getImageLoader()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { ShadowLooper.idleMainLooper(); (loader.memoryCache?.size ?: 0) > 0 }
        composeRule.waitForIdle()

        val frame = composeRule.onNodeWithTag(PHOTO_CROP_FRAME_TAG).fetchSemanticsNode().boundsInRoot
        val photo = composeRule.onNodeWithContentDescription("Front photo").fetchSemanticsNode().boundsInRoot

        assertThat(frame.width / frame.height).isWithin(0.02f).of(85.60f / 53.98f)
        assertThat(photo.top).isLessThan(frame.top - 1f)
        assertThat(photo.bottom).isGreaterThan(frame.bottom + 1f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    @Config(qualifiers = "+xxhdpi") // 1dp is 3px, so the outline is pixels wide, not blended
    fun onALightTheme_aWhiteStoresDotIsOutlined() { // #340: white would vanish into the form
        stores.stores.value += aStore(id = "white", name = "White Store", color = "#FFFFFF", isCustom = true)
        setScreen(CardForm("white"))

        val dot = composeRule.onNodeWithTag(STORE_DOT_TAG, useUnmergedTree = true).captureToImage().toPixelMap()
        assertThat(dot[1, dot.height / 2]).isEqualTo(lightColorScheme().outline)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun theCropScreen_atFontScale2_onANarrowScreen_fits_withCropFullWidthAtTheBottom() { // #108
        setScreen(CardForm("ruled"), fontScale = 2f)

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()

        composeRule.assertTextFitsAndDoesNotOverlap(under = hasTestTag(PHOTO_CROP_TAG)) // the form is still under it
        val crop = composeRule.onNodeWithText("Crop").fetchSemanticsNode().boundsInRoot
        val cancel = composeRule.onNodeWithText("Cancel").fetchSemanticsNode().boundsInRoot
        val frame = composeRule.onNodeWithTag(PHOTO_CROP_FRAME_TAG).fetchSemanticsNode().boundsInRoot
        assertThat(crop.top).isAtLeast(cancel.bottom) // the main action is last, the others above it
        assertThat(frame.height).isGreaterThan(0f)
        val button = composeRule.onNode(hasText("Crop") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val screen = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertThat(button.width / screen.width).isGreaterThan(0.85f) // full width, inside the screen's padding
    }

    @Test
    fun theCropScreen_keepsItsButtonsAboveTheNavigationBar() { // #108: found on a device, Crop sat under the bar
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        val bar = 96 // px

        // The app draws edge to edge (MainActivity), so the system's bars come to the screen as insets.
        composeRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bar))
                .build()
            ViewCompat.dispatchApplyWindowInsets(hostView!!, insets)
        }
        composeRule.waitForIdle()

        val crop = composeRule.onNode(hasText("Crop") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val screen = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertThat(crop.bottom).isAtMost(screen.bottom - bar)
    }

    @Test
    fun theCropScreen_canBeCancelled_withoutAddingAPhoto() { // #10
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithText("Add front photo").assertExists()
        composeRule.onNodeWithContentDescription("Front photo").assertDoesNotExist()
        assertThat(photos.stored).isEmpty()
    }

    @Test
    fun editingACardWhosePhotoFileIsMissing_offersToAddThatPhoto() { // #87: a cloud restore brings the row, not the file
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", backPhotoPath = "lost"))
        setScreen(CardForm("ruled", cardId = cardId(1)))

        composeRule.onNodeWithText("Add back photo").performScrollTo().assertExists()
        composeRule.onNodeWithContentDescription("Back photo").assertDoesNotExist()
    }

    @Test
    fun editingACard_showsItsPhoto_whichCanBeReplacedOrRemoved() { // #10
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", backPhotoPath = "back"))
        photos.stored += "back"
        setScreen(CardForm("ruled", cardId = cardId(1)))
        composeRule.onNodeWithContentDescription("Back photo").assertExists()

        composeRule.onNodeWithContentDescription("Replace back photo").performScrollTo().performClick()
        // The gallery picks a replacement; the crop screen opens on it, and framing it replaces the photo.
        composeRule.onNodeWithText("Crop").performClick()
        assertThat(photos.staged).containsExactly(PICKED)
        composeRule.onNodeWithContentDescription("Back photo").assertExists()

        composeRule.onNodeWithContentDescription("Remove back photo").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Back photo").assertDoesNotExist()
        composeRule.onNodeWithText("Add back photo").assertExists()
    }

    @Test
    fun aPictureThatCantBeCopiedIn_saysSo() { // #10
        photos.importFailure = FileNotFoundException("gone")
        setScreen(CardForm("ruled"))

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()

        composeRule.onNodeWithText("The photo couldn't be added. Try again.").assertExists()
        composeRule.onNodeWithText("Add front photo").assertExists()
    }

    @Test
    fun withACameraApp_addingAPhoto_offersTheCameraOrTheGallery() { // #10
        setScreen(CardForm("ruled"), FakePhotoCamera())

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Take photo").assertIsDisplayed()
        composeRule.onNodeWithText("Choose from gallery").performClick()
        composeRule.onNodeWithText("Use whole photo").performClick()

        assertThat(photos.staged).containsExactly(PICKED)
        composeRule.onNodeWithContentDescription("Front photo").assertExists()
    }

    @Test
    fun withoutACameraApp_addingAPhoto_opensTheGalleryAtOnce() { // #10
        setScreen(CardForm("ruled"), FakePhotoCamera(available = false))

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()

        composeRule.onNodeWithText("Take photo").assertDoesNotExist()
        assertThat(photos.staged).containsExactly(PICKED) // the gallery opened at once and staged the pick for the crop screen
    }

    @Test
    fun takingAPhoto_opensTheCameraAppOnACapture_andShowsThePhotoTaken() { // #10
        val camera = FakePhotoCamera()
        setScreen(CardForm("ruled"), camera)

        composeRule.onNodeWithText("Add back photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Take photo").performClick()
        // The camera app takes a photo; the crop screen opens on it, and framing it stores the photo.
        composeRule.onNodeWithText("Use whole photo").performClick()

        assertThat(camera.taken).containsExactly(photos.captures.single().uri)
        composeRule.onNodeWithContentDescription("Back photo").assertExists()
        assertThat(photos.stored).containsExactly("photo-1")
    }

    @Test
    fun replacingAPhoto_offersTheCameraToo() { // #10
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"
        val camera = FakePhotoCamera()
        setScreen(CardForm("ruled", cardId = cardId(1)), camera)

        composeRule.onNodeWithContentDescription("Replace front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Take photo").performClick()
        composeRule.onNodeWithText("Use whole photo").performClick()

        assertThat(camera.taken).hasSize(1)
        assertThat(photos.cropped).containsExactly(photos.captures.single().name to PhotoCrop.WHOLE)
    }

    @Test
    fun aCameraDenied_saysWhyItIsNeeded_untilTheNextPhoto() { // #10
        val camera = FakePhotoCamera().apply { answer = PhotoCamera.Result.DENIED }
        setScreen(CardForm("ruled"), camera)

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Take photo").performClick()
        composeRule.onNodeWithText(CAMERA_NEEDED).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Open settings").assertDoesNotExist()
        assertThat(photos.stored).isEmpty()

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Choose from gallery").performClick()
        composeRule.onNodeWithText(CAMERA_NEEDED).assertDoesNotExist()
    }

    @Test
    fun aCameraDeniedForGood_offersTheSettings() { // #10
        val camera = FakePhotoCamera().apply { answer = PhotoCamera.Result.DENIED_PERMANENTLY }
        setScreen(CardForm("ruled"), camera)

        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Take photo").performClick()
        composeRule.onNodeWithText(CAMERA_TURNED_OFF).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Open settings").performScrollTo().performClick()

        assertThat(camera.settingsOpened).isEqualTo(1)
    }

    @Test
    fun aCameraDeniedForGood_isCleared_onAResumeWithTheCameraAllowed() { // #97: allowed in the settings, then back
        val camera = FakePhotoCamera().apply { answer = PhotoCamera.Result.DENIED_PERMANENTLY }
        setScreen(CardForm("ruled"), camera)
        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Take photo").performClick()
        composeRule.onNodeWithText(CAMERA_TURNED_OFF).performScrollTo().assertIsDisplayed()

        leaveAndComeBack { camera.allowed = true }

        composeRule.onNodeWithText(CAMERA_TURNED_OFF).assertDoesNotExist()
        composeRule.onNodeWithText("Open settings").assertDoesNotExist()
    }

    @Test
    fun aCameraDenied_isCleared_onAResumeWithTheCameraAllowed() { // #97
        val camera = FakePhotoCamera().apply { answer = PhotoCamera.Result.DENIED }
        setScreen(CardForm("ruled"), camera)
        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Take photo").performClick()
        composeRule.onNodeWithText(CAMERA_NEEDED).performScrollTo().assertIsDisplayed()

        leaveAndComeBack { camera.allowed = true }

        composeRule.onNodeWithText(CAMERA_NEEDED).assertDoesNotExist()
    }

    @Test
    fun aCameraDeniedForGood_staysOnAResume_whileTheCameraIsStillNotAllowed() { // #97
        val camera = FakePhotoCamera().apply { answer = PhotoCamera.Result.DENIED_PERMANENTLY }
        setScreen(CardForm("ruled"), camera)
        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Take photo").performClick()
        composeRule.onNodeWithText(CAMERA_TURNED_OFF).performScrollTo().assertIsDisplayed()

        leaveAndComeBack { }

        composeRule.onNodeWithText(CAMERA_TURNED_OFF).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Open settings").performScrollTo().assertIsDisplayed()
    }

    /** Pauses the form's activity (the settings opened over it), runs [meanwhile], and resumes it. */
    private fun leaveAndComeBack(meanwhile: () -> Unit) {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        meanwhile()
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_everyTextOnTheNewCardForm_isTranslated() { // #72
        setScreen(CardForm("ruled"), FakePhotoCamera())
        val shown = ShownTexts(composeRule)
        shown.collect()

        // One problem at a time: a number with two shows both messages in one line.
        listOf("123", "12345675", "1234567A", "123456741", "12345674").forEach { number ->
            typeNumber(number)
            shown.collect()
        }
        composeRule.onNodeWithText("Vonalkód: Code 128").performScrollTo().performClick() // #187
        shown.collect()
        composeRule.onNodeWithText("Előoldali fotó hozzáadása").performScrollTo().performClick()
        shown.collect()
        composeRule.onNodeWithText("Választás a galériából").performClick()
        shown.collect()
        composeRule.onNodeWithText("Kivágás").performClick()
        shown.collect()
        cards.addFailure = IllegalStateException("insert failed")
        typeNumber("12345675")
        composeRule.onNodeWithText("Mentés így is").performScrollTo().performClick()
        composeRule.onNodeWithText("Nem sikerült menteni a kártyát. Próbáld újra.").performScrollTo()
        shown.collect()

        // The symbology names other than the QR ones are proper names, shown untranslated (barcodeFormatName).
        val symbologyNames = arrayOf(
            "Aztec", "Codabar", "Code 39", "Code 93", "Code 128", "Data Matrix", "EAN-8", "EAN-13", "ITF", "PDF417", "UPC-A", "UPC-E",
        )
        shown.assertEveryTextIsTranslated("Ruled Store", *symbologyNames)
        shown.assertSeen(
            "Kártya hozzáadása",
            "Vissza",
            "Kártyaszám",
            "Címke (nem kötelező)",
            "Megjegyzés (nem kötelező)",
            "Előoldali fotó hozzáadása",
            "Hátoldali fotó hozzáadása",
            "Mentés",
            "Túl rövid Ruled Store kártyaszámnak.",
            "Az ellenőrző számjegy nem egyezik. Nézd meg, nincs-e elírás a számban.",
            "Ruled Store kártyaszámban nem lehet ilyen karakter.",
            "Túl hosszú Ruled Store kártyaszámnak.",
            "Megjelenítve: 1234 5674",
            "Vonalkód: Code 128",
            "QR-kód",
            "Vonalkódtípus módosítása",
            "Fotó készítése",
            "Választás a galériából",
            "Mégse",
            "Az egész fotó",
            "Kivágás",
            "Előoldali fotó cseréje",
            "Előoldali fotó eltávolítása",
            SHOW_PHOTO_ON_LIST_HU,
            SHOW_PHOTO_ON_WIDGET_HU,
            "Mentés így is",
            "Nem sikerült menteni a kártyát. Próbáld újra.",
        )
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_editingACard_isTranslated() { // #72
        cards.cards.value = listOf(
            aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front", backPhotoPath = "back"),
        )
        photos.stored += setOf("front", "back")
        setScreen(CardForm("ruled", cardId = cardId(1)))
        val shown = ShownTexts(composeRule)

        composeRule.onNodeWithText(SHOW_PHOTO_ON_WIDGET_HU).performScrollTo()
        shown.collect()

        shown.assertEveryTextIsTranslated("Ruled Store")
        shown.assertSeen(
            "Kártya szerkesztése",
            "Másik bolt",
            "Hátoldali fotó",
            "Hátoldali fotó cseréje",
            "Hátoldali fotó eltávolítása",
            SHOW_PHOTO_ON_LIST_HU,
            SHOW_PHOTO_ON_WIDGET_HU,
        )
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aScanAnotherStoresRuleReads_isTranslated() { // #72
        setScreen(CardForm("nine", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        val shown = ShownTexts(composeRule)

        shown.collect()

        shown.assertEveryTextIsTranslated("Nine Store", "Ruled Store")
        shown.assertSeen(
            "Ez a vonalkód nem tűnik Nine Store kártyának.",
            "Ezek közül valamelyik bolt kártyájának tűnik:",
            "Beolvasva · Code 128",
        )
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aScanShownAsPrinted_offersToTypeTheNumber() { // #72
        setScreen(CardForm("plain", scannedContent = "0109501101530003" + "\u001D" + "10ABC", scannedFormat = BarcodeFormat.GS1_128))
        val shown = ShownTexts(composeRule)

        shown.collect()

        shown.assertEveryTextIsTranslated("Plain Store")
        shown.assertSeen("Inkább beírom a számot")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aNumberTheStoresBarcodeCantHold_saysSo() { // #72
        setScreen(CardForm("ean"))
        val shown = ShownTexts(composeRule)

        typeNumber("1234")
        shown.collect()

        shown.assertEveryTextIsTranslated("Ean Store")
        shown.assertSeen("Vonalkód: EAN-13", "Ez a szám nem érvényes ebben a formátumban: EAN-13.")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aNumberThatStartsWrong_saysSo() { // #72
        setScreen(CardForm("nine"))
        val shown = ShownTexts(composeRule)

        typeNumber("12345674")
        shown.collect()

        shown.assertEveryTextIsTranslated("Nine Store")
        shown.assertSeen("Nine Store kártyaszám nem így kezdődik.")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aCameraDenied_saysSo() { // #72
        setScreen(CardForm("ruled"), FakePhotoCamera().apply { answer = PhotoCamera.Result.DENIED })
        val shown = ShownTexts(composeRule)

        composeRule.onNodeWithText("Előoldali fotó hozzáadása").performScrollTo().performClick()
        composeRule.onNodeWithText("Fotó készítése").performClick()
        shown.collect()

        shown.assertEveryTextIsTranslated("Ruled Store")
        shown.assertSeen("A kártya lefotózásához a LoyScannek szüksége van a kamerára.")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aCameraDeniedForGood_saysSo() { // #72
        setScreen(CardForm("ruled"), FakePhotoCamera().apply { answer = PhotoCamera.Result.DENIED_PERMANENTLY })
        val shown = ShownTexts(composeRule)

        composeRule.onNodeWithText("Előoldali fotó hozzáadása").performScrollTo().performClick()
        composeRule.onNodeWithText("Fotó készítése").performClick()
        composeRule.onNodeWithText("Beállítások megnyitása").performScrollTo()
        shown.collect()

        shown.assertEveryTextIsTranslated("Ruled Store")
        shown.assertSeen(
            "A LoyScan nem férhet hozzá a kamerához. Az alkalmazás beállításaiban engedélyezheted.",
            "Beállítások megnyitása",
        )
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aPictureThatCantBeCopiedIn_saysSo() { // #72
        photos.importFailure = FileNotFoundException("gone")
        setScreen(CardForm("ruled"))
        val shown = ShownTexts(composeRule)

        composeRule.onNodeWithText("Előoldali fotó hozzáadása").performScrollTo().performClick()
        shown.collect()

        shown.assertEveryTextIsTranslated("Ruled Store")
        shown.assertSeen("Nem sikerült hozzáadni a fotót. Próbáld újra.")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aStoreThatIsGone_saysSo() { // #72
        setScreen(CardForm("plain"))
        val shown = ShownTexts(composeRule)

        stores.stores.value = stores.stores.value.filterNot { it.id == "plain" }
        shown.collect()

        shown.assertEveryTextIsTranslated()
        shown.assertSeen("Ez a bolt már nem létezik.")
    }

    @Test
    fun editingACard_systemBackWithAChange_asksToSaveChanges_andBackInTheDialogKeepsEditing() { // #209
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674"))
        setScreen(CardForm("ruled", cardId = cardId(1)))
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextReplacement("Gold card plus")

        back.onTheScreen()

        composeRule.onNode(hasText("Save changes?") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(inTheDialog("Discard")).assertIsDisplayed()
        composeRule.onNode(inTheDialog("Save")).assertIsDisplayed()
        back.inTheDialog()
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).assertTextContains("Gold card plus")
        assertThat(backs).isEqualTo(0)
    }

    @Test
    fun addingACard_theBackArrowWithAChange_asksToDiscardTheCard() { // #209
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345674")

        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNode(hasText("Discard this card?") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        assertThat(backs).isEqualTo(0)
    }

    @Test
    fun tappingOutsideTheDialog_keepsEditing() { // #209
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345674")
        composeRule.onNodeWithContentDescription("Back").performClick()

        back.tapOutsideTheDialog()

        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).assertTextContains("12345674")
        assertThat(backs).isEqualTo(0)
    }

    @Test
    fun aValueTypedAndDeleted_orAScanLeftAsItIs_leavesWithoutAsking() { // #209
        setScreen(CardForm("ruled", scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Gold")
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextClearance()

        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNode(isDialog()).assertDoesNotExist()
        assertThat(backs).isEqualTo(1)
    }

    @Test
    fun backWhileCroppingAChangedForm_cancelsTheCrop_withoutAsking() { // #209: the crop screen's Back wins
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Gold")
        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Crop").assertIsDisplayed()

        back.onTheScreen()

        composeRule.onNodeWithText("Crop").assertDoesNotExist()
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.onNodeWithText("Add front photo").assertExists()
        assertThat(photos.stored).isEmpty()
    }

    @Test
    fun theDialogsSave_savesTheEdit_andOpensTheCard_asTheFormsSaveDoes() { // #209
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674"))
        setScreen(CardForm("ruled", cardId = cardId(1)))
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextReplacement("Gold card plus")
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNode(inTheDialog("Save")).performClick()

        composeRule.waitForIdle()
        assertThat(cards.cards.value.single().label).isEqualTo("Gold card plus")
        assertThat(opened).containsExactly(cardId(1) to "#112233")
        assertThat(backs).isEqualTo(0)
    }

    @Test
    fun aNumberThatFailsItsCheck_isSavedAnywayFromTheDialog() { // #209
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345675")
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNode(inTheDialog("Save anyway")).performClick()

        composeRule.waitForIdle()
        val saved = cards.cards.value.single()
        assertThat(saved.number).isEqualTo("12345675")
        assertThat(opened).containsExactly(saved.id to "#112233")
    }

    @Test
    fun aFormThatCantBeSaved_offersDiscardAndKeepEditing() { // #209: an empty number can't be saved
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Gold")
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNode(inTheDialog("Discard")).assertIsDisplayed()
        composeRule.onNode(inTheDialog("Save")).assertDoesNotExist()
        composeRule.onNode(inTheDialog("Keep editing")).performClick()

        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.onNodeWithTag(CARD_LABEL_TAG).assertTextContains("Gold")
        assertThat(backs).isEqualTo(0)
    }

    @Test
    fun discard_leaves_andDeletesThePhotoPickedInTheForm() { // #209
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithText("Add front photo").performScrollTo().performClick()
        composeRule.onNodeWithText("Crop").performClick()
        composeRule.onNodeWithContentDescription("Front photo").assertExists()
        assertThat(photos.stored).containsExactly("photo-1")

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNode(inTheDialog("Discard")).performClick()

        assertThat(backs).isEqualTo(1)
        assertThat(photos.stored).isEmpty()
        assertThat(cards.cards.value).isEmpty()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theDialogOnAnEditedCard_isTranslated() { // #209
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, label = "Gold card", number = "12345674"))
        setScreen(CardForm("ruled", cardId = cardId(1)))
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextReplacement("Gold card plus")
        val shown = ShownTexts(composeRule)

        back.onTheScreen()
        shown.collect()

        shown.assertEveryTextIsTranslated("Ruled Store", "Gold card plus", "1234 5674")
        shown.assertSeen("Mented a módosításokat?", "Elvetés", "Mentés")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theDialogOnANewCardThatCantBeSaved_isTranslated() { // #209
        setScreen(CardForm("ruled"))
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Gold")
        val shown = ShownTexts(composeRule)

        back.onTheScreen()
        shown.collect()

        shown.assertEveryTextIsTranslated("Ruled Store", "Gold")
        shown.assertSeen("Elveted ezt a kártyát?", "Elvetés", "Szerkesztés folytatása")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_theDialogsTextsFit() { // #209
        setScreen(CardForm("ruled"), fontScale = 2f)
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput("12345675")

        back.onTheScreen()

        composeRule.onNode(inTheDialog("Save anyway")).assertIsDisplayed()
        composeRule.assertTextFitsAndDoesNotOverlap(under = hasTestTag(LEAVE_FORM_DIALOG_TAG))
    }

    private fun inTheDialog(text: String) = hasText(text) and hasClickAction() and hasAnyAncestor(isDialog())

    private fun typeNumber(number: String) {
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextClearance()
        composeRule.onNodeWithTag(CARD_NUMBER_TAG).performTextInput(number)
    }

    private val back = SystemBack(composeRule)

    /** The view the screen is composed in, to send it window insets. */
    private var hostView: android.view.View? = null

    private fun setScreen(route: CardForm, camera: FakePhotoCamera = FakePhotoCamera(available = false), fontScale: Float = 1f) {
        val viewModel = CardFormViewModel(
            SavedStateHandle(route = route),
            stores,
            cards,
            Clock.fixed(SOME_INSTANT, ZoneOffset.UTC),
            photos,
        )
        val directions = CardFormDirections(toCard = { id, color -> opened += id to color }, toBack = { backs++ })
        composeRule.setContent {
            hostView = LocalView.current
            back.capture()
            WithFontScale(fontScale) {
                CardFormScreen(
                    directions = directions,
                    viewModel = viewModel,
                    // The system picker, answered at once with PICKED.
                    photoPicker = { onPicked -> PicturePicker { onPicked(PICKED) } },
                    photoCamera = { onResult -> camera.also { it.onResult = onResult } },
                )
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_noTextIsClippedOrOverlaps() { // #108; Robolectric's default screen is 320dp wide
        setScreen(CardForm("ruled"), fontScale = 2f)
        composeRule.onNodeWithText("Barcode: Code 128").performScrollTo().performClick() // the open selector too (#187)
        composeRule.onNodeWithText("QR code").performScrollTo()

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_showPhotoOnMyCards_isNotClippedAndDoesNotOverlap() { // #184, and on widget #185
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store, number = "12345674", frontPhotoPath = "front"))
        photos.stored += "front"
        setScreen(CardForm("ruled", cardId = cardId(1)), fontScale = 2f)
        composeRule.onNodeWithText(SHOW_PHOTO_ON_WIDGET).performScrollTo()
        composeRule.onNodeWithText(SHOW_PHOTO_ON_LIST).assertIsDisplayed()

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    private companion object {
        val PICKED: Uri = Uri.parse("content://media/picker/0/1")
        const val SHOW_PHOTO_ON_LIST = "Show photo on My Cards"
        const val SHOW_PHOTO_ON_LIST_HU = "Fotó mutatása a Kártyáim között"
        const val SHOW_PHOTO_ON_WIDGET = "Show photo on widget"
        const val SHOW_PHOTO_ON_WIDGET_HU = "Fotó mutatása a widgeten"
        const val CAMERA_NEEDED = "LoyScan needs the camera to take a photo of your card."
        const val CAMERA_TURNED_OFF = "Camera access is turned off for LoyScan. You can allow it in the app's settings."
    }
}
