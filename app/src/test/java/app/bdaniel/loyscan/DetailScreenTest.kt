package app.bdaniel.loyscan

import app.bdaniel.loyscan.testing.contrastRatio
import app.bdaniel.loyscan.testing.mostContrastingPixel
import androidx.compose.ui.graphics.Color
import app.bdaniel.loyscan.testing.writeSolidPng
import app.bdaniel.loyscan.testing.writeSquareOnClearPng
import app.bdaniel.loyscan.testing.ringPixel
import app.bdaniel.loyscan.domain.LogoTreatment
import app.bdaniel.loyscan.domain.LogoStyle
import java.io.File
import org.robolectric.shadows.ShadowLooper
import dagger.hilt.android.EntryPointAccessors
import app.bdaniel.loyscan.di.ImageLoaderEntryPoint
import app.bdaniel.loyscan.di.CardPhotosModule
import app.bdaniel.loyscan.testing.writeOnePixelPng
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import java.util.Locale
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.Lifecycle
import androidx.navigation.testing.invoke
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.testing.FakeCardPhotos
import app.bdaniel.loyscan.testing.FakeLoyaltyCardRepository
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.domain.cardnumber.CheckDigitAlgorithm
import app.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import app.bdaniel.loyscan.testing.centrePixel
import app.bdaniel.loyscan.testing.pixelOnceDrawn
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import com.google.common.truth.Truth.assertThat
import com.google.common.collect.Range
import app.bdaniel.loyscan.testing.ShownTexts
import org.robolectric.shadows.ShadowToast
import androidx.compose.ui.test.isDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.Shadows.shadowOf
import app.bdaniel.loyscan.testing.assertTextFitsAndDoesNotOverlap
import app.bdaniel.loyscan.testing.WithFontScale
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import kotlinx.coroutines.CompletableDeferred
import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.data.share.LinkRead
import app.bdaniel.loyscan.ui.CardShare
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

