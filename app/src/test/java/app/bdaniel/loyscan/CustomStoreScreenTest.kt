package app.bdaniel.loyscan

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.navigation.testing.invoke
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.unit.dp
import app.bdaniel.loyscan.ui.STORE_LOGO_PREVIEW_TAG
import org.robolectric.annotation.GraphicsMode
import app.bdaniel.loyscan.testing.WithFontScale
import app.bdaniel.loyscan.testing.assertTextFitsAndDoesNotOverlap
import androidx.compose.ui.test.assert
import app.bdaniel.loyscan.ui.CARD_TILE_LOGO_TAG
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.performTextClearance
import app.bdaniel.loyscan.testing.SystemBack
import app.bdaniel.loyscan.ui.LEAVE_FORM_DIALOG_TAG
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextInput
import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import app.bdaniel.loyscan.testing.writeSolidPng
import app.bdaniel.loyscan.ui.LogoSearch
import app.bdaniel.loyscan.ui.PHOTO_CROP_FRAME_TAG
import app.bdaniel.loyscan.ui.PHOTO_CROP_TAG
import app.bdaniel.loyscan.ui.scanner.PicturePicker
import kotlin.math.abs
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import app.bdaniel.loyscan.di.CardPhotosModule
import app.bdaniel.loyscan.di.ImageLoaderEntryPoint
import app.bdaniel.loyscan.testing.FakeCardPhotos
import app.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import app.bdaniel.loyscan.testing.centrePixel
import app.bdaniel.loyscan.testing.pixelOnceDrawn
import app.bdaniel.loyscan.testing.writeOnePixelPng
import dagger.hilt.android.EntryPointAccessors
import org.robolectric.shadows.ShadowLooper
import java.io.File
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.testing.FakeLoyaltyCardRepository
import app.bdaniel.loyscan.testing.FakeStoreRepository
import app.bdaniel.loyscan.testing.ShownTexts
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.cardId
import app.bdaniel.loyscan.testing.SOME_INSTANT
import app.bdaniel.loyscan.testing.aStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import app.bdaniel.loyscan.ui.BACKGROUND_REMOVAL_TAG
import app.bdaniel.loyscan.ui.BACKGROUND_PREVIEW_TAG
import app.bdaniel.loyscan.data.photos.LogoPicture
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.domain.cardnumber.CheckDigitAlgorithm
import java.time.Clock
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class CustomStoreScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val stores = FakeStoreRepository()
    private val cards = FakeLoyaltyCardRepository()
    private val photos = FakeCardPhotos()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val logoScreens = mutableListOf<String>()

    /** A text drawn in the logo slot's preview, not in the name field. Its node merges them: read the unmerged tree. */
    private fun inThePreview(text: String) = hasText(text) and hasAnyAncestor(hasTestTag(STORE_LOGO_PREVIEW_TAG))

    /** The store's logo in the logo slot's preview, drawn as a tile draws it (#192). */
    private val previewLogo = hasTestTag(CARD_TILE_LOGO_TAG) and hasAnyAncestor(hasTestTag(STORE_LOGO_PREVIEW_TAG))
    private val scanned = mutableListOf<String>()
    private val usedStores = mutableListOf<String>()
    private val picked: Uri = Uri.parse("content://media/picker/0/1")
    private val searches = mutableListOf<String>()
    private val passedOverOnUse = mutableListOf<List<String>>()
    private val passedOverOnCreate = mutableListOf<List<String>>()

    // A catalogue store whose rule reads 12345674: 8 digits, the last a Luhn check digit.
    private val ruledStore = aStore(
        id = "ruled",
        name = "Ruled Store",
        cardNumberRule = CardNumberRule(
            id = "example",
            format = BarcodeFormat.CODE_128,
            minLength = 8,
            maxLength = 8,
            checkDigit = CardNumberRule.CheckDigit(CheckDigitAlgorithm.LUHN, CardNumberRule.CheckDigit.Mode.VERIFY),
        ),
    )
    private var backs = 0

    @Test
    fun create_isDisabledUntilTheStoreHasAName() {
        setScreen()

        composeRule.onNodeWithText("Create").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithText("Create").performScrollTo().assertIsEnabled()
    }

    @Test
    fun theFirstColour_isPickedAtFirst() {
        setScreen()

        composeRule.onNodeWithContentDescription("Blue") // COLORS[0]
            .assertIsSelected()
        composeRule.onNodeWithContentDescription("Red") // COLORS[1]
            .assertIsNotSelected()
    }

    @Test
    fun everyColourSwatch_isAtLeast48dpSquare() { // #246: the minimum touch target
        setScreen()

        val colours = listOf("Blue", "Red", "Green", "Orange", "Purple", "Teal", "Brown", "Grey", "White", "Black")
        // Every swatch is one of these: a colour added to the palette must be listed here, and so is measured.
        composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasContentDescription("", substring = true))
            .assertCountEquals(colours.size)
        colours.forEach { colour ->
            val swatch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasContentDescriptionExactly(colour)
            composeRule.onAllNodes(swatch).assertCountEquals(1)
            composeRule.onNode(swatch).performScrollTo()
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasContentDescriptionExactly("Blue"))
            .assertIsSelected()
    }

    @Test
    fun theColours_endWithWhiteAndBlack_andCreatingAStoreInBlackSavesIt() { // #340
        setScreen()
        val swatches = composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription].single() }

        assertThat(swatches).containsExactly("Blue", "Red", "Green", "Orange", "Purple", "Teal", "Brown", "Grey", "White", "Black").inOrder()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithContentDescription("Black").performScrollTo().performClick()
        composeRule.onNodeWithText("Create").performScrollTo().performClick()

        composeRule.runOnIdle { assertThat(stores.stores.value.single().color).isEqualTo("#000000") }
    }

    @Test
    fun editingAStoreInWhite_showsWhiteChosen() { // #340
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", color = "#FFFFFF", isCustom = true))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithContentDescription("White").performScrollTo().assertIsSelected()
        composeRule.onNodeWithContentDescription("Blue").assertIsNotSelected()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theWhiteAndBlackSwatches_areNamed() { // #340
        setScreen()

        composeRule.onNodeWithContentDescription("Fehér").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Fekete").performScrollTo().assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    @Config(qualifiers = "+xxhdpi") // 1dp is 3px, so the outline is pixels wide, not blended
    fun onALightTheme_theWhiteSwatchIsOutlined_theRedOneIsNot() { // #340: white would vanish into the form
        setScreen()

        assertThat(swatchEdge("White")).isEqualTo(lightColorScheme().outline)
        assertThat(swatchEdge("Red")).isEqualTo(Color(0xFFC62828))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    @Config(qualifiers = "+xxhdpi") // 1dp is 3px, so the outline is pixels wide, not blended
    fun onADarkTheme_theBlackSwatchIsOutlined_theWhiteOneIsNot() { // #340
        setScreen(colors = darkColorScheme())

        assertThat(swatchEdge("Black")).isEqualTo(darkColorScheme().outline)
        assertThat(swatchEdge("White")).isEqualTo(Color.White)
    }

    /** A pixel inside the swatch's 40dp circle at its left, halfway down, 4dp in from its 48dp target: in its outline. */
    private fun swatchEdge(name: String): Color =
        composeRule.onNodeWithContentDescription(name).performScrollTo().captureToImage().toPixelMap()
            .let { it[4 * 3 + 1, it.height / 2] }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    @Config(qualifiers = "+xxhdpi") // 1dp is 3px, so the outline is pixels wide, not blended
    fun onALightTheme_aWhiteStoresLogoPreviewIsOutlined() { // #340
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", color = "#FFFFFF", isCustom = true))
        setScreen(CustomStore("custom"))

        val preview = composeRule.onNodeWithTag(STORE_LOGO_PREVIEW_TAG).performScrollTo().captureToImage().toPixelMap()
        assertThat(preview[1, preview.height / 2]).isEqualTo(lightColorScheme().outline)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    @Config(qualifiers = "+xxhdpi") // 1dp is 3px, so the outline is pixels wide, not blended
    fun onALightTheme_theRemoveBackgroundPreview_onWhite_isOutlined() { // #340
        setScreen(CustomStore(manualEntry = true))
        holdALogoOnWhite()
        composeRule.onNodeWithContentDescription("White").performScrollTo().performClick()

        composeRule.onNodeWithText("Remove background").performScrollTo().performClick()

        val preview = composeRule.onNodeWithTag(BACKGROUND_PREVIEW_TAG).captureToImage().toPixelMap()
        assertThat(preview[1, preview.height / 2]).isEqualTo(lightColorScheme().outline)
    }

    @Test
    fun aTapInASwatchsCorner_choosesIt() { // #246: the whole 48dp square is the target, not only a circle inside it
        setScreen()
        val red = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasContentDescriptionExactly("Red")

        composeRule.onNode(red).performScrollTo().performTouchInput { click(Offset(1f, 1f)) }

        composeRule.onNode(red).assertIsSelected()
    }

    @Test
    fun theNewStoreForm_asksForNoBarcodeType() { // #187: the card form asks for it
        setScreen()

        composeRule.onNodeWithText("Create").performScrollTo()
        composeRule.onNodeWithText("Barcode for typed numbers").assertDoesNotExist()
        composeRule.onNodeWithText("Code 128").assertDoesNotExist()
        composeRule.onNodeWithText("A scanned card keeps the barcode it was scanned in.").assertDoesNotExist()
    }

    @Test
    fun theEditStoreForm_asksForNoBarcodeType() { // #187
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true, defaultBarcodeFormat = BarcodeFormat.EAN_13))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithText("Change logo").performScrollTo()
        composeRule.onNodeWithText("Barcode for typed numbers").assertDoesNotExist()
        composeRule.onNodeWithText("EAN-13").assertDoesNotExist()
    }

    @Test
    fun creatingAStore_savesItWithTheChosenColour_inCode128_andOpensItsCardForm() { // Code 128: #187
        setScreen()
        val color = CustomStoreViewModel.COLORS[3]

        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithContentDescription("Orange").performClick() // COLORS[3]
        composeRule.onNodeWithText("Create").performScrollTo().performClick()

        composeRule.runOnIdle {
            val saved = stores.stores.value.single()
            assertThat(saved.name).isEqualTo("My Shop")
            assertThat(saved.color).isEqualTo(color.hex)
            assertThat(saved.defaultBarcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
            assertThat(scanned).containsExactly(saved.id)
        }
    }

    @Test
    fun aFailedCreate_saysSo() {
        stores.addFailure = IllegalStateException("insert failed")
        setScreen()

        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithText("Create").performScrollTo().performClick()

        composeRule.onNodeWithText("The store couldn't be saved. Try again.").performScrollTo().assertIsDisplayed()
        assertThat(scanned).isEmpty()
    }

    @Test
    fun back_goesBack() {
        setScreen()

        composeRule.onNodeWithContentDescription("Back").performClick()

        assertThat(backs).isEqualTo(1)
    }

    @Test
    fun editingAStore_showsItsValues_andSavingItReturns() { // #53
        stores.stores.value = listOf(
            aStore(id = "custom", name = "My Shop", color = CustomStoreViewModel.COLORS[2].hex, isCustom = true, defaultBarcodeFormat = BarcodeFormat.QR_CODE),
        )
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithText("Edit store").assertIsDisplayed()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).assert(hasText("My Shop"))
        composeRule.onNodeWithContentDescription("Green") // COLORS[2]
            .assertIsSelected()
        composeRule.onNodeWithText("Create").assertDoesNotExist()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("2")
        composeRule.onNodeWithText("Save").performScrollTo().performClick()

        composeRule.runOnIdle {
            val saved = stores.stores.value.single()
            assertThat(saved.name).isEqualTo("2My Shop") // typed where the cursor starts
            assertThat(saved.defaultBarcodeFormat).isEqualTo(BarcodeFormat.QR_CODE) // its own type, not asked (#187)
            assertThat(backs).isEqualTo(1)
            assertThat(scanned).isEmpty()
        }
    }

    @Test
    fun editingAStoreThatIsGone_saysSo_withoutAForm() { // #53
        setScreen(CustomStore("gone"))

        composeRule.onNodeWithText("This store is no longer available.").assertIsDisplayed()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun deletingAStore_saysHowManyCardsGoWithIt_andReturnsOnceDeleted() { // #53
        val store = aStore(id = "custom", name = "My Shop", isCustom = true)
        stores.stores.value = listOf(store)
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store), aLoyaltyCard(id = cardId(2), store = store))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithContentDescription("Delete").performClick()

        composeRule.onNodeWithText("Delete My Shop?").assertIsDisplayed()
        composeRule.onNodeWithText("Its 2 cards are deleted with it.").assertIsDisplayed()
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.runOnIdle {
            assertThat(stores.stores.value).isEmpty()
            assertThat(backs).isEqualTo(1)
        }
    }

    @Test
    fun theDeleteDialog_namesTheStoreAsSaved_notAnUnsavedRename() { // #53
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput(" Renamed")
        composeRule.onNodeWithContentDescription("Delete").performClick()

        composeRule.onNodeWithText("Delete My Shop?").assertIsDisplayed()
    }

    @Test
    fun deletingAStoreWithOneCard_saysSo() { // #53
        val store = aStore(id = "custom", name = "My Shop", isCustom = true)
        stores.stores.value = listOf(store)
        cards.cards.value = listOf(aLoyaltyCard(store = store))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithContentDescription("Delete").performClick()

        composeRule.onNodeWithText("Its card is deleted with it.").assertIsDisplayed()
    }

    @Test
    fun deletingAStoreWithoutCards_saysSo_andCancelKeepsIt() { // #53
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("It has no cards.").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithText("Delete My Shop?").assertDoesNotExist()
        composeRule.runOnIdle {
            assertThat(stores.stores.value).hasSize(1)
            assertThat(backs).isEqualTo(0)
        }
    }

    @Test
    fun aDeleteThatFails_saysSo_inTheDialog() { // #53
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true))
        stores.deleteFailure = IllegalStateException("delete failed")
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete").performClick()

        composeRule.onNodeWithText("The store couldn't be deleted. Try again.").assertIsDisplayed()
        composeRule.runOnIdle { assertThat(backs).isEqualTo(0) }
    }

    @Test
    fun editingAStoreWithALogo_showsItInTheLogoSlot() { // #151
        givenACustomStoreWithALogo()
        setScreen(CustomStore("custom"))
        waitForAnImageToLoad()

        composeRule.onNodeWithText("Logo").performScrollTo().assertIsDisplayed()
        composeRule.onNode(previewLogo, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(STORE_LOGO_PREVIEW_TAG).assert(hasContentDescriptionExactly("My Shop")) // #192: as a tile is read
        composeRule.onNode(inThePreview("MS"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun editingAStoreWithoutALogo_showsTheInitialsOfItsNameInTheLogoSlot_asTyped() { // #151: the form's name; #192: initials
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true))
        setScreen(CustomStore("custom"))

        composeRule.onNode(inThePreview("MS"), useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNode(inThePreview("My Shop"), useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("Big Deal")
        composeRule.onNode(inThePreview("BD"), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag(STORE_LOGO_PREVIEW_TAG).assert(hasContentDescriptionExactly("Big Deal"))
        composeRule.onNode(previewLogo, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun changeLogo_opensTheStoresLogoScreen() { // #151
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithText("Change logo").performScrollTo().performClick()

        assertThat(logoScreens).containsExactly("custom")
    }

    @Test
    fun theNewStoreForm_hasALogoSlot_withChooseImageAndFindALogoOnline() { // #188
        setScreen(CustomStore(manualEntry = true))

        composeRule.onNodeWithText("Logo").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(STORE_LOGO_PREVIEW_TAG).assertExists()
        composeRule.onNodeWithText("Choose image").performScrollTo().assertIsEnabled()
        composeRule.onNodeWithText("Find a logo online").assertExists()
        composeRule.onNodeWithText("Change logo").assertDoesNotExist() // the edit form's: the logo screen needs a saved store
        composeRule.onNodeWithText("Remove logo").assertDoesNotExist()
    }

    @Test
    fun chooseImage_opensASquareCrop_cropHoldsTheLogo_andRemoveDeletesIt() { // #188
        setScreen(CustomStore(manualEntry = true))

        composeRule.onNodeWithText("Choose image").performScrollTo().performClick()
        val frame = composeRule.onNodeWithTag(PHOTO_CROP_FRAME_TAG).fetchSemanticsNode().size
        assertThat(abs(frame.width - frame.height)).isAtMost(1)
        composeRule.onNodeWithText("Crop").performClick()

        composeRule.onNodeWithTag(PHOTO_CROP_TAG).assertDoesNotExist()
        assertThat(photos.croppedLogos.map { it.first }).containsExactly("staged-1")
        composeRule.onNodeWithText("Remove logo").performScrollTo().performClick()
        composeRule.runOnIdle { assertThat(photos.stored).doesNotContain("logo-1") }
        composeRule.onNodeWithText("Remove logo").assertDoesNotExist()
    }

    @Test
    fun aPictureThatCantBeUsed_saysSo() { // #188
        photos.importFailure = java.io.IOException("unreadable")
        setScreen(CustomStore(manualEntry = true))

        composeRule.onNodeWithText("Choose image").performScrollTo().performClick()

        composeRule.onNodeWithText("The picture couldn't be used. Try again.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun findALogoOnline_searchesForTheTypedName_andWaitsForAName() { // #188: it searches for "<name> logo"
        setScreen(CustomStore(manualEntry = true))
        composeRule.onNodeWithText("Find a logo online").performScrollTo().assertIsNotEnabled()

        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithText("Find a logo online").performScrollTo().performClick()

        assertThat(searches).containsExactly("My Shop")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real pixels
    fun thePreview_drawsTheHeldLogo_asCreateWillSaveIt_forTheColourChosen() { // #188, #240
        // Light grey shows on the first colour, blue (3.74:1), and blends into orange (1.69:1), where the contrast check
        // draws it in black (CustomStoreViewModelTest works the figures).
        val grey = 0xFFC0C0C0.toInt()
        File(context.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("logo-1").writeSolidPng(grey)
        photos.logoPixels["logo-1"] = IntArray(4) { grey }
        setScreen(CustomStore(manualEntry = true))
        composeRule.onNodeWithText("Choose image").performScrollTo().performClick()
        composeRule.onNodeWithText("Crop").performClick()

        assertThat(composeRule.pixelOnceDrawn(previewLogo, Color(grey)) { it.centrePixel() }).isEqualTo(Color(grey))

        composeRule.onNodeWithContentDescription("Orange").performScrollTo().performClick()

        assertThat(composeRule.pixelOnceDrawn(previewLogo, Color.Black) { it.centrePixel() }).isEqualTo(Color.Black)
    }

    @Test
    fun backWithALogoHeld_asksFirst_andDiscardDeletesIt() { // #188, #209
        setScreen(CustomStore(manualEntry = true))
        composeRule.onNodeWithText("Choose image").performScrollTo().performClick()
        composeRule.onNodeWithText("Crop").performClick()

        back.onTheScreen()
        composeRule.onNode(hasText("Discard this store?") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(inTheDialog("Discard")).performClick()

        composeRule.runOnIdle {
            assertThat(backs).isEqualTo(1)
            assertThat(photos.stored).doesNotContain("logo-1")
        }
    }

    @Test
    fun backWithTheCropOpen_cancelsTheCrop_andDeletesThePicture() { // #188: as on the logo screen
        setScreen(CustomStore(manualEntry = true))
        composeRule.onNodeWithText("Choose image").performScrollTo().performClick()

        back.onTheScreen()

        composeRule.onNodeWithTag(PHOTO_CROP_TAG).assertDoesNotExist()
        composeRule.runOnIdle {
            assertThat(backs).isEqualTo(0)
            assertThat(photos.stored).doesNotContain("staged-1")
        }
    }

    @Test
    fun useStore_withALogoHeld_deletesIt() { // #188: the store used keeps its own logo
        stores.stores.value = listOf(ruledStore)
        setScreen(CustomStore(scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        composeRule.onNodeWithText("Choose image").performScrollTo().performClick()
        composeRule.onNodeWithText("Crop").performClick()

        composeRule.onNodeWithText("Use Ruled Store").performScrollTo().performClick()

        composeRule.runOnIdle {
            assertThat(usedStores).containsExactly("ruled")
            assertThat(photos.stored).doesNotContain("logo-1")
        }
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theNewStoresLogoSlot_isTranslated() { // #188
        setScreen(CustomStore(manualEntry = true))
        composeRule.onNodeWithText("Kép kiválasztása").performScrollTo().performClick()
        composeRule.onNodeWithText("Kivágás").performClick()
        val shown = ShownTexts(composeRule)
        shown.collect()

        shown.assertSeen("Logó")
        shown.assertSeen("Kép kiválasztása")
        shown.assertSeen("Logó keresése az interneten")
        shown.assertSeen("Logó eltávolítása")
        shown.assertEveryTextIsTranslated()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_theNewStoresLogoSlot_fits() { // #188
        setScreen(CustomStore(manualEntry = true), fontScale = 2f)
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("Corner Shop And Bakery")
        composeRule.onNodeWithText("Choose image").performScrollTo().performClick()
        composeRule.onNodeWithText("Crop").performClick()

        composeRule.onNodeWithText("Remove logo").assertExists()
        composeRule.assertTextFitsAndDoesNotOverlap(fitsByDesign = setOf("CS"))
    }

    @Test
    fun aStoreThatIsGone_hasNoLogoSlot() { // #151
        setScreen(CustomStore("gone"))

        composeRule.onNodeWithText("This store is no longer available.").assertIsDisplayed()
        composeRule.onNodeWithText("Change logo").assertDoesNotExist()
        composeRule.onNodeWithTag(STORE_LOGO_PREVIEW_TAG).assertDoesNotExist()
    }

    @Test
    fun aScan_isShownOnTheNewStoreForm_withItsNumberAndType() { // #188
        setScreen(CustomStore(scannedContent = "5901234123457", scannedFormat = BarcodeFormat.EAN_13))

        composeRule.onNodeWithText("Scanned · 5901234123457 · EAN-13").assertIsDisplayed()
        composeRule.onNodeWithText("Number entered by hand").assertDoesNotExist()
    }

    @Test
    fun aNumberToTypeByHand_isSaidOnTheNewStoreForm() { // #188
        setScreen(CustomStore(manualEntry = true))

        composeRule.onNodeWithText("Number entered by hand").assertIsDisplayed()
        composeRule.onNodeWithText("Scanned", substring = true).assertDoesNotExist()
    }

    @Test
    fun aScanACatalogueStoreReads_saysItLooksLikeItsCard_andUseOpensThatStoresCardForm() { // #188
        stores.stores.value = listOf(ruledStore)
        setScreen(CustomStore(scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))

        composeRule.onNodeWithText("This looks like a Ruled Store card").assertIsDisplayed()
        composeRule.onNodeWithText("Use Ruled Store").performClick()

        composeRule.runOnIdle { assertThat(usedStores).containsExactly("ruled") }
    }

    @Test
    fun aScanACatalogueStoreReads_stillLetsTheStoreBeCreated() { // #188
        stores.stores.value = listOf(ruledStore)
        setScreen(CustomStore(scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("My Shop")

        composeRule.onNodeWithText("Create").performScrollTo().assertIsEnabled().performClick()

        composeRule.runOnIdle {
            assertThat(scanned).containsExactly(stores.stores.value.single { it.isCustom }.id)
            assertThat(usedStores).isEmpty()
        }
    }

    @Test
    fun aNumberToTypeByHand_offersNoStore() { // #188
        stores.stores.value = listOf(ruledStore)
        setScreen(CustomStore(manualEntry = true))

        composeRule.onNodeWithText("This looks like", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Use Ruled Store").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theScanSuggestion_isTranslated() { // #188
        stores.stores.value = listOf(ruledStore)
        setScreen(CustomStore(scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))
        val shown = ShownTexts(composeRule)
        shown.collect()

        shown.assertSeen("Úgy tűnik, ez egy Ruled Store kártya")
        shown.assertSeen("Ruled Store használata")
        shown.assertEveryTextIsTranslated("12345674")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_aSuggestedStoreWithALongName_fits() { // #188
        stores.stores.value = listOf(ruledStore.copy(name = "Corner Shop And Bakery Of The Old Town"))
        setScreen(CustomStore(scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128), fontScale = 2f)

        composeRule.onNodeWithText("Use Corner Shop And Bakery Of The Old Town").assertExists()
        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    fun aNameEqualToAStoresName_saysItIsListed_useOpensItsCardForm_andCreateStillWorks() { // #188
        stores.stores.value = listOf(aStore(id = "tesco", name = "Tesco"))
        setScreen(CustomStore(manualEntry = true))
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("tesco")

        composeRule.onNodeWithText("Tesco is already in the store list").assertIsDisplayed()
        composeRule.onNodeWithText("Create").performScrollTo().assertIsEnabled()
        composeRule.onNodeWithText("Use Tesco").performScrollTo().performClick()

        composeRule.runOnIdle { assertThat(usedStores).containsExactly("tesco") }
    }

    @Test
    fun aNameOtherThanAnyStores_saysNothingIsListed() { // #188
        stores.stores.value = listOf(aStore(id = "tesco", name = "Tesco"))
        setScreen(CustomStore(manualEntry = true))
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("Tesco Express")

        composeRule.onNodeWithText("already in the store list", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Use Tesco").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theNameHint_isTranslated() { // #188
        stores.stores.value = listOf(aStore(id = "tesco", name = "Tesco"))
        setScreen(CustomStore(manualEntry = true))
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("tesco")
        val shown = ShownTexts(composeRule)
        shown.collect()

        shown.assertSeen("Tesco már szerepel a boltok között")
        shown.assertSeen("Tesco használata")
        shown.assertEveryTextIsTranslated("tesco", "T") // the logo slot's initial (#188)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_aNameHintForALongName_fits() { // #188
        stores.stores.value = listOf(aStore(id = "long", name = "Corner Shop And Bakery Of The Old Town"))
        setScreen(CustomStore(manualEntry = true), fontScale = 2f)
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("corner shop and bakery of the old town")

        composeRule.onNodeWithText("Use Corner Shop And Bakery Of The Old Town").assertExists()
        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    fun useOrCreate_passOverTheOtherSuggestedStores() { // #188: the card form doesn't suggest them again
        stores.stores.value = listOf(ruledStore, ruledStore.copy(id = "other", name = "Other Ruled"))
        setScreen(CustomStore(scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128))

        composeRule.onNodeWithText("Use Ruled Store").performClick()
        composeRule.runOnIdle { assertThat(passedOverOnUse).containsExactly(listOf("other")) }

        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("My Shop")
        composeRule.onNodeWithText("Create").performScrollTo().performClick()
        composeRule.runOnIdle { assertThat(passedOverOnCreate).containsExactly(listOf("other", "ruled")) }
    }

    @Test
    fun theEditForm_showsNoScanLine() { // #188
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).assertExists()
        composeRule.onNodeWithText("Scanned", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Number entered by hand").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theScanLine_isTranslated() { // #188
        setScreen(CustomStore(scannedContent = "5901234123457", scannedFormat = BarcodeFormat.EAN_13))
        val shown = ShownTexts(composeRule)
        shown.collect()

        shown.assertSeen("Beolvasva · 5901234123457 · EAN-13")
        shown.assertEveryTextIsTranslated("5901234123457")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theByHandLine_isTranslated() { // #188
        setScreen(CustomStore(manualEntry = true))
        val shown = ShownTexts(composeRule)
        shown.collect()

        shown.assertSeen("Kézzel megadott szám")
        shown.assertEveryTextIsTranslated()
    }

    @Test
    fun aNewStore_hasNoDeleteAction() { // #53
        setScreen()

        composeRule.onNodeWithContentDescription("Delete").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_everyTextOnTheNewStoreForm_isTranslated() { // #72
        stores.addFailure = IllegalStateException("insert failed")
        setScreen()
        val shown = ShownTexts(composeRule)
        shown.collect()

        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithText("Létrehozás").performScrollTo().performClick()
        shown.collect()

        shown.assertSeen(
            "Új bolt", "Vissza", "Bolt neve", "Szín", "Kék", "Szürke", "Nem sikerült menteni a boltot. Próbáld újra.",
            "Létrehozás",
        )
        shown.assertEveryTextIsTranslated("My Shop", "MS") // #188: the logo slot's initials of the name
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_everyTextOnTheEditForm_andItsDeleteDialog_isTranslated() { // #72
        val store = aStore(id = "custom", name = "My Shop", isCustom = true)
        stores.stores.value = listOf(store)
        cards.cards.value = listOf(aLoyaltyCard(id = cardId(1), store = store), aLoyaltyCard(id = cardId(2), store = store))
        setScreen(CustomStore("custom"))
        val shown = ShownTexts(composeRule)
        shown.collect()

        composeRule.onNodeWithText("Logó módosítása").performScrollTo()
        shown.collect()
        composeRule.onNodeWithContentDescription("Törlés").performClick()
        shown.collect()
        stores.deleteFailure = IllegalStateException("delete failed")
        composeRule.onNode(hasText("Törlés") and hasAnyAncestor(isDialog())).performClick()
        shown.collect()

        shown.assertSeen(
            "Bolt szerkesztése", "Mentés", "Törlés", "Törlöd ezt a boltot: My Shop?", "Logó", "Logó módosítása",
            "A hozzá tartozó 2 kártya is törlődik vele.", "Mégse", "Nem sikerült törölni a boltot. Próbáld újra.",
        )
        shown.assertEveryTextIsTranslated("My Shop", "MS") // its initials in the logo slot (#192)
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_deletingAStoreWithOneCard_saysSo() { // #72
        val store = aStore(id = "custom", name = "My Shop", isCustom = true)
        stores.stores.value = listOf(store)
        cards.cards.value = listOf(aLoyaltyCard(store = store))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithContentDescription("Törlés").performClick()

        composeRule.onNodeWithText("A kártyája is törlődik vele.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_deletingAStoreWithoutCards_saysSo() { // #72
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true))
        setScreen(CustomStore("custom"))

        composeRule.onNodeWithContentDescription("Törlés").performClick()

        composeRule.onNodeWithText("Nincs hozzá kártya.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_editingAStoreThatIsGone_saysSo() { // #72
        setScreen(CustomStore("gone"))

        composeRule.onNodeWithText("Ez a bolt már nem létezik.").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_noTextIsClippedOrOverlaps() { // #108; Robolectric's default screen is 320dp wide
        setScreen(fontScale = 2f)

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_aLongScanLine_fits() { // #188: a scan's number has no length limit and may have no spaces
        setScreen(CustomStore(scannedContent = "010950110102091710ABCDEFGHIJKLMNOPQRST", scannedFormat = BarcodeFormat.GS1_128), fontScale = 2f)

        composeRule.onNodeWithText("Scanned", substring = true).assertExists()
        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_theEditFormsTextIncludingItsLogoSlot_fits() { // #151
        stores.stores.value = listOf(aStore(id = "custom", name = "Corner Shop And Bakery", isCustom = true))
        setScreen(CustomStore("custom"), fontScale = 2f)

        composeRule.onNodeWithText("Change logo").assertExists()
        composeRule.assertTextFitsAndDoesNotOverlap(fitsByDesign = setOf("CS")) // the slot's initials shrink to fit, as on a tile (#192)
    }

    @Test
    fun editingAStore_systemBackWithAChange_asksToSaveChanges_andBackInTheDialogKeepsEditing() { // #209
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true))
        setScreen(CustomStore("custom"))
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("My Gym")

        back.onTheScreen()

        composeRule.onNode(hasText("Save changes?") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(inTheDialog("Discard")).assertIsDisplayed()
        composeRule.onNode(inTheDialog("Save")).assertIsDisplayed()
        back.inTheDialog()
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).assert(hasText("My Gym"))
        assertThat(backs).isEqualTo(0)
    }

    @Test
    fun creatingAStore_theBackArrowWithAName_asksToDiscardTheStore_andDiscardLeavesWithoutSaving() { // #209
        setScreen()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNode(hasText("Discard this store?") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(inTheDialog("Discard")).performClick()

        assertThat(backs).isEqualTo(1)
        assertThat(stores.stores.value).isEmpty()
    }

    @Test
    fun theDialogsSave_createsTheStore_andOpensItsCardForm_asCreateDoes() { // #209
        setScreen()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNode(inTheDialog("Save")).performClick()

        composeRule.runOnIdle {
            val saved = stores.stores.value.single()
            assertThat(saved.name).isEqualTo("My Shop")
            assertThat(scanned).containsExactly(saved.id)
            assertThat(backs).isEqualTo(0)
        }
    }

    @Test
    fun theDialogsSave_onAnEdit_savesIt_andGoesBack_asSaveDoes() { // #209
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true))
        setScreen(CustomStore("custom"))
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextReplacement("My Gym")
        back.onTheScreen()

        composeRule.onNode(inTheDialog("Save")).performClick()

        composeRule.runOnIdle {
            assertThat(stores.stores.value.single().name).isEqualTo("My Gym")
            assertThat(backs).isEqualTo(1)
        }
    }

    @Test
    fun aStoreThatCantBeSaved_offersDiscardAndKeepEditing() { // #209: a colour chosen, but no name
        setScreen()
        composeRule.onNodeWithContentDescription("Orange").performClick()

        back.onTheScreen()

        composeRule.onNode(inTheDialog("Save")).assertDoesNotExist()
        composeRule.onNode(inTheDialog("Discard")).assertIsDisplayed()
        composeRule.onNode(inTheDialog("Keep editing")).performClick()
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Orange").assertIsSelected()
        assertThat(backs).isEqualTo(0)
    }

    @Test
    fun aNameTypedAndDeleted_leavesWithoutAsking() { // #209
        setScreen()
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextClearance()

        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNode(isDialog()).assertDoesNotExist()
        assertThat(backs).isEqualTo(1)
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theDialogOnANewStore_isTranslated() { // #209
        setScreen()
        composeRule.onNodeWithContentDescription("Narancs").performClick()
        val shown = ShownTexts(composeRule)

        back.onTheScreen()
        shown.collect()

        shown.assertEveryTextIsTranslated()
        shown.assertSeen("Elveted ezt a boltot?", "Elvetés", "Szerkesztés folytatása")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_theDialogsTextsFit() { // #209
        setScreen(fontScale = 2f)
        composeRule.onNodeWithContentDescription("Orange").performClick()

        back.onTheScreen()

        composeRule.onNode(inTheDialog("Keep editing")).assertIsDisplayed()
        composeRule.assertTextFitsAndDoesNotOverlap(under = hasTestTag(LEAVE_FORM_DIALOG_TAG))
    }

    // Remove background on the held logo (#252 slice 2): the first crop is `logo-1`, read by the cut as white around a
    // brand-coloured middle.

    @Test
    fun aHeldLogo_offersRemoveBackground_andApplyThenUndoBringsItBack() {
        val viewModel = setScreen(CustomStore(manualEntry = true))
        composeRule.onNodeWithText("Remove background").assertDoesNotExist()
        holdALogoOnWhite()

        composeRule.onNodeWithText("Remove background").performScrollTo().performClick()
        composeRule.onNodeWithText("Move the slider until only the logo is left.").assertIsDisplayed()
        composeRule.onNodeWithText("Apply").performClick()

        composeRule.onNodeWithTag(BACKGROUND_REMOVAL_TAG).assertDoesNotExist()
        composeRule.runOnIdle { assertThat(viewModel.state.value.logo).isEqualTo("cut-1") }
        composeRule.onNodeWithText("Undo remove background").performScrollTo().performClick()
        composeRule.runOnIdle {
            assertThat(viewModel.state.value.logo).isEqualTo("logo-1")
            assertThat(photos.stored).containsExactly("logo-1")
        }
        composeRule.onNodeWithText("Undo remove background").assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun removeBackground_opensThePanel_onTheFormsColour() {
        setScreen(CustomStore(manualEntry = true))
        holdALogoOnWhite()
        composeRule.onNodeWithContentDescription("Orange").performScrollTo().performClick()

        composeRule.onNodeWithText("Remove background").performScrollTo().performClick()

        // The logo's white corner is cut, so the form's colour shows there.
        val preview = composeRule.onNodeWithTag(BACKGROUND_PREVIEW_TAG).captureToImage().toPixelMap()
        assertThat(preview[preview.width / 6, preview.height / 6]).isEqualTo(Color(0xFFEF6C00))
    }

    @Test
    fun systemBack_inThePanel_closesIt_withoutAskingToDiscard() {
        setScreen(CustomStore(manualEntry = true))
        holdALogoOnWhite()
        composeRule.onNodeWithText("Remove background").performScrollTo().performClick()

        back.onTheScreen()

        composeRule.onNodeWithTag(BACKGROUND_REMOVAL_TAG).assertDoesNotExist()
        composeRule.onNode(hasText("Discard this store?")).assertDoesNotExist()
        composeRule.runOnIdle {
            assertThat(backs).isEqualTo(0)
            assertThat(photos.stored).containsExactly("logo-1")
        }
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theRemoveBackgroundPanel_andUndo_areTranslated() {
        setScreen(CustomStore(manualEntry = true))
        photos.logos["logo-1"] = LOGO_ON_WHITE
        composeRule.onNodeWithText("Kép kiválasztása").performScrollTo().performClick()
        composeRule.onNodeWithText("Kivágás").performClick()
        val shown = ShownTexts(composeRule)
        composeRule.onNodeWithText("Háttér eltávolítása").performScrollTo().performClick()
        shown.collect()
        composeRule.onNodeWithText("Alkalmaz").performClick()
        composeRule.onNodeWithText("Háttér visszaállítása").performScrollTo()
        shown.collect()

        shown.assertSeen("Háttér eltávolítása", "Tűrés", "Húzd a csúszkát, amíg csak a logó marad.", "Mégse", "Alkalmaz", "Háttér visszaállítása")
        shown.assertEveryTextIsTranslated("10")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_thePanel_andTheSlotWithUndo_fit() {
        setScreen(CustomStore(manualEntry = true), fontScale = 2f)
        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("Corner Shop And Bakery")
        holdALogoOnWhite()
        composeRule.onNodeWithText("Remove background").performScrollTo().performClick()

        composeRule.assertTextFitsAndDoesNotOverlap(under = hasTestTag(BACKGROUND_REMOVAL_TAG))
        composeRule.onNodeWithText("Apply").performClick()
        composeRule.onNodeWithText("Undo remove background").performScrollTo()
        composeRule.assertTextFitsAndDoesNotOverlap(fitsByDesign = setOf("CS"))
    }

    /** Picks a picture and crops it: the form holds `logo-1`, which the cut reads as [LOGO_ON_WHITE]. */
    private fun holdALogoOnWhite() {
        photos.logos["logo-1"] = LOGO_ON_WHITE
        composeRule.onNodeWithText("Choose image").performScrollTo().performClick()
        composeRule.onNodeWithText("Crop").performClick()
    }

    private fun inTheDialog(text: String) = hasText(text) and hasClickAction() and hasAnyAncestor(isDialog())

    private val back = SystemBack(composeRule)

    private fun givenACustomStoreWithALogo() {
        File(context.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("logo").writeOnePixelPng()
        photos.stored += "logo"
        stores.stores.value = listOf(aStore(id = "custom", name = "My Shop", isCustom = true, logo = "logo"))
    }

    private fun waitForAnImageToLoad() {
        val loader = EntryPointAccessors.fromApplication(context, ImageLoaderEntryPoint::class.java).getImageLoader()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { ShadowLooper.idleMainLooper(); (loader.memoryCache?.size ?: 0) > 0 }
    }

    private fun setScreen(
        route: CustomStore = CustomStore(),
        fontScale: Float = 1f,
        colors: ColorScheme = lightColorScheme(), // the default theme's, which the other tests are drawn in
    ): CustomStoreViewModel {
        val viewModel = CustomStoreViewModel(SavedStateHandle(route = route), stores, cards, photos, Clock.fixed(SOME_INSTANT, ZoneOffset.UTC), Dispatchers.Unconfined)
        val directions = CustomStoreDirections(
            onCreated = { id, passedOver -> scanned += id; passedOverOnCreate += passedOver },
            useStore = { id, passedOver -> usedStores += id; passedOverOnUse += passedOver },
            toBack = { backs++ },
            toStoreLogo = { logoScreens += it },
        )
        composeRule.setContent {
            back.capture()
            MaterialTheme(colorScheme = colors) {
                WithFontScale(fontScale) {
                    CustomStoreScreen(
                        directions = directions,
                        viewModel = viewModel,
                        picker = { onPicked -> PicturePicker { onPicked(picked) } },
                        logoSearch = LogoSearch { searches += it },
                    )
                }
            }
        }
        return viewModel
    }

    private companion object {
        /** White around a brand-coloured middle (#252). */
        val LOGO_ON_WHITE = LogoPicture(3, 3, IntArray(9) { if (it == 4) 0xFF336699.toInt() else 0xFFFFFFFF.toInt() })
    }
}
