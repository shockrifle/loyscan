package app.bdaniel.loyscan

import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.ui.STORE_LOGO_PREVIEW_TAG
import app.bdaniel.loyscan.ui.CARD_TILE_LOGO_TAG
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.data.repository.LoyaltyCardRepository
import app.bdaniel.loyscan.data.repository.StoreRepository
import app.bdaniel.loyscan.di.CardPhotosModule
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import app.bdaniel.loyscan.testing.FakePictureReader
import app.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import app.bdaniel.loyscan.testing.aBundle
import app.bdaniel.loyscan.testing.anAppTask
import app.bdaniel.loyscan.testing.aPassFile
import app.bdaniel.loyscan.testing.aPassOf
import app.bdaniel.loyscan.testing.aStoreEntity
import app.bdaniel.loyscan.testing.pickStore
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.domain.cardnumber.CheckDigitAlgorithm
import app.bdaniel.loyscan.testing.writeOnePixelPng
import app.bdaniel.loyscan.ui.scanner.PictureScan
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import javax.inject.Inject

/**
 * A picture shared to LoyScan (#77), or a Wallet pass opened with it (#22, read by the real `ContentPassReader`), end to end: `ShareActivity` started (or reached) by the share (#189), with real Hilt,
 * navigation and Room, and a [FakePictureReader] in place of zxing-cpp (`FakePictureReaderModule`).
 */