@OptIn(ExperimentalSharedTransitionApi::class)
// A typical phone: Robolectric's default 320x470dp screen is shorter than the header, barcode and number together.
@Config(qualifiers = "w411dp-h891dp")
@RunWith(AndroidJUnit4::class)
class DetailScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val card = aLoyaltyCard(label = "Gold card", store = aStore(name = "Test Store"), number = "0042")

    /** The store's name as text in the band, which shows its logo or initials instead (#210). */
    private val nameInTheBand = hasText("Test Store") and hasAnyAncestor(hasTestTag(STORE_HEADER_TAG))

    /** The store's initials in the band (#210): kept out of TalkBack's reading, so found by their tag. */
    private val initialsInTheBand = hasTestTag(STORE_BAND_INITIALS_TAG) and hasAnyAncestor(hasTestTag(STORE_HEADER_TAG))

    private val keepsScreenOn get() = composeRule.activity.window.attributes.flags and FLAG_KEEP_SCREEN_ON != 0

    private fun setScreen(
        color: String = "#336699",
        card: LoyaltyCard = this.card,
        repository: FakeLoyaltyCardRepository = FakeLoyaltyCardRepository(listOf(card)),
        photos: FakeCardPhotos = FakeCardPhotos("front", "back"),
        onBack: () -> Unit = {},
        onEdit: (cardId: String, storeId: String) -> Unit = { _, _ -> },
        added: Boolean = false,
        onAddAnother: () -> Unit = {},
        restorationTester: StateRestorationTester? = null,
        cardShare: CardShare = CardShare {},
        wrap: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ): DetailViewModel {
        val viewModel = DetailViewModel(
            SavedStateHandle(route = Detail(cardId = card.id, color = color, added = added)), repository, photos,
            clock = NOW_IN_BUDAPEST, zone = BUDAPEST,
        )
        val content = @Composable {
            wrap {
                SharedTransitionLayout {
                    AnimatedVisibility(visible = true) {
                        DetailScreen(
                            cardId = card.id,
                            color = color,
                            added = added,
                            animatedVisibilityScope = this,
                            directions = DetailDirections(toBack = onBack, toEdit = onEdit, toAddCard = onAddAnother),
                            viewModel = viewModel,
                            cardShare = cardShare,
                        )
                    }
                }
            }
        }
        if (restorationTester != null) restorationTester.setContent(content) else composeRule.setContent(content)
        return viewModel
    }

    /** A repository that hasn't answered yet, as Room before its first query returns: an empty one means the card is gone (#67). */
    private fun notLoadedYet() = FakeLoyaltyCardRepository(listOf(card)).apply { cardLoadGate = CompletableDeferred() }

    @Test
    fun aCardDeletedElsewhere_saysItIsNoLongerAvailable_withOnlyBackInItsBand() { // #67
        val repository = FakeLoyaltyCardRepository(listOf(card.copy(note = "Ask for the stamp", frontPhotoPath = "front")))
        var wentBack = false
        setScreen(card = repository.cards.value.single(), repository = repository, onBack = { wentBack = true })
        composeRule.onNodeWithText("0042").assertIsDisplayed()

        repository.cards.value = emptyList()

        composeRule.onNodeWithText("This card is no longer available.").assertIsDisplayed()
        listOf("Gold card", "0042", "Ask for the stamp").forEach { composeRule.onNodeWithText(it).assertDoesNotExist() }
        composeRule.onNodeWithTag(BARCODE_SURFACE_TAG).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Front photo").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Edit").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Delete").assertDoesNotExist()
        // The band keeps the store it showed.
        composeRule.onNode(initialsInTheBand, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        assertThat(wentBack).isTrue()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun aStaleRoute_saysTheCardIsNoLongerAvailable_inTheRoutesColour() { // #67: e.g. a widget tile for a deleted card
        setScreen(color = "#336699", repository = FakeLoyaltyCardRepository(emptyList()))
        composeRule.waitForIdle()

        composeRule.onNodeWithText("This card is no longer available.").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Edit").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Delete").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
        assertThat(headerPixel()).isEqualTo(0xFF336699.toInt())
    }

    @Test
    fun beforeTheCardHasLoaded_itIsNotSaidToBeGone() { // #67
        setScreen(repository = notLoadedYet())

        composeRule.onNodeWithText("This card is no longer available.").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aCardThatIsGone_saysSoInHungarian() { // #67
        setScreen(repository = FakeLoyaltyCardRepository(emptyList()))

        composeRule.onNodeWithText("Ez a kártya már nem létezik.").assertIsDisplayed()
    }

    @Test
    fun aCardGoneWhileTheDeleteDialogIsOpen_closesIt_forGood() { // #67
        val repository = FakeLoyaltyCardRepository(listOf(card))
        setScreen(repository = repository)
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete this card?").assertIsDisplayed()

        repository.cards.value = emptyList()
        composeRule.onNodeWithText("Delete this card?").assertDoesNotExist()
        repository.cards.value = listOf(card) // e.g. an import brings it back

        composeRule.onNodeWithText("0042").assertIsDisplayed()
        composeRule.onNodeWithText("Delete this card?").assertDoesNotExist()
    }

    @Test
    fun aCardGoneInScanMode_closesScanMode_forGood() { // #67
        val repository = FakeLoyaltyCardRepository(listOf(card))
        setScreen(repository = repository)
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }
        composeRule.onNodeWithTag("scanMode").assertIsDisplayed()

        repository.cards.value = emptyList()
        composeRule.onNodeWithTag("scanMode").assertDoesNotExist()
        repository.cards.value = listOf(card)

        composeRule.onNodeWithText("0042").assertIsDisplayed()
        composeRule.onNodeWithTag("scanMode").assertDoesNotExist()
    }

    @Test
    fun aCardGoneWhileItsPhotoIsOpen_closesThePhotoViewer_forGood() { // #67
        val withPhoto = card.copy(frontPhotoPath = "front")
        val repository = FakeLoyaltyCardRepository(listOf(withPhoto))
        setScreen(card = withPhoto, repository = repository)
        composeRule.onNodeWithContentDescription("Front photo").performScrollTo().performClick()
        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).assertIsDisplayed()

        repository.cards.value = emptyList()
        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).assertDoesNotExist()
        repository.cards.value = listOf(withPhoto)

        composeRule.onNodeWithText("0042").assertIsDisplayed()
        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).assertDoesNotExist()
    }

    @Test
    fun showsTheCardLabelAndNumber() {
        setScreen()

        composeRule.onNodeWithText("Gold card").assertIsDisplayed()
        composeRule.onNodeWithText("0042").assertIsDisplayed()
    }

    @Test
    fun theBarcode_isAGroupOfItsOwn_insetFromTheSheet() { // #108
        setScreen()

        val surface = composeRule.onNodeWithTag(BARCODE_SURFACE_TAG).fetchSemanticsNode().boundsInRoot
        // The sheet keeps the label and the store's name above the barcode (#210).
        val label = composeRule.onNodeWithText("Gold card").fetchSemanticsNode().boundsInRoot
        val store = composeRule.onNodeWithText("Test Store").fetchSemanticsNode().boundsInRoot
        assertThat(label.bottom).isAtMost(store.top)
        assertThat(store.bottom).isAtMost(surface.top)
        val screen = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val dp = composeRule.density.density

        assertThat((surface.top - store.bottom) / dp).isWithin(1f).of(24f) // a group gap above it
        assertThat(surface.left / dp).isAtLeast(16f)
        assertThat((screen.right - surface.right) / dp).isAtLeast(16f)
    }

    /** The card sheet's barcode and its white surface, in dp. */
    private fun barcodeAndSurface(): Pair<DpRect, DpRect> {
        val barcode = composeRule.onNode(
            hasContentDescription("Barcode") and hasAnyAncestor(hasTestTag(BARCODE_SURFACE_TAG)),
            useUnmergedTree = true,
        ).getBoundsInRoot()
        return barcode to composeRule.onNodeWithTag(BARCODE_SURFACE_TAG).getBoundsInRoot()
    }

    private fun cardIn(format: BarcodeFormat, number: String = "LoyScan 0042") =
        aLoyaltyCard(store = aStore(defaultBarcodeFormat = format), number = number)

    @Test
    fun aQrCode_isAtMost160dpWide_centredOnItsWhiteSurface() { // #212: a till's scanner reads it from closer
        setScreen(card = cardIn(BarcodeFormat.QR_CODE))

        val (barcode, surface) = barcodeAndSurface()

        assertThat(barcode.width.value).isWithin(0.5f).of(160f)
        assertThat(barcode.height.value).isWithin(0.5f).of(160f)
        assertThat((barcode.left + barcode.right).value / 2).isWithin(0.5f).of((surface.left + surface.right).value / 2)
        // The surface stays the sheet's width: far wider than the code.
        assertThat(surface.width.value).isGreaterThan(300f)
    }

    @Test
    fun aDataMatrix_isAtMost160dpWide() { // #212
        setScreen(card = cardIn(BarcodeFormat.DATA_MATRIX))

        val (barcode, _) = barcodeAndSurface()

        // ZXing picks the smallest symbol, here a rectangular 8x32 one (12x36 modules with the quiet zone): capped by
        // its width, at its own proportions.
        assertThat(barcode.width.value).isWithin(0.5f).of(160f)
        assertThat(barcode.height.value).isWithin(0.5f).of(160f * 12 / 36)
    }

    @Test
    @Config(qualifiers = "w180dp-h640dp")
    fun onAScreenNarrowerThanTheCap_aQrCodeFitsTheWidth() { // #212
        setScreen(card = cardIn(BarcodeFormat.QR_CODE))

        val (barcode, surface) = barcodeAndSurface()

        // The surface's width inside its 16dp padding, less than 160dp here.
        assertThat(barcode.width.value).isWithin(0.5f).of(surface.width.value - 32f)
        assertThat(barcode.width.value).isLessThan(160f)
        assertThat(barcode.height.value).isWithin(0.5f).of(barcode.width.value)
    }

    @Test
    fun aLinearBarcode_keepsTheSurfacesFullWidth() { // #212
        setScreen(card = cardIn(BarcodeFormat.EAN_13, number = "5901234123457"))

        val (barcode, surface) = barcodeAndSurface()

        assertThat(barcode.width.value).isWithin(0.5f).of(surface.width.value - 32f)
    }

    @Test
    fun aPdf417_keepsTheSurfacesFullWidth() { // #212: a stacked code, not a square one
        setScreen(card = cardIn(BarcodeFormat.PDF_417))

        val (barcode, surface) = barcodeAndSurface()

        assertThat(barcode.width.value).isWithin(0.5f).of(surface.width.value - 32f)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_noTextIsClippedOrOverlaps() { // #108
        setScreen(
            // With uses, so the usage row is at its longest (#292).
            card = card.copy(note = "PIN hint: birthday", useCount = 12, lastUsedAt = YESTERDAY_EVENING),
            wrap = { content -> WithFontScale(2f, content) },
        )

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @Config(qualifiers = "hu-w320dp-h470dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_inHungarian_theUsageRowFits() { // #292: the longer Hungarian texts
        setScreen(
            card = card.copy(useCount = 12, lastUsedAt = YESTERDAY_EVENING),
            wrap = { content -> WithFontScale(2f, content) },
        )

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    private fun assertUsageLine(text: String) {
        composeRule.onNodeWithTag(USAGE_ROW_TAG).performScrollTo()
        composeRule.onNode(hasText(text) and hasAnyAncestor(hasTestTag(USAGE_ROW_TAG)), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun theUsageLine_saysHowOftenAndWhen_underTheNoteAndPhotos() { // #292
        setScreen(card = card.copy(note = "PIN hint", frontPhotoPath = "front", useCount = 3, lastUsedAt = YESTERDAY_EVENING))

        assertUsageLine("Used 3 times · last yesterday")
        val row = composeRule.onNodeWithTag(USAGE_ROW_TAG).getUnclippedBoundsInRoot()
        assertThat(row.top).isAtLeast(composeRule.onNodeWithContentDescription("Front photo").getUnclippedBoundsInRoot().bottom)
        assertThat(row.top).isAtLeast(composeRule.onNodeWithTag(CARD_NOTE_TAG).getUnclippedBoundsInRoot().bottom)
    }

    @Test
    fun theUsageLine_saysEachDay_onBothSidesOfLocalMidnight() { // #292: now is 12:00 on Dec 2 in Budapest
        val repository = FakeLoyaltyCardRepository(listOf(card.copy(useCount = 3)))
        setScreen(repository = repository)
        fun lastUsedAt(at: String) {
            repository.cards.value = listOf(card.copy(useCount = 3, lastUsedAt = Instant.parse(at)))
        }

        lastUsedAt("2026-12-01T23:00:00Z") // 00:00 on Dec 2
        assertUsageLine("Used 3 times · last today")
        lastUsedAt("2026-12-01T22:59:00Z") // 23:59 on Dec 1
        assertUsageLine("Used 3 times · last yesterday")
        lastUsedAt("2026-11-30T23:00:00Z") // 00:00 on Dec 1
        assertUsageLine("Used 3 times · last yesterday")
        lastUsedAt("2026-11-30T22:59:00Z") // 23:59 on Nov 30
        assertUsageLine("Used 3 times · last 2 days ago")
        lastUsedAt("2026-11-25T23:00:00Z") // 00:00 on Nov 26
        assertUsageLine("Used 3 times · last 6 days ago")
        lastUsedAt("2026-11-25T22:59:00Z") // 23:59 on Nov 25: the short date
        assertUsageLine("Used 3 times · last 11/25/26")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theUsageLine_saysEachDay() { // #292
        val repository = FakeLoyaltyCardRepository(listOf(card.copy(useCount = 1, lastUsedAt = YESTERDAY_EVENING)))
        setScreen(repository = repository)
        fun usage(useCount: Int, at: String?) {
            repository.cards.value = listOf(card.copy(useCount = useCount, lastUsedAt = at?.let(Instant::parse)))
        }

        assertUsageLine("Egyszer használtad · utoljára tegnap")
        usage(3, "2026-12-01T23:00:00Z")
        assertUsageLine("3 alkalommal használtad · utoljára ma")
        usage(3, "2026-11-30T22:59:00Z")
        assertUsageLine("3 alkalommal használtad · utoljára 2 napja")
        usage(3, "2026-11-25T22:59:00Z")
        assertUsageLine("3 alkalommal használtad · utoljára 2026. 11. 25.")
        usage(3, null)
        assertUsageLine("3 alkalommal használtad")
        usage(0, null)
        assertUsageLine("Még nem használtad")
    }

    @Test
    fun aCardUsedOnce_saysOnce() { // #292
        setScreen(card = card.copy(useCount = 1, lastUsedAt = YESTERDAY_EVENING))

        assertUsageLine("Used once · last yesterday")
    }

    @Test
    fun anUnusedCard_saysNotUsedYet_withResetUsageDisabled() { // #292
        setScreen(card = card.copy(useCount = 0, lastUsedAt = null))

        assertUsageLine("Not used yet")
        composeRule.onNodeWithText("Reset usage").assertIsNotEnabled()
    }

    @Test
    fun aCardWithUsesButNoDate_saysOnlyHowOften() { // #292: an imported archive
        setScreen(card = card.copy(useCount = 3, lastUsedAt = null))

        assertUsageLine("Used 3 times")
    }

    @Test
    fun aCardWithNoUsesButAStrayDate_saysNotUsedYet() { // #292: an imported archive
        setScreen(card = card.copy(useCount = 0, lastUsedAt = YESTERDAY_EVENING))

        assertUsageLine("Not used yet")
    }

    @Test
    fun talkBack_readsTheUsageLine_withoutTheDot_andResetUsage_asAButton() { // #292
        setScreen(card = card.copy(useCount = 3, lastUsedAt = YESTERDAY_EVENING))

        composeRule.onNodeWithContentDescription("Used 3 times, last yesterday").assertExists()
        composeRule.onNode(hasText("Reset usage") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertExists()
    }

    @Test
    fun theBarcode_keepsItsPlaceAndSize_asTheCardGetsUses() { // #292
        val repository = FakeLoyaltyCardRepository(listOf(card.copy(useCount = 0, lastUsedAt = null)))
        setScreen(repository = repository)
        val unused = composeRule.onNodeWithTag(BARCODE_SURFACE_TAG).getUnclippedBoundsInRoot()

        repository.cards.value = listOf(card.copy(useCount = 3, lastUsedAt = YESTERDAY_EVENING))
        composeRule.onNode(hasText("Used 3 times · last yesterday"), useUnmergedTree = true).assertExists()

        assertThat(composeRule.onNodeWithTag(BARCODE_SURFACE_TAG).getUnclippedBoundsInRoot()).isEqualTo(unused)
        // Under the number, so the barcode has the sheet's top as before.
        assertThat(composeRule.onNodeWithTag(USAGE_ROW_TAG).getUnclippedBoundsInRoot().top)
            .isAtLeast(composeRule.onNodeWithText("0042").getUnclippedBoundsInRoot().bottom)
    }

    @Test
    fun resetUsage_zeroesTheCard_andTheSnackbarsUndoPutsItBack() { // #292
        val used = card.copy(useCount = 3, lastUsedAt = YESTERDAY_EVENING)
        val repository = FakeLoyaltyCardRepository(listOf(used))
        setScreen(card = used, repository = repository)

        composeRule.onNodeWithText("Reset usage").performScrollTo().assertIsEnabled().performClick()
        assertUsageLine("Not used yet")
        composeRule.onNodeWithText("Reset usage").assertIsNotEnabled()
        assertThat(repository.cards.value.single().useCount).isEqualTo(0)
        composeRule.onNodeWithText("Usage reset").assertIsDisplayed()
        composeRule.onNodeWithText("Undo").performClick()

        assertUsageLine("Used 3 times · last yesterday")
        assertThat(repository.cards.value.single()).isEqualTo(used)
        composeRule.onNodeWithText("Usage reset").assertDoesNotExist()
    }

    @Test
    fun theUndoSnackbarEnding_forgetsUndo() { // #292
        val used = card.copy(useCount = 3, lastUsedAt = YESTERDAY_EVENING)
        val viewModel = setScreen(card = used, repository = FakeLoyaltyCardRepository(listOf(used)))
        composeRule.onNodeWithText("Reset usage").performScrollTo().performClick()
        composeRule.onNodeWithText("Usage reset").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(SNACKBAR_LONG_MS + 1_000)

        composeRule.onNodeWithText("Usage reset").assertDoesNotExist()
        assertThat(viewModel.undo.value).isNull()
    }

    @Test
    fun theUndoSnackbar_waitsWhileScanModeIsOpen() { // #292, as "Card added" does
        val used = card.copy(useCount = 3, lastUsedAt = YESTERDAY_EVENING)
        val repository = FakeLoyaltyCardRepository(listOf(used))
        setScreen(card = used, repository = repository)
        composeRule.onNodeWithText("Reset usage").performScrollTo().performClick()
        composeRule.onNodeWithText("Usage reset").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Barcode").performScrollTo().performTouchInput { doubleClick() }
        composeRule.onNodeWithTag("scanMode").assertExists()

        composeRule.mainClock.advanceTimeBy(SNACKBAR_LONG_MS + 1_000)
        composeRule.onNodeWithText("Usage reset").assertDoesNotExist()
        composeRule.onNodeWithTag("scanMode").performClick()
        composeRule.onNodeWithTag("scanMode").assertDoesNotExist()

        composeRule.onNodeWithText("Usage reset").assertIsDisplayed()
        composeRule.onNodeWithText("Undo").performClick()
        assertThat(repository.cards.value.single()).isEqualTo(used)
    }

    @Test
    fun leavingTheScreen_forgetsUndo() { // #292: Edit covers the card screen
        val used = card.copy(useCount = 3, lastUsedAt = YESTERDAY_EVENING)
        val shown = mutableStateOf(true)
        val viewModel = setScreen(
            card = used,
            repository = FakeLoyaltyCardRepository(listOf(used)),
            wrap = { content -> if (shown.value) content() },
        )
        composeRule.onNodeWithText("Reset usage").performScrollTo().performClick()
        composeRule.onNodeWithText("Usage reset").assertIsDisplayed()

        shown.value = false
        composeRule.waitForIdle()
        shown.value = true

        composeRule.onNodeWithText("Not used yet", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Usage reset").assertDoesNotExist()
        assertThat(viewModel.undo.value).isNull()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_resettingUsage_saysSoInHungarian() { // #292
        val used = card.copy(useCount = 3, lastUsedAt = YESTERDAY_EVENING)
        setScreen(card = used, repository = FakeLoyaltyCardRepository(listOf(used)))

        composeRule.onNodeWithText("Használat nullázása").performScrollTo().performClick()

        composeRule.onNodeWithText("Használat nullázva").assertIsDisplayed()
        composeRule.onNodeWithText("Visszavonás").assertIsDisplayed()
    }

    @Test
    fun scanMode_showsNoUsageLine() { // #292: barcode and number only
        setScreen(card = card.copy(useCount = 3, lastUsedAt = YESTERDAY_EVENING))
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }

        val inScanMode = hasAnyAncestor(hasTestTag("scanMode"))
        composeRule.onNode(hasText("0042") and inScanMode, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasText("Used 3 times", substring = true) and inScanMode, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNode(hasText("Reset usage") and inScanMode, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun beforeTheCardHasLoaded_thereIsNoUsageRow() { // #292
        setScreen(repository = notLoadedYet())

        composeRule.onNodeWithTag(STORE_HEADER_TAG).assertExists()
        composeRule.onNodeWithTag(USAGE_ROW_TAG).assertDoesNotExist()
    }

    @Test
    fun aCardThatIsGone_hasNoUsageRow() { // #292
        val repository = FakeLoyaltyCardRepository(listOf(card.copy(useCount = 3)))
        setScreen(repository = repository)
        composeRule.onNodeWithTag(USAGE_ROW_TAG).assertExists()

        repository.cards.value = emptyList()

        composeRule.onNodeWithText("This card is no longer available.").assertIsDisplayed()
        composeRule.onNodeWithTag(USAGE_ROW_TAG).assertDoesNotExist()
    }

    @Test
    fun showsTheCardsNote_underTheNumber() { // #9
        setScreen(card = card.copy(note = "PIN hint: birthday\nGold tier"))

        val note = composeRule.onNodeWithTag(CARD_NOTE_TAG).performScrollTo()
        note.assertTextEquals("PIN hint: birthday\nGold tier")
        assertThat(note.getUnclippedBoundsInRoot().top)
            .isAtLeast(composeRule.onNodeWithText("0042").getUnclippedBoundsInRoot().bottom)
    }

    @Test
    fun aCardWithoutANote_showsNone() { // #9
        setScreen()

        composeRule.onNodeWithText("0042").assertIsDisplayed()
        composeRule.onNodeWithTag(CARD_NOTE_TAG).assertDoesNotExist()
    }

    @Test
    fun aCardWithPhotos_showsThemUnderTheNumber() { // #10
        setScreen(card = card.copy(frontPhotoPath = "front", backPhotoPath = "back"))

        val front = composeRule.onNodeWithContentDescription("Front photo").performScrollTo()
        composeRule.onNodeWithContentDescription("Back photo").assertExists()
        assertThat(front.getUnclippedBoundsInRoot().top)
            .isAtLeast(composeRule.onNodeWithText("0042").getUnclippedBoundsInRoot().bottom)
    }

    /** Shows the card with a store logo that loads, a one-pixel picture. */
    private fun setScreenWithALogo(wrap: @Composable (@Composable () -> Unit) -> Unit = { it() }) {
        File(composeRule.activity.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("logo").writeOnePixelPng()
        setScreen(card = card.copy(store = card.store.copy(logo = "logo")), photos = FakeCardPhotos("logo"), wrap = wrap)
        val loader = EntryPointAccessors.fromApplication(composeRule.activity, ImageLoaderEntryPoint::class.java).getImageLoader()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { ShadowLooper.idleMainLooper(); (loader.memoryCache?.size ?: 0) > 0 }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun aLogoInSingleColour_isDrawnInItsColour_inTheBand() { // #240: a logo in its own brand colour, drawn white
        File(composeRule.activity.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("logo").writeSolidPng(0xFF336699.toInt())
        val treatment = LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#FFFFFF")
        setScreen(card = card.copy(store = card.store.copy(color = "#336699", logo = "logo", logoTreatment = treatment)), photos = FakeCardPhotos("logo"))

        assertThat(composeRule.pixelOnceDrawn(bandLogo, Color.White) { it.centrePixel() }).isEqualTo(Color.White)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun aRecolouredLogo_isDrawnInItsColour_inTheBand() { // #240: its brand-coloured logo, recoloured white
        File(composeRule.activity.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("logo").writeSolidPng(0xFF336699.toInt())
        val treatment = LogoTreatment(style = LogoStyle.RECOLOUR, tint = "#FFFFFF")
        setScreen(card = card.copy(store = card.store.copy(color = "#336699", logo = "logo", logoTreatment = treatment)), photos = FakeCardPhotos("logo"))

        assertThat(composeRule.pixelOnceDrawn(bandLogo, Color.White) { it.centrePixel() }).isEqualTo(Color.White)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    @Config(qualifiers = "xxhdpi") // a ring a few pixels wide, not one blended by scaling
    fun anOutlinedLogo_isDrawnInARing_inTheBand() { // #240: white on a dark blue band
        File(composeRule.activity.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve("logo").writeSquareOnClearPng(0xFFAA0000.toInt())
        val treatment = LogoTreatment(outline = true)
        setScreen(card = card.copy(store = card.store.copy(color = "#112233", logo = "logo", logoTreatment = treatment)), photos = FakeCardPhotos("logo"))

        assertThat(composeRule.pixelOnceDrawn(bandLogo, Color.White) { it.ringPixel() }).isEqualTo(Color.White)
        assertThat(composeRule.pixelOnceDrawn(bandLogo, Color(0xFFAA0000)) { it.centrePixel() }).isEqualTo(Color(0xFFAA0000))
    }

    private val bandLogo = hasTestTag(STORE_LOGO_TAG)

    @Test
    fun aStoresLogo_isShownInTheBand_inPlaceOfItsInitials() { // #151, #210
        setScreenWithALogo()

        composeRule.onNodeWithTag(STORE_LOGO_TAG, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(initialsInTheBand, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNode(nameInTheBand, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aStoreWithoutALogo_showsItsInitialsInTheBand_notItsName() { // #210
        setScreen()

        composeRule.onNode(initialsInTheBand, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(nameInTheBand, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(STORE_LOGO_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aLogoThatCantBeLoaded_showsTheStoresInitials() { // #151, #210
        setScreen(card = card.copy(store = card.store.copy(logo = "broken")), photos = FakeCardPhotos("broken"))

        composeRule.waitUntil(WAIT_TIMEOUT_MS) {
            ShadowLooper.idleMainLooper()
            composeRule.onAllNodes(initialsInTheBand, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STORE_LOGO_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNode(nameInTheBand, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aLogoWhoseFileIsMissing_showsTheStoresInitials() { // #151, #210
        setScreen(card = card.copy(store = card.store.copy(logo = "lost")), photos = FakeCardPhotos())

        composeRule.waitUntil(WAIT_TIMEOUT_MS) {
            composeRule.onAllNodes(initialsInTheBand, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STORE_LOGO_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNode(nameInTheBand, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun thereIsNoTopBarTitle_theStoresNameIsShownOnlyOnTheSheet() { // #210
        setScreen()

        composeRule.onAllNodesWithText("Test Store", useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNode(nameInTheBand, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun underAShortStatusBar_theBand_holdsItsButtonsInTheTopCorners_andA128dpLogoCentredBetweenThem() { // #210
        assertTheBandsLayout(statusBar = 24.dp)
    }

    @Test
    fun underATallStatusBar_theBand_holdsItsButtonsInTheTopCorners_andA128dpLogoCentredBetweenThem() { // #210: a camera cut-out
        assertTheBandsLayout(statusBar = 48.dp)
    }

    private fun assertTheBandsLayout(statusBar: Dp) {
        var view: android.view.View? = null
        setScreenWithALogo(wrap = { content -> view = LocalView.current; content() })
        composeRule.runOnUiThread {
            val top = with(composeRule.density) { statusBar.roundToPx() }
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0)).build()
            ViewCompat.dispatchApplyWindowInsets(view!!, insets)
        }
        composeRule.waitForIdle()
        val band = composeRule.onNodeWithTag(STORE_HEADER_TAG).getBoundsInRoot()
        val back = composeRule.onNodeWithContentDescription("Back").getBoundsInRoot()
        val edit = composeRule.onNodeWithContentDescription("Edit").getBoundsInRoot()
        val delete = composeRule.onNodeWithContentDescription("Delete").getBoundsInRoot()
        val logo = composeRule.onNodeWithTag(STORE_LOGO_TAG, useUnmergedTree = true).getBoundsInRoot()
        // The icons themselves, inside their buttons: what the eye lines the logo up with.
        val glyphs = listOf("Back", "Edit", "Delete").map {
            composeRule.onNode(hasContentDescription(it), useUnmergedTree = true).getBoundsInRoot()
        }

        // One band from the top of the screen, the status bar's area included.
        assertThat(band.top.value).isWithin(0.5f).of(0f)
        // The buttons just below the status bar, Back in the start corner, Edit and Delete in the end one.
        listOf(back, edit, delete).forEach { assertThat(it.top.value).isIn(Range.closed(statusBar.value, statusBar.value + 8f)) }
        assertThat((back.left - band.left).value).isAtMost(8f)
        assertThat((band.right - delete.right).value).isAtMost(8f)
        assertThat(edit.right.value).isAtMost(delete.left.value + 0.5f)
        // The logo 128dp tall, its top in line with the icons' top, between the buttons, and 16dp of band below it.
        glyphs.forEach { assertThat(logo.top.value).isWithin(0.5f).of(it.top.value) }
        assertThat(logo.height.value).isWithin(0.5f).of(128f)
        assertThat((band.bottom - logo.bottom).value).isWithin(0.5f).of(16f)
        assertThat(logo.left.value).isAtLeast(back.right.value - 0.5f)
        assertThat(logo.right.value).isAtMost(edit.left.value + 0.5f)
        // Centred across the band. It is fitted (ContentScale.Fit) and centred in its bounds, so bounds centred in
        // the band centre the logo.
        assertThat(((logo.left + logo.right) / 2).value).isWithin(1f).of(((band.left + band.right) / 2).value)
    }

    /** Sends the [view] a status bar and a navigation bar, as a phone's edge-to-edge window has (#234). */
    private fun sendSystemBars(view: android.view.View?, statusBar: Dp = 24.dp, navigationBar: Dp = 24.dp) {
        composeRule.runOnUiThread {
            val (top, bottom) = with(composeRule.density) { statusBar.roundToPx() to navigationBar.roundToPx() }
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bottom))
                .build()
            ViewCompat.dispatchApplyWindowInsets(view!!, insets)
        }
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun onAPhoneInLandscape_theBandIsOneSlimRow_withA40dpLogoCentredBetweenTheButtons() { // #234
        var view: android.view.View? = null
        setScreenWithALogo(wrap = { content -> view = LocalView.current; content() })
        sendSystemBars(view)
        val band = composeRule.onNodeWithTag(STORE_HEADER_TAG).getBoundsInRoot()
        val back = composeRule.onNodeWithContentDescription("Back").getBoundsInRoot()
        val edit = composeRule.onNodeWithContentDescription("Edit").getBoundsInRoot()
        val delete = composeRule.onNodeWithContentDescription("Delete").getBoundsInRoot()
        val logo = composeRule.onNodeWithTag(STORE_LOGO_TAG, useUnmergedTree = true).getBoundsInRoot()

        // The status bar's area and one 48dp row: the buttons' row.
        assertThat(band.top.value).isWithin(0.5f).of(0f)
        assertThat(band.height.value).isWithin(0.5f).of(24f + 48f)
        listOf(back, edit, delete).forEach {
            assertThat(it.top.value).isAtLeast(24f - 0.5f)
            assertThat(it.bottom.value).isAtMost(band.bottom.value + 0.5f)
        }
        assertThat(logo.height.value).isWithin(0.5f).of(40f)
        assertThat(((logo.top + logo.bottom) / 2).value).isWithin(1f).of(24f + 24f)
        assertThat(logo.left.value).isAtLeast(back.right.value - 0.5f)
        assertThat(logo.right.value).isAtMost(edit.left.value + 0.5f)
        assertThat(((logo.left + logo.right) / 2).value).isWithin(1f).of(((band.left + band.right) / 2).value)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun onAPhoneInLandscape_aStoreWithoutALogo_showsItsInitialsInTheSlimBand() { // #234
        setScreen()

        val band = composeRule.onNodeWithTag(STORE_HEADER_TAG).getBoundsInRoot()
        val initials = composeRule.onNode(initialsInTheBand, useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot()
        assertThat(band.height.value).isWithin(0.5f).of(48f) // Robolectric draws no status bar here
        assertThat(initials.bottom.value).isAtMost(band.bottom.value + 0.5f)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring: line heights as on a device
    fun onAPhoneInLandscape_theLabelAndStoresName_shareOneLine_labelFirst_16dpAboveTheBarcode() { // #234
        setScreen()

        val label = composeRule.onNodeWithText("Gold card").getUnclippedBoundsInRoot()
        val store = composeRule.onNodeWithText("Test Store").getUnclippedBoundsInRoot()
        val surface = composeRule.onNodeWithTag(BARCODE_SURFACE_TAG).getUnclippedBoundsInRoot()

        assertThat(store.top.value).isLessThan(label.bottom.value)
        assertThat(label.top.value).isLessThan(store.bottom.value)
        assertThat(label.right.value).isAtMost(store.left.value + 0.5f)
        assertThat((surface.top - maxOf(label.bottom, store.bottom)).value).isWithin(1f).of(16f)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring: line heights as on a device
    fun onAShortPhoneInLandscape_a1dBarcodeAndTheNumber_areAboveTheNavigationBar() { // #234
        var view: android.view.View? = null
        setScreen(
            card = cardIn(BarcodeFormat.EAN_13, number = "5901234123457").copy(label = "Gold card"),
            wrap = { content -> view = LocalView.current; content() },
        )
        sendSystemBars(view)

        val screen = composeRule.onRoot().getUnclippedBoundsInRoot()
        val surface = composeRule.onNodeWithTag(BARCODE_SURFACE_TAG).getUnclippedBoundsInRoot()
        val number = composeRule.onNodeWithText("5901234123457").getUnclippedBoundsInRoot()

        assertThat(surface.bottom.value).isAtMost(number.top.value)
        assertThat(number.bottom.value).isAtMost(screen.bottom.value - 24f + 0.5f)
    }

    /** The QR card on a phone in landscape under a 24dp status bar and a 24dp navigation bar (#234). */
    private fun setLandscapeScreenWithAQrCode() {
        var view: android.view.View? = null
        setScreen(
            card = cardIn(BarcodeFormat.QR_CODE).copy(label = "Gold card"),
            wrap = { content -> view = LocalView.current; content() },
        )
        sendSystemBars(view)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring: line heights as on a device
    fun onAShortPhoneInLandscape_aQrCodeShrinksToFit_andTheNumberIsAboveTheNavigationBar() { // #234
        setLandscapeScreenWithAQrCode()

        val (barcode, _) = barcodeAndSurface()
        val screen = composeRule.onRoot().getUnclippedBoundsInRoot()
        val number = composeRule.onNodeWithText("LoyScan 0042").getUnclippedBoundsInRoot()

        assertThat(barcode.width.value).isLessThan(160f)
        assertThat(barcode.width.value).isAtLeast(96f)
        assertThat(barcode.height.value).isWithin(0.5f).of(barcode.width.value)
        assertThat(number.bottom.value).isAtMost(screen.bottom.value - 24f + 0.5f)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring: line heights as on a device
    fun onATallerPhoneInLandscape_aQrCodeKeepsItsFull160dp() { // #234: never larger than on the card sheet (#212)
        setLandscapeScreenWithAQrCode()

        val (barcode, _) = barcodeAndSurface()

        assertThat(barcode.width.value).isWithin(0.5f).of(160f)
    }

    @Test
    @Config(qualifiers = "w800dp-h300dp-land")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring: line heights as on a device
    fun onAVeryShortScreenInLandscape_aQrCodeStopsShrinkingAt96dp() { // #234: the number scrolls instead
        setLandscapeScreenWithAQrCode()

        val (barcode, _) = barcodeAndSurface()

        assertThat(barcode.width.value).isWithin(0.5f).of(96f)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring: line heights as on a device
    fun onAShortPhoneInLandscape_aPdf417IsKeptLowEnough_forTheNumberToBeAboveTheNavigationBar() { // review of #288
        var view: android.view.View? = null
        setScreen(
            card = cardIn(BarcodeFormat.PDF_417).copy(label = "Gold card"),
            wrap = { content -> view = LocalView.current; content() },
        )
        sendSystemBars(view)

        val (barcode, _) = barcodeAndSurface()
        val screen = composeRule.onRoot().getUnclippedBoundsInRoot()
        val number = composeRule.onNodeWithText("LoyScan 0042").getUnclippedBoundsInRoot()

        assertThat(barcode.height.value).isAtLeast(96f - 0.5f)
        assertThat(number.bottom.value).isAtMost(screen.bottom.value - 24f + 0.5f)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun onAPhoneInLandscape_aLongStoreName_takesTheRoomAShortLabelLeaves_onOneLine() { // review of #288
        val name = "A store whose name is long enough to need more than the whole width of a landscape phone, " +
            "so that it has to be cut short at the end of the line"
        setScreen(card = card.copy(label = "Gold", store = card.store.copy(name = name)))

        val label = composeRule.onNodeWithText("Gold").getUnclippedBoundsInRoot()
        val store = composeRule.onNodeWithText(name).getUnclippedBoundsInRoot()
        val surface = composeRule.onNodeWithTag(BARCODE_SURFACE_TAG).getUnclippedBoundsInRoot()

        // The line is the surface's width; the label keeps its few letters and the name has the rest, cut, not wrapped.
        assertThat(label.right.value).isAtMost(store.left.value + 0.5f)
        assertThat(store.width.value).isGreaterThan(surface.width.value * 0.7f)
        assertThat(store.right.value).isAtMost(surface.right.value + 0.5f)
        assertThat(store.height.value).isLessThan(label.height.value * 1.5f)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun aTabletInLandscape_keepsTheFullBand_andTheTitleOnTwoLines() { // #234: only a phone gets the landscape layout
        assertTheBandsLayout(statusBar = 24.dp)
        val label = composeRule.onNodeWithText("Gold card").getUnclippedBoundsInRoot()
        val store = composeRule.onNodeWithText("Test Store").getUnclippedBoundsInRoot()
        assertThat(label.bottom.value).isAtMost(store.top.value + 0.5f)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-port")
    fun aShortPortraitWindow_keepsTheFullBand() { // #234: only a phone in landscape gets the slim band
        assertTheBandsLayout(statusBar = 24.dp)
    }

    @Test
    fun talkBack_readsTheBand_asAHeadingWithTheStoresName_overItsInitials() { // #210
        setScreen()

        assertTheBandIsAHeadingNamed("Test Store")
    }

    @Test
    fun talkBack_readsTheBand_asAHeadingWithTheStoresName_overItsLogo() { // #210
        setScreenWithALogo()

        assertTheBandIsAHeadingNamed("Test Store")
    }

    @Test
    fun beforeTheCardHasLoaded_theBandIsNoEmptyHeading() { // #210: the name is empty until Room emits
        setScreen(repository = notLoadedYet())

        composeRule.onAllNodes(isHeading()).assertCountEquals(0)
    }

    /** What TalkBack hears: the band's heading says the store's [name], and nothing anywhere spells out "TS". */
    private fun assertTheBandIsAHeadingNamed(name: String) {
        val heading = composeRule.onNode(isHeading() and hasAnyAncestor(hasTestTag(STORE_HEADER_TAG)))
        heading.assertContentDescriptionEquals(name)
        assertThat(heading.fetchSemanticsNode().config.getOrElse(SemanticsProperties.Text) { emptyList() }).isEmpty()
        composeRule.onAllNodesWithText("TS", substring = true).assertCountEquals(0)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun onADarkBrandColour_theBandsButtonsAreWhite() { // #210: the top bar drew them in onSurfaceVariant
        setScreen(color = "#1A1A1A", card = card.copy(store = card.store.copy(color = "#1A1A1A")))
        composeRule.waitForIdle()

        assertThat(backIconPixels()).contains(0xFFFFFFFF.toInt())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun onALightBrandColour_theBandsButtonsAreBlack() { // #210
        setScreen(color = "#FFEB3B", card = card.copy(store = card.store.copy(color = "#FFEB3B")))
        composeRule.waitForIdle()

        assertThat(backIconPixels()).contains(0xFF000000.toInt())
    }

    private fun backIconPixels(): Set<Int> {
        val pixels = composeRule.onNodeWithContentDescription("Back").captureToImage().toPixelMap()
        return buildSet { for (x in 0 until pixels.width) for (y in 0 until pixels.height) add(pixels[x, y].toArgb()) }
    }

    /** Whether the window draws dark status bar icons, as the system reads it (#233). */
    private val darkStatusBarIcons get() = composeRule.activity.window.let {
        WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars
    }

    /** The window's appearance before the screen opens, set opposite to what a test expects so it can fail. */
    private fun startWithDarkStatusBarIcons(dark: Boolean) = composeRule.runOnUiThread {
        composeRule.activity.window.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars = dark }
    }

    @Test
    fun onALightBrandColour_theStatusBarIconsAreDark() { // #233: light icons on yellow were hard to read
        startWithDarkStatusBarIcons(false)
        setScreen(color = "#FFEB3B", card = card.copy(store = card.store.copy(color = "#FFEB3B")))
        composeRule.waitForIdle()

        assertThat(darkStatusBarIcons).isTrue()
    }

    @Test
    fun onWhite_theStatusBarIconsAreDark() { // #340: white is a store colour
        startWithDarkStatusBarIcons(false)
        setScreen(color = "#FFFFFF", card = card.copy(store = card.store.copy(color = "#FFFFFF")))
        composeRule.waitForIdle()

        assertThat(darkStatusBarIcons).isTrue()
    }

    @Test
    fun onBlack_theStatusBarIconsAreLight() { // #340: black is a store colour
        startWithDarkStatusBarIcons(true)
        setScreen(color = "#000000", card = card.copy(store = card.store.copy(color = "#000000")))
        composeRule.waitForIdle()

        assertThat(darkStatusBarIcons).isFalse()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun onAWhiteBand_itsIconsAndTextMeetFourAndAHalfToOne() = assertTheBandReads("#FFFFFF", Color.White) // #340

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun onABlackBand_itsIconsAndTextMeetFourAndAHalfToOne() = assertTheBandReads("#000000", Color.Black) // #340

    private fun assertTheBandReads(hex: String, colour: Color) {
        setScreen(color = hex, card = card.copy(store = card.store.copy(color = hex)))

        val band = composeRule.onNodeWithTag(STORE_HEADER_TAG).captureToImage().toPixelMap()
        assertThat(contrastRatio(band.mostContrastingPixel(colour), colour)).isAtLeast(4.5)
    }

    @Test
    fun onADarkBrandColour_theStatusBarIconsAreLight() { // #233
        startWithDarkStatusBarIcons(true)
        setScreen(color = "#1A237E", card = card.copy(store = card.store.copy(color = "#1A237E")))
        composeRule.waitForIdle()

        assertThat(darkStatusBarIcons).isFalse()
    }

    @Test
    fun aStoresNewColour_setsTheStatusBarIcons() { // #233, #226: the stored colour, not the route's
        startWithDarkStatusBarIcons(false)
        val repository = FakeLoyaltyCardRepository(listOf(card.copy(store = card.store.copy(color = "#1A237E"))))
        setScreen(color = "#1A237E", repository = repository)
        composeRule.waitForIdle()

        repository.cards.value = listOf(card.copy(store = card.store.copy(color = "#FFEB3B")))
        composeRule.waitForIdle()

        assertThat(darkStatusBarIcons).isTrue()
    }

    @Test
    fun scanMode_drawsDarkStatusBarIconsOnItsWhite_andClosingGivesTheCardsBack() { // #233
        startWithDarkStatusBarIcons(true)
        setScreen(color = "#1A237E", card = card.copy(store = card.store.copy(color = "#1A237E")))

        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }
        composeRule.waitForIdle()
        assertThat(darkStatusBarIcons).isTrue()

        composeRule.onNodeWithTag("scanMode").performClick()
        composeRule.waitForIdle()
        assertThat(darkStatusBarIcons).isFalse()
    }

    @Test
    fun thePhotoViewer_drawsLightStatusBarIconsOnItsBlack_andClosingGivesTheCardsBack() { // #233
        startWithDarkStatusBarIcons(false)
        setScreen(color = "#FFEB3B", card = card.copy(frontPhotoPath = "front", store = card.store.copy(color = "#FFEB3B")))

        composeRule.onNodeWithContentDescription("Front photo").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertThat(darkStatusBarIcons).isFalse()

        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).performClick()
        composeRule.waitForIdle()
        assertThat(darkStatusBarIcons).isTrue()
    }

    @Test
    fun aCardWithOnlyABackPhoto_showsOnlyThat() { // #10
        setScreen(card = card.copy(backPhotoPath = "back"))

        composeRule.onNodeWithContentDescription("Back photo").assertExists()
        composeRule.onNodeWithContentDescription("Front photo").assertDoesNotExist()
    }

    @Test
    fun aCardWithoutPhotos_showsNone() { // #10
        setScreen()

        composeRule.onNodeWithText("0042").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Front photo").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Back photo").assertDoesNotExist()
    }

    @Test
    fun aPhotoWhoseFileIsMissing_showsNoThumbnail() { // #87: a cloud restore brings the row, not the file
        setScreen(card = card.copy(frontPhotoPath = "front", backPhotoPath = "lost"), photos = FakeCardPhotos("front"))

        // The thumbnail is the viewer's only way in, so no viewer opens for the missing photo either.
        composeRule.onNodeWithContentDescription("Front photo").assertExists()
        composeRule.onNodeWithContentDescription("Back photo").assertDoesNotExist()
    }

    @Test
    fun aCardWhosePhotoFilesAreAllMissing_showsNoPhotos() { // #87
        setScreen(card = card.copy(frontPhotoPath = "lost", backPhotoPath = "gone"), photos = FakeCardPhotos())

        composeRule.onNodeWithText("0042").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Front photo").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Back photo").assertDoesNotExist()
    }

    @Test
    fun tappingAPhoto_showsItFullScreen_andATapOrBackClosesIt() { // #10
        setScreen(card = card.copy(frontPhotoPath = "front", backPhotoPath = "back"))
        val inViewer = hasAnyAncestor(hasTestTag(PHOTO_VIEWER_TAG))

        composeRule.onNodeWithContentDescription("Back photo").performScrollTo().performClick()
        composeRule.onNode(hasContentDescription("Back photo") and inViewer, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).performClick()
        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Front photo").performScrollTo().performClick()
        composeRule.onNode(hasContentDescription("Front photo") and inViewer, useUnmergedTree = true).assertIsDisplayed()
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("0042").assertExists()
    }

    @Test
    fun theOpenPhoto_staysOpenWhenThePhoneTurns() { // #10: the card screen rotates
        val restorationTester = StateRestorationTester(composeRule)
        setScreen(card = card.copy(frontPhotoPath = "front"), restorationTester = restorationTester)
        composeRule.onNodeWithContentDescription("Front photo").performScrollTo().performClick()

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).assertIsDisplayed()
    }

    @Test
    fun scanMode_andThePhotoViewer_stayAboveTheNavigationBar() { // #108: found on a device, the number sat under it
        var view: android.view.View? = null
        setScreen(card = card.copy(frontPhotoPath = "front"), wrap = { content -> view = LocalView.current; content() })
        val bar = 96 // px
        val sendTheBar = {
            composeRule.runOnUiThread {
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bar))
                    .build()
                ViewCompat.dispatchApplyWindowInsets(view!!, insets)
            }
            composeRule.waitForIdle()
        }
        val screen = composeRule.onRoot().fetchSemanticsNode().boundsInRoot

        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }
        sendTheBar()
        val number = composeRule.onNode(hasText("0042") and hasAnyAncestor(hasTestTag("scanMode")), useUnmergedTree = true)
        assertThat(number.fetchSemanticsNode().boundsInRoot.bottom).isAtMost(screen.bottom - bar)

        composeRule.onNodeWithTag("scanMode").performClick()
        composeRule.onNodeWithContentDescription("Front photo").performScrollTo().performClick()
        sendTheBar()
        val photo = composeRule.onNode(hasContentDescription("Front photo") and hasAnyAncestor(hasTestTag(PHOTO_VIEWER_TAG)), useUnmergedTree = true)
        assertThat(photo.fetchSemanticsNode().boundsInRoot.bottom).isAtMost(screen.bottom - bar)
    }

    /** Lets [millis] of the main looper's time pass, which the card screen's ViewModel runs on here (no test dispatcher). */
    private fun stayFor(millis: Long) {
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(millis))
    }

    @Test
    fun aUse_isCountedOnceTheScreenHasBeenResumedFor2s() { // #292
        val repository = FakeLoyaltyCardRepository(listOf(card))
        setScreen(repository = repository)

        stayFor(1_900)
        assertThat(repository.cards.value.single().useCount).isEqualTo(0)
        stayFor(100)

        assertThat(repository.cards.value.single().useCount).isEqualTo(1)
    }

    @Test
    fun pausedBefore2s_countsNoUse_andTheReturnStartsAFresh2s() { // #292: Edit, Home, another app pause the screen
        val repository = FakeLoyaltyCardRepository(listOf(card))
        setScreen(repository = repository)

        stayFor(1_900)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        stayFor(10_000)
        assertThat(repository.cards.value.single().useCount).isEqualTo(0)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        stayFor(1_900)
        assertThat(repository.cards.value.single().useCount).isEqualTo(0)
        stayFor(100)

        assertThat(repository.cards.value.single().useCount).isEqualTo(1)
    }

    @Test
    fun withScanModeOpen_the2sRunOn() { // #292: scan mode is part of the card screen
        val repository = FakeLoyaltyCardRepository(listOf(card))
        setScreen(repository = repository)

        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }
        composeRule.onNodeWithTag("scanMode").assertExists()
        stayFor(2_000)

        assertThat(repository.cards.value.single().useCount).isEqualTo(1)
    }

    @Test
    fun withThePhotoViewerOpen_the2sRunOn() { // #292
        val withAPhoto = card.copy(frontPhotoPath = "front")
        val repository = FakeLoyaltyCardRepository(listOf(withAPhoto))
        setScreen(card = withAPhoto, repository = repository)

        composeRule.onNodeWithContentDescription("Front photo").performScrollTo().performClick()
        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).assertExists()
        stayFor(2_000)

        assertThat(repository.cards.value.single().useCount).isEqualTo(1)
    }

    @Test
    fun withTheDeleteDialogOpen_the2sRunOn() { // #292: the dialog's window doesn't pause the screen
        val repository = FakeLoyaltyCardRepository(listOf(card))
        setScreen(repository = repository)

        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete this card?").assertIsDisplayed()
        stayFor(2_000)

        assertThat(repository.cards.value.single().useCount).isEqualTo(1)
    }

    @Test
    fun scanMode_showsNoNote() { // #9: barcode and number only
        setScreen(card = card.copy(note = "PIN hint: birthday"))
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }

        val inScanMode = hasAnyAncestor(hasTestTag("scanMode"))
        composeRule.onNode(hasText("0042") and inScanMode, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasText("PIN hint: birthday") and inScanMode, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun showsTheNumberFormattedByTheStoresRule() { // #1: the display number is derived, not stored
        val rule = CardNumberRule(
            id = "example",
            format = BarcodeFormat.CODE_128,
            minLength = 9,
            maxLength = 9,
            display = CardNumberRule.Display(pattern = "### ### ###"),
        )
        setScreen(card = aLoyaltyCard(store = aStore(cardNumberRule = rule), number = "123456789"))

        composeRule.onNodeWithText("123 456 789").assertIsDisplayed()
    }

    @Test
    fun showsTheCardsBarcode() {
        setScreen()

        composeRule.onNodeWithContentDescription("Barcode").assertIsDisplayed()
    }

    @Test
    fun cardWithNothingToEncode_showsNoBarcode() {
        setScreen(card = aLoyaltyCard(number = ""))

        composeRule.onNodeWithContentDescription("Barcode").assertDoesNotExist()
        // Guard only: a card not yet loaded has empty content too, and says nothing about its barcode.
        composeRule.onNodeWithText("This number is too long to show as a barcode.").assertDoesNotExist()
    }

    @Test
    fun contentTooLongForAnyBarcode_showsTheNumberAndSaysTheBarcodeCantBeShown() { // #285
        // QR 40-L holds 7089 digits; every 1D barcode of 7090 is far wider than the card screen draws readably.
        val number = "1".repeat(7090)
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.QR_CODE), number = number))

        composeRule.onNodeWithContentDescription("Barcode").assertDoesNotExist()
        composeRule.onNodeWithText("This number is too long to show as a barcode.").assertIsDisplayed()
        composeRule.onNodeWithText(number).assertExists()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_contentTooLongForAnyBarcode_saysSoInHungarian() { // #285
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.QR_CODE), number = "1".repeat(7090)))

        composeRule.onNodeWithText("Ez a szám túl hosszú ahhoz, hogy vonalkódként megjelenjen.").assertIsDisplayed()
    }

    @Test
    fun cardDrawnInAFallbackFormat_namesTheFormatDrawn() { // #35: ZXing can't write DataBar; GS1 data stays GS1 (#45)
        val dataBarStore = aStore(defaultBarcodeFormat = BarcodeFormat.DATABAR)
        setScreen(card = aLoyaltyCard(store = dataBarStore, number = "0109012345678901"))

        composeRule.onNodeWithText("Shown as GS1-128").assertIsDisplayed()
    }

    @Test
    fun contentNotEvenCode128CanHold_namesQrAsTheFormatDrawn() { // #35
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.EAN_13), number = "Café"))

        composeRule.onNodeWithText("Shown as QR code").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_contentNotEvenCode128CanHold_namesQrInHungarian() { // #72
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.EAN_13), number = "Café"))

        composeRule.onNodeWithText("Megjelenítve: QR-kód").assertIsDisplayed()
    }

    @Test
    fun scannedGs1_128Card_isDrawnAsGs1_128_withNoFormatNote() { // #33: drawn with its FNC1, not as plain Code 128
        setScreen(card = aLoyaltyCard(number = "9799123456789012", scannedFormat = BarcodeFormat.GS1_128))

        composeRule.onNodeWithContentDescription("Barcode").assertExists()
        composeRule.onNodeWithText("Shown as", substring = true).assertDoesNotExist()
        // #54 guard: the FNC1 drawn in front is the GS1 mark, not a different number.
        composeRule.onNodeWithText("Barcode encodes", substring = true).assertDoesNotExist()
    }

    @Test
    fun aNumberOneDigitShort_namesTheNumberTheBarcodeEncodes() { // #54: ZXing adds the check digit it computes
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.EAN_13), number = "590123412345"))

        composeRule.onNodeWithText("Barcode encodes 5901234123457").assertIsDisplayed()
        composeRule.onNodeWithText("590123412345").assertIsDisplayed()
        composeRule.onNodeWithText("Shown as", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_aNumberOneDigitShort_namesTheNumberInHungarian() { // #54
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.EAN_13), number = "590123412345"))

        composeRule.onNodeWithText("A vonalkód tartalma: 5901234123457").assertIsDisplayed()
    }

    @Test
    fun aFullLengthEan13_showsNoEncodesNote() { // #54
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.EAN_13), number = "5901234123457"))

        composeRule.onNodeWithContentDescription("Barcode").assertExists()
        composeRule.onNodeWithText("Barcode encodes", substring = true).assertDoesNotExist()
    }

    @Test
    fun aNumberFormattedByTheStoresRule_showsNoEncodesNote() { // #54: the note compares the content, not the display
        val rule = CardNumberRule(
            id = "example",
            format = BarcodeFormat.EAN_13,
            minLength = 13,
            maxLength = 13,
            checkDigit = CardNumberRule.CheckDigit(CheckDigitAlgorithm.GTIN_MOD10, CardNumberRule.CheckDigit.Mode.VERIFY),
            display = CardNumberRule.Display(pattern = "# ###### ######"),
        )
        setScreen(card = aLoyaltyCard(store = aStore(cardNumberRule = rule), number = "5901234123457"))

        composeRule.onNodeWithText("5 901234 123457").assertIsDisplayed()
        composeRule.onNodeWithText("Barcode encodes", substring = true).assertDoesNotExist()
    }

    @Test
    fun cardDrawnInItsOwnFormat_showsNoFormatNote() { // #35
        setScreen()

        composeRule.onNodeWithText("Shown as", substring = true).assertDoesNotExist()
    }

    @Test
    fun tappingTheNumber_copiesItAsShown() {
        val rule = CardNumberRule(
            id = "example",
            format = BarcodeFormat.CODE_128,
            minLength = 9,
            maxLength = 9,
            display = CardNumberRule.Display(pattern = "### ### ###"),
        )
        setScreen(card = aLoyaltyCard(store = aStore(cardNumberRule = rule), number = "123456789"))

        composeRule.onNodeWithText("123 456 789").performClick()

        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { clipboard.primaryClip != null }
        assertThat(clipboard.primaryClip!!.getItemAt(0).text.toString()).isEqualTo("123 456 789")
    }

    @Test
    @Config(sdk = [32])
    fun onAndroid12OrOlder_copyingTheNumber_saysSo() { // Android 13+ confirms a copy itself
        setScreen()

        composeRule.onNodeWithText("0042").performClick()

        assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo("Number copied")
    }

    @Test
    @Config(sdk = [32])
    fun theCopyToast_readsComposeResources() { // #126
        // Compose updates LocalConfiguration and LocalResources on a configuration change it handles; LocalContext's
        // resources don't follow it. The app recreates its activity on a locale change today, so this pins where the
        // text is read (lint's LocalContextGetResourceValueCall) rather than a bug a user can hit.
        val english = composeRule.activity.resources
        val hungarian = composeRule.activity.createConfigurationContext(
            Configuration(english.configuration).apply { setLocales(LocaleList(Locale.forLanguageTag("hu"))) },
        ).resources
        var resources by mutableStateOf(english)
        setScreen(wrap = { content ->
            CompositionLocalProvider(LocalConfiguration provides resources.configuration, LocalResources provides resources) {
                content()
            }
        })

        resources = hungarian
        composeRule.waitForIdle()
        composeRule.onNodeWithText("0042").performClick()

        assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo("Szám másolva")
    }

    @Test
    @Config(sdk = [32], qualifiers = "+hu")
    fun inHungarian_copyingTheNumber_saysSoInHungarian() { // #72
        setScreen()

        composeRule.onNodeWithText("0042").performClick()

        assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo("Szám másolva")
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { clipboard.primaryClip != null }
        assertThat(clipboard.primaryClipDescription!!.label.toString()).isEqualTo("Kártyaszám")
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_everyTextOnTheCard_isTranslated() { // #72
        // A DataBar card is drawn as GS1-128, so the screen names the format drawn.
        val card = aLoyaltyCard(
            label = "Gold card",
            store = aStore(name = "Test Store", defaultBarcodeFormat = BarcodeFormat.DATABAR),
            number = "0109012345678901",
            note = "PIN hint",
            frontPhotoPath = "front",
            backPhotoPath = "back",
        )
        val repository = FakeLoyaltyCardRepository(listOf(card))
        setScreen(card = card, repository = repository, added = true)
        val shown = ShownTexts(composeRule)
        shown.collect()

        composeRule.onNodeWithContentDescription("Hátoldali fotó").performScrollTo().performClick()
        shown.collect()
        composeRule.onNodeWithTag(PHOTO_VIEWER_TAG).performClick()
        composeRule.onNodeWithContentDescription("Vonalkód").performScrollTo().performTouchInput { doubleClick() }
        shown.collect()
        composeRule.onNodeWithTag("scanMode").performClick()
        composeRule.onNodeWithContentDescription("Törlés").performClick()
        shown.collect()
        repository.deleteFailure = IllegalStateException("disk I/O error")
        composeRule.onNode(hasText("Törlés") and hasAnyAncestor(isDialog())).performClick()
        shown.collect()

        shown.assertSeen(
            "Kártya hozzáadva", "Újabb hozzáadása", "Megjelenítve: GS1-128", "Előoldali fotó", "Hátoldali fotó",
            "Teljes képernyő bezárása", "Törlöd ezt a kártyát?", "Nem sikerült törölni a kártyát. Próbáld újra.",
            "Szám másolása", "Vissza", "Kártya megosztása",
        )
        // "TS": the store's initials in the band, from its name (the test's unmerged tree keeps them; TalkBack doesn't).
        shown.assertEveryTextIsTranslated("Test Store", "TS", "Gold card", card.displayNumber, "PIN hint")
    }

    @Test
    fun shareCard_sharesTheWarningAndTheCardsLink() { // #25
        val shared = mutableListOf<String>()
        setScreen(cardShare = { shared += it })

        composeRule.onNodeWithText("Share card").performScrollTo().performClick()

        assertThat(shared).hasSize(1)
        val (warning, link) = shared.single().split("\n")
        assertThat(warning).isEqualTo(
            "Test Store, Gold card: a LoyScan card. Whoever opens this link can add it to LoyScan and use the card, " +
                "with its points or benefits."
        )
        assertThat(link).startsWith("https://bdaniel.app/loyscan/add#")
        val read = CardLink.read(link.substringAfter('#')) as LinkRead.Card
        assertThat(read.card.store.name).isEqualTo("Test Store")
        assertThat(read.card.label).isEqualTo("Gold card")
        assertThat(read.card.number).isEqualTo("0042")
    }

    @Test
    fun shareCard_isOff_beforeTheCardHasLoaded() { // #25
        setScreen(repository = notLoadedYet())

        composeRule.onNodeWithText("Share card").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("This card is too long to share as a link.").assertDoesNotExist()
    }

    @Test
    fun shareCard_isOff_forACardTooBigForALink() { // #25: a label over the link's cap
        val shared = mutableListOf<String>()
        setScreen(card = card.copy(label = "l".repeat(501)), cardShare = { shared += it })

        composeRule.onNodeWithText("Share card").performScrollTo().assertIsNotEnabled().performClick()

        assertThat(shared).isEmpty()
        composeRule.onNodeWithText("This card is too long to share as a link.").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theSharedWarning_isInHungarian() { // #25
        val shared = mutableListOf<String>()
        setScreen(cardShare = { shared += it })

        composeRule.onNodeWithText("Kártya megosztása").performScrollTo().performClick()

        assertThat(shared.single().substringBefore("\n")).isEqualTo(
            "Test Store, Gold card: LoyScan-kártya. Aki megnyitja ezt a linket, hozzáadhatja a LoyScanhez, és " +
                "használhatja a kártyát a pontjaival, kedvezményeivel együtt."
        )
    }

    /** This screen's card ([card]) as the link "Show as QR" draws (#25 slice 2), encoded by hand. */
    private val cardsLink = "https://bdaniel.app/loyscan/add#" +
        // {"v":1,"store":{"id":"test-store","custom":false,"name":"Test Store","color":"#336699","format":"CODE_128"},
        // "label":"Gold card","number":"0042","barcodeFormat":"CODE_128"}, base64url without padding.
        "eyJ2IjoxLCJzdG9yZSI6eyJpZCI6InRlc3Qtc3RvcmUiLCJjdXN0b20iOmZhbHNlLCJuYW1lIjoiVGVzdCBTdG9yZSIsImNvbG9yIjoiIzMz" +
        "NjY5OSIsImZvcm1hdCI6IkNPREVfMTI4In0sImxhYmVsIjoiR29sZCBjYXJkIiwibnVtYmVyIjoiMDA0MiIsImJhcmNvZGVGb3JtYXQiOiJD" +
        "T0RFXzEyOCJ9"

    /** A card whose link is within the link's caps but over a QR code's 2,953 bytes. */
    private val cardTooBigForAQrCode = card.copy(number = "7".repeat(2_300))

    private val qrDialogText = "Whoever scans this code can add the card to LoyScan and use it, with its points or benefits."

    private fun openTheQrDialog() {
        composeRule.onNodeWithText("Show as QR").performScrollTo().performClick()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun showAsQr_opensADialog_whoseCodeReadsAsTheCardsLink_withTheWarning() { // #25 slice 2
        setScreen()

        openTheQrDialog()

        composeRule.onNode(hasText(qrDialogText) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        val image = composeRule.onNodeWithTag(CARD_LINK_QR_TAG).captureToImage()
        val pixels = IntArray(image.width * image.height).also { image.readPixels(it) }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(image.width, image.height, pixels)))
        assertThat(QRCodeReader().decode(bitmap, mapOf(DecodeHintType.TRY_HARDER to true)).text).isEqualTo(cardsLink)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun theQrDialog_onAPhoneInLandscape_showsTheWarning_andACodeThatStillReads() { // #25 slice 2 review
        setScreen()

        openTheQrDialog()

        composeRule.onNode(hasText(qrDialogText) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(hasText("Close") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.assertTextFitsAndDoesNotOverlap(under = hasTestTag(CARD_LINK_QR_TAG))
        val image = composeRule.onNodeWithTag(CARD_LINK_QR_TAG).captureToImage()
        val pixels = IntArray(image.width * image.height).also { image.readPixels(it) }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(image.width, image.height, pixels)))
        assertThat(QRCodeReader().decode(bitmap, mapOf(DecodeHintType.TRY_HARDER to true)).text).isEqualTo(cardsLink)
    }

    @Test
    fun theQrDialog_closesBackToTheCard() { // #25 slice 2
        setScreen()
        openTheQrDialog()

        composeRule.onNode(hasText("Close") and hasAnyAncestor(isDialog())).performClick()

        composeRule.onNodeWithTag(CARD_LINK_QR_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("0042").assertIsDisplayed()
    }

    @Test
    fun theQrDialog_staysOpenThroughARotation() { // #25 slice 2
        val restorationTester = StateRestorationTester(composeRule)
        setScreen(restorationTester = restorationTester)
        openTheQrDialog()

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithTag(CARD_LINK_QR_TAG).assertIsDisplayed()
    }

    @Test
    fun aCardGoneWhileTheQrDialogIsOpen_closesIt_forGood() { // #25 slice 2, as #67
        val repository = FakeLoyaltyCardRepository(listOf(card))
        setScreen(repository = repository)
        openTheQrDialog()
        composeRule.onNodeWithTag(CARD_LINK_QR_TAG).assertIsDisplayed()

        repository.cards.value = emptyList()
        composeRule.onNodeWithTag(CARD_LINK_QR_TAG).assertDoesNotExist()
        repository.cards.value = listOf(card)

        composeRule.onNodeWithText("0042").assertIsDisplayed()
        composeRule.onNodeWithTag(CARD_LINK_QR_TAG).assertDoesNotExist()
    }

    @Test
    fun showAsQr_isOff_forACardWhoseLinkIsTooLongForAQrCode_andSaysWhy_whileShareStaysOn() { // #25 slice 2
        setScreen(card = cardTooBigForAQrCode)

        composeRule.onNodeWithText("Show as QR").performScrollTo().assertIsNotEnabled().performClick()

        composeRule.onNodeWithTag(CARD_LINK_QR_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("This card's link is too long for a QR code.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Share card").assertIsEnabled()
    }

    @Test
    fun showAsQr_isOff_forACardTooBigForALink_withoutTheQrReason() { // #25 slice 2
        setScreen(card = card.copy(label = "l".repeat(501)))

        composeRule.onNodeWithText("Show as QR").performScrollTo().assertIsNotEnabled()
        // The link's own reason covers it.
        composeRule.onNodeWithText("This card's link is too long for a QR code.").assertDoesNotExist()
    }

    @Test
    fun showAsQr_isOff_beforeTheCardHasLoaded() { // #25 slice 2
        setScreen(repository = notLoadedYet())

        composeRule.onNodeWithText("Show as QR").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("This card's link is too long for a QR code.").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theQrDialog_isInHungarian() { // #25 slice 2
        setScreen()
        val shown = ShownTexts(composeRule)

        composeRule.onNodeWithText("Megjelenítés QR-kódként").performScrollTo().performClick()
        shown.collect()

        shown.assertSeen(
            "Aki beolvassa ezt a kódot, hozzáadhatja a kártyát a LoyScanhez, és használhatja a pontjaival, " +
                "kedvezményeivel együtt.",
            "Bezárás",
        )
        shown.assertEveryTextIsTranslated("Test Store", "TS", "Gold card", card.displayNumber)
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_theQrReason_isInHungarian() { // #25 slice 2
        setScreen(card = cardTooBigForAQrCode)

        composeRule.onNodeWithText("Ennek a kártyának a linkje túl hosszú egy QR-kódhoz.").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "hu-w320dp-h470dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_inHungarian_theShareButtonsAndTheQrReasonFit() { // #25 slice 2
        setScreen(card = cardTooBigForAQrCode, wrap = { content -> WithFontScale(2f, content) })
        composeRule.onNodeWithText("Ennek a kártyának a linkje túl hosszú egy QR-kódhoz.").performScrollTo()

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @Config(qualifiers = "hu-w320dp-h470dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_inHungarian_theQrDialogsTextsFit() { // #25 slice 2
        setScreen(wrap = { content -> WithFontScale(2f, content) })
        composeRule.onNodeWithText("Megjelenítés QR-kódként").performScrollTo().performClick()

        composeRule.assertTextFitsAndDoesNotOverlap(under = hasTestTag(CARD_LINK_QR_TAG))
    }

    @Test
    fun turnsTheScreenToFullBrightness() {
        setScreen()

        assertThat(composeRule.activity.window.attributes.screenBrightness).isEqualTo(BRIGHTNESS_OVERRIDE_FULL)
    }

    @Test
    fun doubleTappingTheBarcode_opensScanMode_whichKeepsTheScreenOn() {
        setScreen()

        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }

        composeRule.onNodeWithTag("scanMode").assertIsDisplayed()
        assertThat(keepsScreenOn).isTrue()
    }

    @Test
    fun scanMode_backClosesIt_andLetsTheScreenSleep() {
        setScreen()
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }
        composeRule.onNodeWithTag("scanMode").assertIsDisplayed()

        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }

        composeRule.onNodeWithTag("scanMode").assertDoesNotExist()
        assertThat(keepsScreenOn).isFalse()
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp")
    fun scanMode_inLandscape_keepsTheNumberUnderA2dBarcode() {
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.QR_CODE), number = "0042"))
        composeRule.onNodeWithContentDescription("Barcode").performScrollTo().performTouchInput { doubleClick() }

        // Unmerged: the clickable scan-mode surface merges its children into one node.
        composeRule.onNode(hasText("0042") and hasAnyAncestor(hasTestTag("scanMode")), useUnmergedTree = true)
            .assertIsDisplayed()
        // As large as the height the number leaves, not the card screen's 160dp (#212).
        val bounds = scanModeBarcode.getBoundsInRoot()
        assertThat(bounds.height.value).isGreaterThan(250f)
        assertThat(bounds.width.value).isWithin(1f).of(bounds.height.value)
    }

    private val scanModeBarcode get() = composeRule.onNode(
        hasContentDescription("Barcode") and hasAnyAncestor(hasTestTag("scanMode")),
        useUnmergedTree = true,
    )

    @Test
    fun scanMode_inPortrait_runsA1dBarcodeAlongTheLongSide() { // #34
        setScreen() // a Code 128 card
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }

        val bounds = scanModeBarcode.getBoundsInRoot()

        // The full width inside the padding, and the height the number leaves: far more than the 200dp it had.
        assertThat(bounds.width.value).isWithin(1f).of(411f - 48f)
        assertThat(bounds.height.value).isGreaterThan(600f)
        composeRule.onNode(hasText("0042") and hasAnyAncestor(hasTestTag("scanMode")), useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp")
    fun scanMode_inLandscape_drawsA1dBarcodeAcrossTheWidth() { // #34: the long side already is the width
        setScreen()
        composeRule.onNodeWithContentDescription("Barcode").performScrollTo().performTouchInput { doubleClick() }

        val bounds = scanModeBarcode.getBoundsInRoot()

        assertThat(bounds.width.value).isWithin(1f).of(891f - 48f)
        assertThat(bounds.height.value).isAtMost(200f)
    }

    @Test
    fun scanMode_inPortrait_keepsA2dBarcodeSquare() { // #34
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.QR_CODE), number = "0042"))
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }

        val bounds = scanModeBarcode.getBoundsInRoot()

        assertThat(bounds.width.value).isWithin(1f).of(411f - 48f)
        assertThat(bounds.height.value).isWithin(1f).of(bounds.width.value)
    }

    @Test
    fun scanMode_forAFallbackCard_showsNoFormatNote() { // #37: the note stays on the detail card
        val dataBarStore = aStore(defaultBarcodeFormat = BarcodeFormat.DATABAR)
        setScreen(card = aLoyaltyCard(store = dataBarStore, number = "0109012345678901"))
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }

        val inScanMode = hasAnyAncestor(hasTestTag("scanMode"))
        // The card does fall back: the detail card under the overlay has the note.
        composeRule.onNode(hasText("Shown as GS1-128") and !inScanMode, useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("0109012345678901") and inScanMode, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasText("Shown as", substring = true) and inScanMode, useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun scanMode_forAShortEanCard_showsNoEncodesNote() { // #54, as #37: scan mode is barcode and number only
        setScreen(card = aLoyaltyCard(store = aStore(defaultBarcodeFormat = BarcodeFormat.EAN_13), number = "590123412345"))
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }

        val inScanMode = hasAnyAncestor(hasTestTag("scanMode"))
        composeRule.onNode(hasText("Barcode encodes 5901234123457") and !inScanMode, useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("590123412345") and inScanMode, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasText("Barcode encodes", substring = true) and inScanMode, useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun scanMode_showsTheBarcode_overTheWholeScreen() { // #178: the Play listing says a double-tap shows it full screen
        setScreen()
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }

        val screen = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertThat(composeRule.onNodeWithTag("scanMode").fetchSemanticsNode().boundsInRoot).isEqualTo(screen)
        composeRule.onNode(hasContentDescription("Barcode") and hasAnyAncestor(hasTestTag("scanMode")), useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun scanMode_tapClosesIt() {
        setScreen()
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }

        composeRule.onNodeWithTag("scanMode").performClick()

        composeRule.onNodeWithTag("scanMode").assertDoesNotExist()
    }

    @Test
    fun backArrow_navigatesBack() {
        var wentBack = false
        setScreen(onBack = { wentBack = true })

        composeRule.onNodeWithContentDescription("Back").performClick()

        assertThat(wentBack).isTrue()
    }

    @Test
    fun editAction_opensTheCardsForm() { // #8
        val edited = mutableListOf<Pair<String, String>>()
        setScreen(onEdit = { cardId, storeId -> edited += cardId to storeId })

        composeRule.onNodeWithContentDescription("Edit").performClick()

        assertThat(edited).containsExactly(card.id to card.store.id)
    }

    @Test
    fun aCardJustAdded_saysSo_andOffersToAddAnother() { // #6
        var addedAnother = false
        setScreen(added = true, onAddAnother = { addedAnother = true })

        composeRule.onNodeWithText("Card added").assertIsDisplayed()
        composeRule.onNodeWithText("Add another").performClick()

        assertThat(addedAnother).isTrue()
    }

    @Test
    fun aCardOpenedOtherwise_offersNoOtherCard() { // #6: from the list, or after an edit
        setScreen()

        composeRule.onNodeWithText("Card added").assertDoesNotExist()
        composeRule.onNodeWithText("Add another").assertDoesNotExist()
    }

    @Test
    fun theOffer_goesAway_andDoesNotComeBack_onceItHasTimedOut() { // #6
        val restorationTester = StateRestorationTester(composeRule)
        setScreen(added = true, restorationTester = restorationTester)
        composeRule.onNodeWithText("Card added").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(SNACKBAR_LONG_MS + 1_000)
        composeRule.onNodeWithText("Card added").assertDoesNotExist()
        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Card added").assertDoesNotExist()
    }

    @Test
    fun theOffer_doesNotComeBack_afterAddAnother() { // #6: Back from the picker returns to this card
        val restorationTester = StateRestorationTester(composeRule)
        setScreen(added = true, restorationTester = restorationTester)
        composeRule.onNodeWithText("Add another").performClick()

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Card added").assertDoesNotExist()
    }

    @Test
    fun theOffer_doesNotComeBack_afterEdit() { // review of #6: Back from the form returned to the card, offering again
        val restorationTester = StateRestorationTester(composeRule)
        setScreen(added = true, restorationTester = restorationTester)
        composeRule.onNodeWithText("Card added").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Edit").performClick()

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Card added").assertDoesNotExist()
    }

    @Test
    fun theOffer_waitsWhileScanModeIsOpen() { // review of #6: scan mode hid it while it timed out
        setScreen(added = true)
        composeRule.onNodeWithText("Card added").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Barcode").performTouchInput { doubleClick() }
        composeRule.onNodeWithTag("scanMode").assertExists()

        composeRule.mainClock.advanceTimeBy(SNACKBAR_LONG_MS + 1_000)
        composeRule.onNodeWithText("Add another").assertDoesNotExist()
        composeRule.onNodeWithTag("scanMode").performClick()

        composeRule.onNodeWithText("Card added").assertIsDisplayed()
    }

    @Test
    fun theOffer_isMadeAgain_whenTheScreenIsRecreatedWhileItShows() { // #6: the card screen turns with the phone
        val restorationTester = StateRestorationTester(composeRule)
        setScreen(added = true, restorationTester = restorationTester)
        composeRule.onNodeWithText("Card added").assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Card added").assertIsDisplayed()
    }

    @Test
    fun editAction_isDisabledUntilTheCardHasLoaded() { // review of #8: an empty id would open a blank form
        setScreen(repository = notLoadedYet())

        composeRule.onNodeWithContentDescription("Edit").assertIsNotEnabled()
    }

    @Test
    fun aDeleteThatFailed_isNotSaidAgain_whenTheDialogOpensNext() { // review of #8
        val repository = FakeLoyaltyCardRepository(listOf(card)).apply { deleteFailure = IllegalStateException("disk I/O error") }
        setScreen(repository = repository)
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithContentDescription("Delete").performClick()

        composeRule.onNodeWithText("The card couldn't be deleted. Try again.").assertDoesNotExist()
        composeRule.onNodeWithText("It is removed from this phone for good.").assertIsDisplayed()
    }

    @Test
    fun deleteAction_asksFirst_andCancelKeepsTheCard() { // #8
        val repository = FakeLoyaltyCardRepository(listOf(card))
        var wentBack = false
        setScreen(repository = repository, onBack = { wentBack = true })

        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete this card?").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithText("Delete this card?").assertDoesNotExist()
        assertThat(repository.cards.value.map { it.id }).containsExactly(card.id)
        assertThat(wentBack).isFalse()
    }

    @Test
    fun confirmingDelete_deletesTheCard_andGoesBack() { // #8
        val repository = FakeLoyaltyCardRepository(listOf(card))
        var wentBack = false
        setScreen(repository = repository, onBack = { wentBack = true })

        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete").performClick()

        composeRule.waitUntil(WAIT_TIMEOUT_MS) { wentBack }
        assertThat(repository.cards.value).isEmpty()
    }

    @Test
    fun aDeleteThatFails_saysSo_andStaysOnTheCard() { // #8
        val repository = FakeLoyaltyCardRepository(listOf(card)).apply { deleteFailure = IllegalStateException("disk I/O error") }
        var wentBack = false
        setScreen(repository = repository, onBack = { wentBack = true })

        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete").performClick()

        composeRule.onNodeWithText("The card couldn't be deleted. Try again.").assertIsDisplayed()
        assertThat(repository.cards.value.map { it.id }).containsExactly(card.id)
        assertThat(wentBack).isFalse()
    }

    @Test
    fun aTileOpeningTheCard_growsIntoTheScreen_beforeTheCardHasLoaded() { // #16: the key came from the loaded card
        val notLoadedYet = notLoadedYet()
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = card.id, color = "#336699")), notLoadedYet, FakeCardPhotos())
        var showDetail by mutableStateOf(false)
        val widths = mutableListOf<Int>()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            SharedTransitionLayout {
                AnimatedContent(targetState = showDetail, label = "tile to detail") { detail ->
                    if (detail) {
                        DetailScreen(
                            cardId = card.id,
                            color = "#336699",
                            animatedVisibilityScope = this,
                            modifier = Modifier.onSizeChanged { widths += it.width },
                            directions = DetailDirections(toBack = {}, toEdit = { _, _ -> }, toAddCard = {}),
                            viewModel = viewModel,
                        )
                    } else {
                        CardItem(animatedVisibilityScope = this, card = card, onClick = {}, modifier = Modifier.width(TILE_SIZE))
                    }
                }
            }
        }

        composeRule.runOnIdle { showDetail = true }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(100)

        // A matched shared element starts at the list tile's bounds; an unmatched one would fill the screen at once.
        assertThat(viewModel.card.value).isEqualTo(LoyaltyCard.EMPTY)
        assertThat(widths.first()).isEqualTo(with(composeRule.density) { TILE_SIZE.roundToPx() })
    }

    @Test
    fun emptyStoreColor_doesNotCrash() { // #14
        setScreen(color = "")

        composeRule.onNodeWithText("Gold card").assertIsDisplayed()
    }

    @Test
    fun malformedStoreColor_doesNotCrash() { // #14
        setScreen(color = "not a colour")

        composeRule.onNodeWithText("Gold card").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun aStoresNewColour_isShownOnTheOpenCard_inTheBand() { // #226: the route's colour stayed
        val repository = FakeLoyaltyCardRepository(listOf(card))
        setScreen(color = "#336699", repository = repository)
        composeRule.waitForIdle()

        repository.cards.value = listOf(card.copy(store = card.store.copy(color = "#C62828")))
        composeRule.waitForIdle()

        assertThat(headerPixel()).isEqualTo(0xFFC62828.toInt())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun beforeTheCardHasLoaded_theBand_isInTheRoutesColour() { // the transition's first frames
        setScreen(color = "#336699", repository = notLoadedYet())
        composeRule.waitForIdle()

        assertThat(headerPixel()).isEqualTo(0xFF336699.toInt())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun anEmptyStoredColour_fallsBackToSurfaceVariant() { // #14, #226
        setScreen(color = "#336699", card = card.copy(store = card.store.copy(color = "")))
        composeRule.waitForIdle()

        assertThat(headerPixel()).isEqualTo(BASELINE_LIGHT_SURFACE_VARIANT)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
    fun aMalformedStoredColour_fallsBackToSurfaceVariant() { // #14, #226
        setScreen(color = "#336699", card = card.copy(store = card.store.copy(color = "not a colour")))
        composeRule.waitForIdle()

        assertThat(headerPixel()).isEqualTo(BASELINE_LIGHT_SURFACE_VARIANT)
    }

    /** The band's top-left corner, clear of the Back button and of the logo or initials. */
    private fun headerPixel(): Int {
        val header = composeRule.onNodeWithTag(STORE_HEADER_TAG).captureToImage().toPixelMap()
        return header[4, 4].toArgb()
    }

    private companion object {
        /** 12:00 on 2026-12-02 in Budapest (UTC+1 in winter): the usage line's "now" (#292). */
        val NOW_IN_BUDAPEST: Clock = Clock.fixed(Instant.parse("2026-12-02T11:00:00Z"), ZoneOffset.UTC)
        val BUDAPEST: ZoneId = ZoneId.of("Europe/Budapest")
        /** 23:59 on 2026-12-01 in Budapest: yesterday. */
        val YESTERDAY_EVENING: Instant = Instant.parse("2026-12-01T22:59:00Z")

        val TILE_SIZE = 80.dp
        /** Material 3's baseline light `surfaceVariant` (the test isn't in the app's theme), written out by hand. */
        val BASELINE_LIGHT_SURFACE_VARIANT = 0xFFE7E0EC.toInt()
        /** `SnackbarDuration.Long` without accessibility services. */
        const val SNACKBAR_LONG_MS = 10_000L
    }
}