@HiltAndroidTest
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
@RunWith(AndroidJUnit4::class)
class ShareToLoyScanTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject
    lateinit var db: AppDatabase

    @Inject
    lateinit var pictureReader: FakePictureReader

    @Inject
    lateinit var stores: StoreRepository

    @Inject
    lateinit var cards: LoyaltyCardRepository

    private var scenario: ActivityScenario<ShareActivity>? = null

    /** The share's own task, as Robolectric numbers every activity's, and another of LoyScan's (#85). */
    private val shareTask = anAppTask(id = 0)
    private val otherTask = anAppTask(id = 7)

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking { db.storeDao().insert(aStoreEntity(name = "Test Store", logo = null)) }
        val activityManager = ApplicationProvider.getApplicationContext<Application>().getSystemService(ActivityManager::class.java)
        shadowOf(activityManager).setAppTasks(listOf(otherTask, shareTask))
    }

    @After
    fun tearDown() {
        scenario?.close()
        photoDirectory().deleteRecursively()
    }

    @Test
    fun sharingAPictureWithABarcode_opensThePicker_andPickingAStoreOpensTheFormWithIt() {
        pictureReader.result = PictureScan.Found(EAN_13_SCAN)

        scenario = ActivityScenario.launch(share())
        waitForText("Choose store")
        composeRule.pickStore("Test Store")

        waitForText("Scanned · ${BarcodeFormat.EAN_13.displayName}")
        composeRule.onNodeWithText("Scan card").assertDoesNotExist()
        assertThat(pictureReader.reads).containsExactly(Uri.parse(PICTURE))
    }

    @Test
    fun aStoreCreatedForAScanAListedStoreReads_getsACardFormThatDoesntSuggestThatStoreAgain() { // #188
        runBlocking { db.storeDao().insert(aStoreEntity(id = "ruled", name = "Ruled Store", logo = null, cardNumberRule = LUHN_8)) }
        pictureReader.result = PictureScan.Found(ScannedBarcode("12345674", BarcodeFormat.CODE_128))
        scenario = ActivityScenario.launch(share())
        waitForText("Choose store")
        composeRule.onNodeWithText("Other card").performClick()
        waitForText("This looks like a Ruled Store card")

        composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
        composeRule.onNodeWithText("Create").performScrollTo().performClick()

        waitForText("Scanned · ${BarcodeFormat.CODE_128.displayName}")
        composeRule.onNodeWithText("It looks like a card from:").assertDoesNotExist()
        composeRule.onNodeWithText("Ruled Store").assertDoesNotExist()
    }

    @Test
    fun backFromThePickerOfAShare_returnsToTheCardList() {
        pictureReader.result = PictureScan.Found(EAN_13_SCAN)
        scenario = ActivityScenario.launch(share())
        waitForText("Choose store")

        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("My Cards")
    }

    @Test
    fun aSharedPictureWithoutABarcode_saysSo_andTheNumberCanBeTypedForAPickedStore() {
        pictureReader.result = PictureScan.NoBarcode
        scenario = ActivityScenario.launch(share())
        waitForText("Enter the number by hand")

        composeRule.onNodeWithText("Enter the number by hand").performClick()
        waitForText("Choose store")
        composeRule.pickStore("Test Store")

        waitForText("Card number")
        composeRule.onNodeWithText("Scan card").assertDoesNotExist()
    }

    @Test
    fun aShareReachingTheOpenLoyScan_keepsItsForm_andOpensInALoyScanOfItsOwn() { // #83
        pictureReader.result = PictureScan.Found(EAN_13_SCAN)
        scenario = ActivityScenario.launch(share())
        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForText("Label (optional)")
        composeRule.onNodeWithText("Label (optional)").performTextInput("Half-filled")

        // A sender's FLAG_ACTIVITY_SINGLE_TOP reaches the open activity even in standard mode.
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, share()) }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Half-filled").assertExists()
        composeRule.onNodeWithText("Choose store").assertDoesNotExist()
        val forwarded = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertThat(forwarded.component?.className).isEqualTo(ShareActivity::class.java.name)
        assertThat(forwarded.sharedPicture()).isEqualTo(Uri.parse(PICTURE))
        assertThat(forwarded.flags and SHARE_IN_A_TASK_OF_ITS_OWN).isEqualTo(SHARE_IN_A_TASK_OF_ITS_OWN)
        assertThat(forwarded.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP).isEqualTo(0)
        assertThat(pictureReader.reads).hasSize(1)
    }

    @Test
    fun recreatingTheActivity_neitherReadsThePictureAgainNorLosesItsBarcode() {
        pictureReader.result = PictureScan.Found(EAN_13_SCAN)
        scenario = ActivityScenario.launch(share())
        waitForText("Choose store")

        scenario!!.recreate()

        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForText("Scanned · ${BarcodeFormat.EAN_13.displayName}")
        assertThat(pictureReader.reads).hasSize(1)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the picture is really decoded, cropped and encoded
    fun sharingAPictureAsAStoreLogo_asksWhichStore_andTheCropMakesItItsLogo() { // #151
        scenario = ActivityScenario.launch(logoShare())
        waitForText("Logo for which store?")
        composeRule.pickStore("Test Store")

        waitForText("Crop")
        composeRule.onNodeWithText("Crop").performClick()

        waitForText("Remove logo")
        composeRule.onNode(hasTestTag(CARD_TILE_LOGO_TAG) and hasAnyAncestor(hasTestTag(STORE_LOGO_PREVIEW_TAG)), useUnmergedTree = true).assertExists()
        val logo = runBlocking { stores.getAll().first().single { it.name == "Test Store" }.logo }
        assertThat(logo).isNotNull()
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("No cards yet", substring = true)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the SVG is really drawn, cropped and encoded
    fun sharingAnSvgAsAStoreLogo_theCropMakesItItsLogo() { // #211
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="100" height="100"><rect width="100" height="100" fill="red"/></svg>"""
        scenario = ActivityScenario.launch(logoShare(svg.toByteArray(), "image/svg+xml"))
        waitForText("Logo for which store?")
        composeRule.pickStore("Test Store")

        waitForText("Crop")
        composeRule.onNodeWithText("Crop").performClick()

        waitForText("Remove logo")
        val logo = runBlocking { stores.getAll().first().single { it.name == "Test Store" }.logo }
        val drawn = BitmapFactory.decodeFile(File(photoDirectory(), logo!!).path)
        assertThat(drawn.getPixel(drawn.width / 2, drawn.height / 2)).isEqualTo(Color.RED)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun recreatingTheActivity_keepsTheStoreQuestion_withoutCopyingThePictureAgain() { // #151
        scenario = ActivityScenario.launch(logoShare())
        waitForText("Logo for which store?")

        scenario!!.recreate()

        waitForText("Logo for which store?")
        assertThat(photoDirectory().listFiles().orEmpty()).hasLength(1)
        assertThat(pictureReader.reads).isEmpty() // not read for a barcode
    }

    @Test
    fun openingAPass_opensThePickerHoldingItsBarcode_withTheStoresItsRuleReads_andBackReturnsToTheList() { // #22
        runBlocking { db.storeDao().insert(aStoreEntity(id = "ruled", name = "Ruled Store", logo = null, cardNumberRule = LUHN_8)) }
        scenario = ActivityScenario.launch(openPass())
        waitForText("Choose store")

        waitForText("Suggested")
        // Under "Suggested", and again in the full list.
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodesWithText("Ruled Store").fetchSemanticsNodes().size == 2 }
        composeRule.onAllNodesWithText("Ruled Store")[0].performClick()
        waitForText("Scanned · ${BarcodeFormat.CODE_128.displayName}")
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("Choose store")
        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("My Cards")
        assertThat(pictureReader.reads).isEmpty() // not read as a picture
    }

    @Test
    fun aFileThatIsNotAPass_saysSo_andTheNumberCanBeTypedForAPickedStore() { // #22
        scenario = ActivityScenario.launch(openPass("not a pass".toByteArray()))
        waitForText("That file isn't a Wallet pass", substring = true)

        composeRule.onNodeWithText("Enter the number by hand").performClick()
        waitForText("Choose store")
        composeRule.pickStore("Test Store")

        waitForText("Card number")
    }

    @Test
    fun aPass_afterTheActivityIsRecreated_keepsItsPicker_andIsNotReadAgain() { // #22
        scenario = ActivityScenario.launch(openPass())
        waitForText("Choose store")

        scenario!!.recreate()

        // The resolver's stream is served once: a second read would find an empty file and say it isn't a pass.
        waitForText("Choose store")
        composeRule.onNodeWithText("That file isn't a Wallet pass", substring = true).assertDoesNotExist()
        composeRule.pickStore("Test Store")
        waitForText("Scanned · ${BarcodeFormat.CODE_128.displayName}")
    }

    @Test
    fun aBundle_listsItsPasses_theTappedOneOpensThePicker_andBackReturnsToTheList_thenTheCards() { // #22 slice 4
        scenario = ActivityScenario.launch(shareBundle())
        waitForText("Second Shop")
        composeRule.onNodeWithText("Gift card").assertExists()

        composeRule.onNodeWithText("Second Shop").performClick()
        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForText("Scanned · ${BarcodeFormat.QR_CODE.displayName}")
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("Choose store")
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("First Shop")
        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("My Cards")
    }

    @Test
    fun aBundle_afterTheActivityIsRecreated_onItsListOrItsPicker_keepsBoth_andIsNotReadAgain() { // #22 slice 4
        scenario = ActivityScenario.launch(shareBundle())
        waitForText("Second Shop")

        scenario!!.recreate()

        // The resolver's stream is served once: a second read would find an empty file and say it isn't a pass.
        waitForText("Second Shop")
        composeRule.onNodeWithText("That file isn't a Wallet pass", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("First Shop").performClick()
        waitForText("Choose store")

        scenario!!.recreate()

        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForText("Scanned · ${BarcodeFormat.CODE_128.displayName}")
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("Choose store")
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("Second Shop")
    }

    @Test
    fun aBundleOfOnePass_opensStraightOnThePicker_andBackReturnsToTheCards() { // #22 slice 4
        scenario = ActivityScenario.launch(shareBundle(aBundle("junk.pkpass" to "junk".toByteArray(), "a.pkpass" to aPassOf("12345674"))))
        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForText("Scanned · ${BarcodeFormat.CODE_128.displayName}")
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("Choose store")
        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("My Cards")
    }

    @Test
    fun aPassReachingTheOpenLoyScan_keepsItsForm_andOpensInALoyScanOfItsOwn() { // #22, as #83
        scenario = ActivityScenario.launch(openPass())
        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForText("Label (optional)")
        composeRule.onNodeWithText("Label (optional)").performTextInput("Half-filled")

        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, openPass()) }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Half-filled").assertExists()
        val forwarded = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertThat(forwarded.component?.className).isEqualTo(ShareActivity::class.java.name)
        assertThat(forwarded.sharedPass()).isEqualTo(Uri.parse(PASS))
        assertThat(forwarded.flags and SHARE_IN_A_TASK_OF_ITS_OWN).isEqualTo(SHARE_IN_A_TASK_OF_ITS_OWN)
    }

    @Test
    fun aPassesNameColourAndLabel_preFillOtherCard_andTheCardIsSavedWithTheLabel() { // #22 slice 2
        val pass = aPassFile(
            """{"barcode":{"format":"PKBarcodeFormatQR","message":"EX-1"},"organizationName":"Example Market",
               "backgroundColor":"rgb(20, 40, 100)","description":"Rewards"}"""
        )
        scenario = ActivityScenario.launch(openPass(pass))
        waitForText("Choose store")

        composeRule.onNodeWithText("Other card").performClick()
        waitForText("Example Market")
        composeRule.onNodeWithText("Create").performScrollTo().performClick()
        waitForText("Rewards")
        composeRule.onNodeWithText("Save").performClick()

        waitForText("Add another") // the saved card's screen
        val card = runBlocking { cards.getAllWithStore().first() }.single()
        assertThat(card.label).isEqualTo("Rewards")
        assertThat(card.store.name).isEqualTo("Example Market")
        assertThat(card.store.color).isEqualTo("#1E5AA8") // rgb(20, 40, 100) is nearest blue in Lab
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the pass's logo is really decoded and stored
    fun aPassesLogo_isTheNewStoresLogo_afterOtherCardAndCreate_andThePassKeepsItsOwn() { // #22 slice 3
        val context = ApplicationProvider.getApplicationContext<Application>()
        val logo = File(context.cacheDir, "logo.png").writeOnePixelPng().readBytes()
        val pass = aPassFile(
            """{"barcode":{"format":"PKBarcodeFormatQR","message":"EX-1"},"organizationName":"Example Market"}""",
            after = listOf("logo.png" to logo),
        )
        scenario = ActivityScenario.launch(openPass(pass))
        waitForText("Choose store")

        composeRule.onNodeWithText("Other card").performClick()
        // The form holds the pass's logo. Its buttons show once its file is found, above Create, so wait for them first.
        waitForText("Remove logo")
        composeRule.onNodeWithText("Create").performScrollTo().performClick()
        waitForTheCardForm() // the new-store form shows the scan too
        composeRule.onNodeWithText("Save").performClick()

        waitForText("Add another") // the saved card's screen
        val store = runBlocking { cards.getAllWithStore().first() }.single().store
        assertThat(store.logo).isNotNull()
        // The store's copy and the pass's own, which the sweep deletes a day later.
        assertThat(photoDirectory().list().orEmpty().toList()).hasSize(2)
        assertThat(File(photoDirectory(), store.logo!!).exists()).isTrue()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aPickedStore_keepsItsOwnLogo_afterAPassWithALogo() { // #22 slice 3: only "Other card" gets it
        runBlocking { db.storeDao().insert(aStoreEntity(id = "own", name = "Own Logo Store", logo = "own-logo")) }
        val context = ApplicationProvider.getApplicationContext<Application>()
        val logo = File(context.cacheDir, "logo.png").writeOnePixelPng().readBytes()
        val pass = aPassFile("""{"barcode":{"format":"PKBarcodeFormatQR","message":"EX-1"}}""", after = listOf("logo.png" to logo))
        scenario = ActivityScenario.launch(openPass(pass))
        waitForText("Choose store")

        composeRule.pickStore("Own Logo Store")
        waitForTheCardForm()
        composeRule.onNodeWithText("Save").performClick()

        waitForText("Add another")
        assertThat(runBlocking { cards.getAllWithStore().first() }.single().store.logo).isEqualTo("own-logo")
    }

    /** A Wallet pass opened with LoyScan (#22), its [file] served by the content resolver: a pass whose Code 128 reads 12345674 by default. */
    @Test
    fun aSharedCardLink_ofAStoreThisPhoneLacks_opensThePreFilledForm_andSavingAddsTheSameCard() { // #25
        // The sender's catalogue store, which this phone's catalogue doesn't have: its rule makes the barcode.
        val rule = CardNumberRule(
            id = "elsewhere", format = BarcodeFormat.CODE_128, minLength = 4, maxLength = 4, prefix = "99",
            display = CardNumberRule.Display(pattern = "## ##"),
        )
        val store = aStore(id = "hu-elsewhere", name = "Elsewhere", color = "#225588", cardNumberRule = rule)
        val link = CardLink.of(
            aLoyaltyCard(store = store, label = "Mine", number = "1234", barcodeFormat = BarcodeFormat.CODE_128, note = "PIN 1"),
        )!!
        scenario = ActivityScenario.launch(openLink(link))
        waitForTheCardForm()
        waitForText("Mine")

        composeRule.onNodeWithText("Save").performClick()

        waitForText("Add another") // the saved card's screen
        val card = runBlocking { cards.getAllWithStore().first() }.single()
        assertThat(card.store.name).isEqualTo("Elsewhere")
        assertThat(card.store.color).isEqualTo("#225588")
        assertThat(card.store.isCustom).isTrue()
        assertThat(card.store.cardNumberRule).isEqualTo(rule)
        assertThat(card.label).isEqualTo("Mine")
        assertThat(card.number).isEqualTo("1234")
        assertThat(card.scannedFormat).isNull()
        assertThat(card.barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
        assertThat(card.barcodeContent).isEqualTo("991234") // worked out by hand: the prefix, then the number
        assertThat(card.displayNumber).isEqualTo("12 34")
        assertThat(card.note).isNull()
    }

    @Test
    fun aSharedCardLink_ofAScannedCard_opensTheFormWithTheScan_andSavingAddsTheSameCard() { // #25
        val store = aStore(id = "0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01", name = "My Gym", color = "#AA0011", isCustom = true)
        val link = CardLink.of(
            aLoyaltyCard(store = store, number = "https://example.com/m/42", scannedFormat = BarcodeFormat.QR_CODE),
        )!!
        scenario = ActivityScenario.launch(openLink(link))
        waitForText("Scanned · ${BarcodeFormat.QR_CODE.displayName}", substring = true)

        composeRule.onNodeWithText("Save").performClick()

        waitForText("Add another")
        val card = runBlocking { cards.getAllWithStore().first() }.single()
        assertThat(card.store.id).isEqualTo("0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01")
        assertThat(card.store.name).isEqualTo("My Gym")
        assertThat(card.number).isEqualTo("https://example.com/m/42")
        assertThat(card.scannedFormat).isEqualTo(BarcodeFormat.QR_CODE)
        assertThat(card.barcodeContent).isEqualTo("https://example.com/m/42")
        assertThat(card.displayNumber).isEqualTo("https://example.com/m/42")
    }

    @Test
    fun aSharedPictureOfACardLinksQrCode_opensThePreFilledForm_andSavingAddsTheSameCard() { // #25 slice 2
        // {"v":1,"store":{"id":"hu-example","custom":false,"name":"Example","color":"#112233","format":"EAN_13",
        // "rule":{"id":"example","format":"CODE_128","minLength":4,"maxLength":4,"prefix":"99"}},"label":"Mine",
        // "number":"1234","barcodeFormat":"CODE_128"}, base64url without padding, encoded by hand outside the app; the
        // picture reader hands it on as a QR code of it, as one of "Show as QR" on another phone would be read.
        val link = "https://bdaniel.app/loyscan/add#" +
            "eyJ2IjoxLCJzdG9yZSI6eyJpZCI6Imh1LWV4YW1wbGUiLCJjdXN0b20iOmZhbHNlLCJuYW1lIjoiRXhhbXBsZSIsImNvbG9yIjoi" +
            "IzExMjIzMyIsImZvcm1hdCI6IkVBTl8xMyIsInJ1bGUiOnsiaWQiOiJleGFtcGxlIiwiZm9ybWF0IjoiQ09ERV8xMjgiLCJtaW5MZW5ndGgi" +
            "OjQsIm1heExlbmd0aCI6NCwicHJlZml4IjoiOTkifX0sImxhYmVsIjoiTWluZSIsIm51bWJlciI6IjEyMzQiLCJiYXJjb2RlRm9ybWF0Ijoi" +
            "Q09ERV8xMjgifQ"
        pictureReader.result = PictureScan.Found(ScannedBarcode(link, BarcodeFormat.QR_CODE))
        scenario = ActivityScenario.launch(share())
        waitForTheCardForm()
        waitForText("Mine")

        composeRule.onNodeWithText("Save").performClick()

        waitForText("Add another")
        val card = runBlocking { cards.getAllWithStore().first() }.single()
        assertThat(card.store.name).isEqualTo("Example")
        assertThat(card.store.color).isEqualTo("#112233")
        assertThat(card.store.isCustom).isTrue() // this phone's catalogue has no "hu-example"
        assertThat(card.label).isEqualTo("Mine")
        assertThat(card.number).isEqualTo("1234")
        assertThat(card.scannedFormat).isNull()
        assertThat(card.barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
        assertThat(card.barcodeContent).isEqualTo("991234") // worked out by hand: the prefix, then the number
        assertThat(card.displayNumber).isEqualTo("1234")
    }

    @Test
    fun backFromASharedCardLinksForm_returnsToTheCardList() { // #25
        val link = CardLink.of(aLoyaltyCard(store = aStore(name = "Test Store"), number = "1234"))!!
        scenario = ActivityScenario.launch(openLink(link))
        waitForTheCardForm()

        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("My Cards")
    }

    @Test
    fun leavingASharedCardLinksForm_ofAStoreThisPhoneLacks_leavesNoStore() { // #349
        val before = runBlocking { stores.getAll().first() }
        val store = aStore(id = "0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01", name = "My Gym", color = "#AA0011", isCustom = true)
        scenario = ActivityScenario.launch(openLink(CardLink.of(aLoyaltyCard(store = store, number = "1234"))!!))
        waitForTheCardForm()
        composeRule.onNodeWithText("My Gym").assertExists() // the form is that store's

        composeRule.onNodeWithContentDescription("Back").performClick()

        waitForText("My Cards")
        assertThat(runBlocking { stores.getAll().first() }).isEqualTo(before)
    }

    @Test
    fun aCardLinkReachingTheOpenLoyScan_keepsItsForm_andOpensInALoyScanOfItsOwn() { // #25, as #83
        val link = CardLink.of(aLoyaltyCard(store = aStore(name = "Test Store"), number = "1234"))!!
        scenario = ActivityScenario.launch(openPass())
        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForText("Label (optional)")
        composeRule.onNodeWithText("Label (optional)").performTextInput("Half-filled")

        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, openLink(link)) }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Half-filled").assertExists()
        val forwarded = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertThat(forwarded.component?.className).isEqualTo(ShareActivity::class.java.name)
        assertThat(forwarded.sharedCardLink()).isEqualTo(link.substringAfter('#'))
        assertThat(forwarded.flags and SHARE_IN_A_TASK_OF_ITS_OWN).isEqualTo(SHARE_IN_A_TASK_OF_ITS_OWN)
    }

    @Test
    fun anUnfinishedShare_isInRecents_onEveryScreenOfItsFlow() { // #85
        pictureReader.result = PictureScan.Found(EAN_13_SCAN)
        val reading = CompletableDeferred<Unit>().also { pictureReader.gate = it }

        recentsAfter(listed = true) {
            scenario = ActivityScenario.launch(share())
            waitForText("Reading the picture…")
        }
        recentsAfter(listed = true) {
            reading.complete(Unit)
            waitForText("Choose store")
        }
        recentsAfter(listed = true) {
            composeRule.onNodeWithText("Other card").performClick()
            waitForText("New store")
        }
        recentsAfter(listed = true) {
            composeRule.onNodeWithTag(CUSTOM_STORE_NAME_TAG).performTextInput("My Shop")
            composeRule.onNodeWithText("Create").performScrollTo().performClick()
            waitForTheCardForm()
        }
    }

    @Test
    fun aBundlesList_isInRecents_andNotOnceTheUserIsBackOnTheCardList() { // #85
        recentsAfter(listed = true) {
            scenario = ActivityScenario.launch(shareBundle())
            waitForText("Second Shop")
        }
        recentsAfter(listed = false) {
            composeRule.onNodeWithContentDescription("Back").performClick()
            waitForText("My Cards")
        }
    }

    @Test
    fun backFromAnUnsavedShareToTheCardList_takesItOutOfRecents() { // #85
        pictureReader.result = PictureScan.Found(EAN_13_SCAN)
        scenario = ActivityScenario.launch(share())
        waitForText("Choose store")

        recentsAfter(listed = false) {
            composeRule.onNodeWithContentDescription("Back").performClick()
            waitForText("My Cards")
        }
    }

    @Test
    fun savingASharedPicturesCard_takesTheShareOutOfRecents_andBackTwiceLeavesIt() { // #85
        recentsAfter(listed = false) { saveASharedPicturesCard() }

        pressBack()
        waitForText("My Cards")
        scenario!!.onActivity { assertThat(it.isFinishing).isFalse() }

        scenario!!.onActivity {
            it.onBackPressedDispatcher.onBackPressed()
            assertThat(it.isFinishing).isTrue()
        }
    }

    @Test
    fun savingAPassesCard_takesTheShareOutOfRecents() { // #85
        scenario = ActivityScenario.launch(openPass())
        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForTheCardForm()

        recentsAfter(listed = false) {
            composeRule.onNodeWithText("Save").performClick()
            waitForText("Add another")
        }
    }

    @Test
    fun savingASharedLinksCard_takesTheShareOutOfRecents() { // #85
        scenario = ActivityScenario.launch(openLink(CardLink.of(aLoyaltyCard(store = aStore(name = "Test Store"), number = "1234"))!!))
        waitForTheCardForm()

        recentsAfter(listed = false) {
            composeRule.onNodeWithText("Save").performClick()
            waitForText("Add another")
        }
    }

    @Test
    fun addingAnotherCardAfterAShare_isInRecents_untilItIsLeft() { // #85
        saveASharedPicturesCard()

        recentsAfter(listed = true) {
            composeRule.onNodeWithText("Add another").performClick()
            waitForText("Choose store")
        }
        recentsAfter(listed = true) {
            composeRule.pickStore("Test Store")
            waitForText("Scan card")
        }
        pressBack()
        waitForText("Choose store")
        recentsAfter(listed = false) {
            pressBack()
            composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodesWithText("Choose store").fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test
    fun editingTheCardAfterAShare_isInRecents_untilItIsSaved() { // #85
        saveASharedPicturesCard()

        recentsAfter(listed = true) {
            composeRule.onNodeWithContentDescription("Edit").performClick()
            waitForTheCardForm()
        }
        composeRule.onNodeWithTag(CARD_LABEL_TAG).performTextInput("Mine")
        recentsAfter(listed = false) {
            composeRule.onNodeWithText("Save").performClick()
            composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodesWithTag(CARD_LABEL_TAG).fetchSemanticsNodes().isEmpty() }
        }
        assertThat(runBlocking { cards.getAllWithStore().first() }.single().label).isEqualTo("Mine")
    }

    @Test
    fun addingACardAndSettings_fromTheListOfAShare_areInRecents_untilLeft() { // #85
        scenario = ActivityScenario.launch(share())
        waitForText("Enter the number by hand")
        pressBack()
        waitForText("My Cards")

        recentsAfter(listed = true) {
            composeRule.onNodeWithContentDescription("Add card").performClick()
            waitForText("Choose store")
        }
        recentsAfter(listed = false) {
            pressBack()
            waitForText("My Cards")
        }
        recentsAfter(listed = true) { // an import may be running there
            composeRule.onNodeWithContentDescription("Settings").performClick()
            waitForText("Back up and restore")
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the picture is really decoded, cropped and encoded
    fun aStoreLogoShare_isInRecents_untilItsCropIsSaved() { // #85
        recentsAfter(listed = true) {
            scenario = ActivityScenario.launch(logoShare())
            waitForText("Logo for which store?")
        }
        recentsAfter(listed = true) {
            composeRule.pickStore("Test Store")
            waitForText("Crop")
        }
        recentsAfter(listed = false) {
            composeRule.onNodeWithText("Crop").performClick()
            waitForText("Remove logo")
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aStoreLogoShare_isOutOfRecents_onceItsCropIsCancelled() { // #85
        scenario = ActivityScenario.launch(logoShare())
        waitForText("Logo for which store?")
        composeRule.pickStore("Test Store")
        waitForText("Crop")

        recentsAfter(listed = false) {
            composeRule.onNodeWithText("Cancel").performClick()
            composeRule.waitUntil(WAIT_TIMEOUT_MS) { composeRule.onAllNodesWithText("Crop").fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test
    fun aStoresLogoScreen_openedFromASharesPicker_isInRecents() { // #85 review: the card's flow is still beneath it
        pictureReader.result = PictureScan.Found(EAN_13_SCAN)
        scenario = ActivityScenario.launch(share())
        waitForText("Choose store")

        recentsAfter(listed = true) {
            composeRule.onNodeWithContentDescription("Logo of Test Store").performClick()
            waitForText("Choose image")
        }
    }

    /** Shares a picture and saves its card: the card's screen, just added, is open. */
    private fun saveASharedPicturesCard() {
        pictureReader.result = PictureScan.Found(EAN_13_SCAN)
        scenario = ActivityScenario.launch(share())
        waitForText("Choose store")
        composeRule.pickStore("Test Store")
        waitForTheCardForm()
        composeRule.onNodeWithText("Save").performClick()
        waitForText("Add another")
    }

    private fun pressBack() = scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    /**
     * Whether the share's task is in Recents after [step] (#85). The task starts in the other state, so only the app
     * setting it passes; another task of LoyScan's stays as it is.
     */
    private fun recentsAfter(listed: Boolean, step: () -> Unit) {
        shareTask.setExcludeFromRecents(listed)

        step()

        composeRule.waitForIdle()
        assertWithMessage("excluded from Recents").that(shadowOf(shareTask).isExcludedFromRecents).isEqualTo(!listed)
        assertWithMessage("another task excluded from Recents").that(shadowOf(otherTask).isExcludedFromRecents).isFalse()
    }

    private fun openLink(link: String) = Intent(ApplicationProvider.getApplicationContext(), ShareActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .setData(Uri.parse(link))

    private fun openPass(
        file: ByteArray = aPassFile("""{"barcodes":[{"format":"PKBarcodeFormatCode128","message":"12345674"}]}"""),
    ): Intent {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context.contentResolver).registerInputStream(Uri.parse(PASS), ByteArrayInputStream(file))
        return Intent(context, ShareActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(PASS), "application/vnd.apple.pkpass")
    }

    /** A bundle of passes (#22 slice 4) shared to LoyScan, served by the content resolver: two passes by default. */
    private fun shareBundle(
        file: ByteArray = aBundle(
            "a.pkpass" to aPassOf("12345674", """"organizationName":"First Shop","description":"Gift card""""),
            "b.pkpass" to aPassFile("""{"barcode":{"format":"PKBarcodeFormatQR","message":"EX-2"},"organizationName":"Second Shop"}"""),
        ),
    ): Intent {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context.contentResolver).registerInputStream(Uri.parse(PASS), ByteArrayInputStream(file))
        return Intent(context, ShareActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .setType("application/vnd.apple.pkpasses")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse(PASS))
    }

    /**
     * A share through "Set as store logo" (#151), its picture served by the content resolver: [picture] of [type], a real
     * PNG by default.
     */
    private fun logoShare(picture: ByteArray? = null, type: String = "image/png"): Intent {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val bytes = picture ?: File(context.cacheDir, "shared.png").writeOnePixelPng().readBytes()
        shadowOf(context.contentResolver).registerInputStream(Uri.parse(PICTURE), ByteArrayInputStream(bytes))
        return share().setType(type).setComponent(ComponentName(context, SHARE_AS_STORE_LOGO))
    }

    private fun photoDirectory() =
        File(ApplicationProvider.getApplicationContext<Application>().filesDir, CardPhotosModule.PHOTO_DIRECTORY)

    private fun share() = Intent(ApplicationProvider.getApplicationContext(), ShareActivity::class.java)
        .setAction(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, Uri.parse(PICTURE))

    private fun waitForTheCardForm() = composeRule.waitUntil(WAIT_TIMEOUT_MS) {
        composeRule.onAllNodesWithTag(CARD_LABEL_TAG).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForText(text: String, substring: Boolean = false) = composeRule.waitUntil(WAIT_TIMEOUT_MS) {
        composeRule.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()
    }
}

private const val PICTURE = "content://media/picker/0/42"
private const val PASS = "content://downloads/my_downloads/7"
private const val SHARE_IN_A_TASK_OF_ITS_OWN =
    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT
private val EAN_13_SCAN = ScannedBarcode("5901234123457", BarcodeFormat.EAN_13)
// 8 digits, the last a Luhn check digit: it reads 12345674.
private val LUHN_8 = CardNumberRule(
    id = "example",
    format = BarcodeFormat.CODE_128,
    minLength = 8,
    maxLength = 8,
    checkDigit = CardNumberRule.CheckDigit(CheckDigitAlgorithm.LUHN, CardNumberRule.CheckDigit.Mode.VERIFY),
)
