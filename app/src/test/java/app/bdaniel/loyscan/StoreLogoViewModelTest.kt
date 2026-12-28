package app.bdaniel.loyscan

import app.bdaniel.loyscan.domain.LogoStyle
import app.bdaniel.loyscan.domain.LogoTreatment
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.photos.LogoPicture
import app.bdaniel.loyscan.data.photos.PhotoCrop
import app.bdaniel.loyscan.testing.FakeCardPhotos
import app.bdaniel.loyscan.testing.FakeLoyaltyCardRepository
import app.bdaniel.loyscan.testing.FakeStoreRepository
import app.bdaniel.loyscan.testing.MainDispatcherRule
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.keep
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/** A store's logo screen (#151). Reads its route (`StoreLogo.storeId`), which needs a Bundle, so it runs on Robolectric. */
@RunWith(AndroidJUnit4::class)
class StoreLogoViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val photos = FakeCardPhotos()
    private val stores = FakeStoreRepository(listOf(aStore(id = "shop", name = "Shop"), aStore(id = "other", name = "Other")), photos)
    private val cards = FakeLoyaltyCardRepository()
    private val picked: Uri = Uri.parse("content://media/picker/0/1")
    private val square = PhotoCrop(0.25f, 0f, 0.75f, 1f)

    @Test
    fun theScreen_startsAsTheStore_withItsLogo() = runTest {
        stores.setLogo("shop", "logo")
        photos.stored += "logo"

        val state = viewModel().state.value

        assertThat(state.store?.name).isEqualTo("Shop")
        assertThat(state.store?.logo).isEqualTo("logo")
        assertThat(state.ready).isTrue()
    }

    @Test
    fun aLogoWhoseFileIsMissing_isNoLogo() = runTest { // as a missing photo (#87)
        stores.setLogo("shop", "lost")

        val state = viewModel().state.value

        assertThat(state.store?.name).isEqualTo("Shop")
        assertThat(state.store?.logo).isNull()
    }

    @Test
    fun aStoreThatIsGone_saysSo_andTakesNoLogo() = runTest {
        val viewModel = viewModel(storeId = "gone")

        viewModel.onPicked(picked)

        assertThat(viewModel.state.value.storeGone).isTrue()
        assertThat(viewModel.state.value.ready).isFalse()
        assertThat(photos.staged).isEmpty()
    }

    @Test
    fun aPickedPicture_opensTheCrop_andTheCropBecomesTheStoresLogo() = runTest {
        val viewModel = viewModel()

        viewModel.onPicked(picked)
        assertThat(viewModel.state.value.cropping).isEqualTo("staged-1")
        viewModel.confirmCrop(square)

        assertThat(photos.croppedLogos).containsExactly("staged-1" to square)
        assertThat(stores.stores.value.single { it.id == "shop" }.logo).isEqualTo("logo-1")
        assertThat(viewModel.state.value.store?.logo).isEqualTo("logo-1")
        assertThat(viewModel.state.value.cropping).isNull()
        assertThat(viewModel.state.value.working).isFalse()
    }

    @Test
    fun aNewLogoInItsBrandColour_isSavedRecoloured() = runTest { // #240: the contrast check, on a red store
        givenTheShopIs("#FF0000")
        photos.logoPixels["logo-1"] = intArrayOf(RED, RED, RED, WHITE)

        cropAPickedPicture()

        val shop = stores.stores.value.single { it.id == "shop" }
        assertThat(shop.logo).isEqualTo("logo-1")
        assertThat(shop.logoTreatment).isEqualTo(LogoTreatment(style = LogoStyle.RECOLOUR, tint = "#000000"))
    }

    @Test
    fun aNewLogoThatBlendsIn_evenRecoloured_isSavedInSingleColour() = runTest { // #240: green, as dark as the red
        givenTheShopIs("#FF0000")
        val green = 0xFF00A000.toInt()
        photos.logoPixels["logo-1"] = intArrayOf(green, green, green, WHITE)

        cropAPickedPicture()

        assertThat(stores.stores.value.single { it.id == "shop" }.logoTreatment)
            .isEqualTo(LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#000000"))
    }

    @Test
    fun aNewLogoThatShows_replacingOneDrawnAnotherWay_isSavedAsIs() = runTest { // #240
        givenTheShopIs("#FF0000")
        stores.setLogo("shop", "old", LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#FFFFFF"))
        photos.logoPixels["logo-1"] = intArrayOf(WHITE, WHITE)

        cropAPickedPicture()

        assertThat(stores.stores.value.single { it.id == "shop" }.logoTreatment).isEqualTo(LogoTreatment.AS_IS)
    }

    @Test
    fun aNewLogoWhosePixelsCantBeRead_orOnABrandColourThatIsNotOne_isSavedAsIs() = runTest { // #240: still saved
        givenTheShopIs("#FF0000")
        stores.setLogo("shop", "old", LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#FFFFFF"))

        cropAPickedPicture() // no pixels for logo-1
        val unread = stores.stores.value.single { it.id == "shop" }
        givenTheShopIs("not a colour")
        photos.logoPixels["logo-2"] = intArrayOf(RED)
        cropAPickedPicture()
        val noColour = stores.stores.value.single { it.id == "shop" }

        assertThat(unread.logo).isEqualTo("logo-1")
        assertThat(unread.logoTreatment).isEqualTo(LogoTreatment.AS_IS)
        assertThat(noColour.logo).isEqualTo("logo-2")
        assertThat(noColour.logoTreatment).isEqualTo(LogoTreatment.AS_IS)
    }

    @Test
    fun aPickedSvg_opensTheCrop_andTheCropBecomesTheStoresLogo() = runTest { // #211: drawn when it is copied in
        val svg = Uri.parse("content://media/picker/0/logo.svg")
        val viewModel = viewModel()

        viewModel.onPicked(svg)
        assertThat(viewModel.state.value.cropping).isEqualTo("staged-1")
        viewModel.confirmCrop(square)

        assertThat(photos.staged).containsExactly(svg)
        assertThat(stores.stores.value.single { it.id == "shop" }.logo).isEqualTo("logo-1")
        assertThat(viewModel.state.value.failed).isFalse()
    }

    @Test
    fun theCardPhotos_areTheFrontPhotosOfThisStoresCards() = runTest { // #151: a card's photo as the logo's source
        val shop = stores.stores.value.single { it.id == "shop" }
        val other = stores.stores.value.single { it.id == "other" }
        photos.stored += listOf("front-a", "front-d", "back-b", "front-o")
        cards.cards.value = listOf(
            aLoyaltyCard(id = "a", store = shop, label = "Mine", frontPhotoPath = "front-a"),
            aLoyaltyCard(id = "b", store = shop, backPhotoPath = "back-b"), // a back photo only
            aLoyaltyCard(id = "c", store = shop, frontPhotoPath = "lost"), // its file is missing
            aLoyaltyCard(id = "d", store = shop, number = "999", frontPhotoPath = "front-d"), // no label: its number
            aLoyaltyCard(id = "o", store = other, frontPhotoPath = "front-o"),
        )

        val state = viewModel().state.value

        assertThat(state.cardPhotos).containsExactly(
            CardPhotoChoice(cardId = "a", title = "Mine", photo = "front-a"),
            CardPhotoChoice(cardId = "d", title = "999", photo = "front-d"),
        ).inOrder()
    }

    @Test
    fun aCardsPhoto_opensTheCropOnACopy_andTheCropBecomesTheLogo() = runTest { // #151
        givenACardPhoto()
        val viewModel = viewModel()

        viewModel.onCardPhoto("front")
        assertThat(viewModel.state.value.cropping).isEqualTo("staged-1")
        viewModel.confirmCrop(square)

        assertThat(photos.stagedPhotos).containsExactly("front")
        assertThat(photos.croppedLogos).containsExactly("staged-1" to square)
        assertThat(photos.stored).contains("front") // the card keeps its photo
        assertThat(stores.stores.value.single { it.id == "shop" }.logo).isEqualTo("logo-1")
    }

    @Test
    fun aPhotoThatIsntOneOfThisStoresCards_isRefused_andSaysSo() = runTest { // #151: the list changed meanwhile
        photos.stored += "elsewhere"
        val viewModel = viewModel()

        viewModel.onCardPhoto("elsewhere")

        assertThat(photos.stagedPhotos).isEmpty()
        assertThat(viewModel.state.value.cropping).isNull()
        assertThat(viewModel.state.value.failed).isTrue()
    }

    @Test
    fun aCardPhotoThatCantBeCopied_saysSo() = runTest { // #151
        givenACardPhoto()
        photos.importFailure = IOException("not a picture")
        val viewModel = viewModel()

        viewModel.onCardPhoto("front")

        assertThat(viewModel.state.value.failed).isTrue()
        assertThat(viewModel.state.value.working).isFalse()
        assertThat(viewModel.state.value.cropping).isNull()
    }

    @Test
    fun whileACardPhotoIsCopied_noOtherPictureIsTaken() = runTest { // #151
        givenACardPhoto()
        val gate = CompletableDeferred<Unit>()
        photos.importGate = gate
        val viewModel = viewModel()

        viewModel.onCardPhoto("front")
        assertThat(viewModel.state.value.working).isTrue()
        viewModel.onPicked(picked)
        viewModel.onCardPhoto("front")
        gate.complete(Unit)

        assertThat(photos.stagedPhotos).containsExactly("front")
        assertThat(photos.staged).isEmpty()
        assertThat(viewModel.state.value.cropping).isEqualTo("staged-1")
    }

    @Test
    fun aCancelledPick_changesNothing() = runTest {
        val viewModel = viewModel()

        viewModel.onPicked(null)

        assertThat(viewModel.state.value.cropping).isNull()
        assertThat(photos.staged).isEmpty()
    }

    @Test
    fun cancellingTheCrop_dropsThePicture_andKeepsTheLogo() = runTest {
        stores.setLogo("shop", "logo")
        photos.stored += "logo"
        val viewModel = viewModel()

        viewModel.onPicked(picked)
        viewModel.cancelCrop()

        assertThat(viewModel.state.value.cropping).isNull()
        assertThat(photos.stored).containsExactly("logo")
        assertThat(viewModel.state.value.store?.logo).isEqualTo("logo")
    }

    @Test
    fun whileAPictureIsCopiedIn_theScreenIsWorking_andNoOtherIsTaken() = runTest {
        val gate = CompletableDeferred<Unit>()
        photos.importGate = gate
        val viewModel = viewModel()

        viewModel.onPicked(picked)
        assertThat(viewModel.state.value.working).isTrue()
        viewModel.onPicked(Uri.parse("content://media/picker/0/2"))
        viewModel.removeLogo()
        gate.complete(Unit)

        assertThat(photos.staged).containsExactly(picked)
        assertThat(viewModel.state.value.working).isFalse()
        assertThat(viewModel.state.value.cropping).isEqualTo("staged-1")
    }

    @Test
    fun aPictureThatCantBeCopiedIn_saysSo_untilTheNextPick() = runTest {
        photos.importFailure = IOException("not a picture")
        val viewModel = viewModel()

        viewModel.onPicked(picked)
        assertThat(viewModel.state.value.failed).isTrue()
        assertThat(viewModel.state.value.working).isFalse()
        photos.importFailure = null
        viewModel.onPicked(picked)

        assertThat(viewModel.state.value.failed).isFalse()
    }

    @Test
    fun aPictureThatCantBeCropped_saysSo_andKeepsTheLogo() = runTest {
        stores.setLogo("shop", "logo")
        photos.stored += "logo"
        photos.cropFailure = IOException("can't encode")
        val viewModel = viewModel()

        viewModel.onPicked(picked)
        viewModel.confirmCrop(square)

        assertThat(viewModel.state.value.failed).isTrue()
        assertThat(viewModel.state.value.store?.logo).isEqualTo("logo")
        assertThat(photos.stored).containsExactly("logo") // the staged picture is gone too
    }

    @Test
    fun aLogoThatCantBeSaved_isDeleted_andSaysSo() = runTest {
        stores.setLogoFailure = IllegalStateException("disk full")
        val viewModel = viewModel()

        viewModel.onPicked(picked)
        viewModel.confirmCrop(square)

        assertThat(viewModel.state.value.failed).isTrue()
        assertThat(viewModel.state.value.working).isFalse()
        assertThat(photos.stored).doesNotContain("logo-1")
    }

    @Test
    fun aLogoStillSavingWhenTheScreenCloses_isStillSaved() = runTest { // as a store's save (#65)
        val gate = CompletableDeferred<Unit>()
        stores.setLogoGate = gate
        val owner = ViewModelStore()
        val viewModel = owner.keep { viewModel() }
        viewModel.onPicked(picked)
        viewModel.confirmCrop(square)

        owner.clear()
        gate.complete(Unit)

        assertThat(stores.stores.value.single { it.id == "shop" }.logo).isEqualTo("logo-1")
    }

    @Test
    fun aPictureInTheCrop_isRestoredAfterProcessDeath() = runTest {
        val handle = SavedStateHandle(route = StoreLogo("shop"))
        viewModel(handle).onPicked(picked)

        val restored = viewModel(restoredFrom(handle))

        assertThat(restored.state.value.cropping).isEqualTo("staged-1")
    }

    @Test
    fun aPictureInTheRoute_opensTheCropOnIt_andCropMakesItTheLogo() = runTest { // #151: a picture shared to LoyScan
        photos.stored += "shared"
        val viewModel = viewModel(SavedStateHandle(route = StoreLogo("shop", picture = "shared")))

        assertThat(viewModel.state.value.cropping).isEqualTo("shared")
        viewModel.confirmCrop(square)

        assertThat(photos.croppedLogos.map { it.first }).containsExactly("shared")
        assertThat(stores.stores.value.single { it.id == "shop" }.logo).isEqualTo("logo-1")
        assertThat(viewModel.state.value.cropping).isNull()
    }

    @Test
    fun aPictureInTheRoute_cancelled_isDiscarded_andNotOfferedAgain() = runTest { // #151
        photos.stored += "shared"
        val handle = SavedStateHandle(route = StoreLogo("shop", picture = "shared"))
        viewModel(handle).cancelCrop()

        val restored = viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }))

        assertThat(photos.stored).doesNotContain("shared")
        assertThat(restored.state.value.cropping).isNull()
    }

    @Test
    fun aPictureInTheRoute_isStillInTheCrop_afterProcessDeath() = runTest { // #151
        photos.stored += "shared"
        val handle = SavedStateHandle(route = StoreLogo("shop", picture = "shared"))
        viewModel(handle)

        val restored = viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }))

        assertThat(restored.state.value.cropping).isEqualTo("shared")
    }

    @Test
    fun aPictureInTheRoute_cropped_isNotOfferedAgain_afterProcessDeath() = runTest { // #151
        photos.stored += "shared"
        val handle = SavedStateHandle(route = StoreLogo("shop", picture = "shared"))
        viewModel(handle).confirmCrop(square)

        val restored = viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }))

        assertThat(restored.state.value.cropping).isNull()
        assertThat(photos.croppedLogos).hasSize(1)
    }

    @Test
    fun aPictureInTheRoute_forAStoreThatIsGone_isDiscarded_withoutACrop() = runTest { // #151
        photos.stored += "shared"
        val viewModel = viewModel(SavedStateHandle(route = StoreLogo("gone", picture = "shared")))

        assertThat(viewModel.state.value.storeGone).isTrue()
        assertThat(viewModel.state.value.cropping).isNull()
        assertThat(photos.stored).doesNotContain("shared")
    }

    @Test
    fun aPicturePickedWhileTheRoutesPictureIsChecked_staysInTheCrop_andTheRoutesIsDiscarded() = runTest { // #151 review
        photos.stored += "shared"
        val gate = CompletableDeferred<Unit>()
        photos.existsGate = gate
        val viewModel = viewModel(SavedStateHandle(route = StoreLogo("shop", picture = "shared")))

        viewModel.onPicked(picked)
        gate.complete(Unit)

        assertThat(viewModel.state.value.cropping).isEqualTo("staged-1")
        assertThat(photos.stored).doesNotContain("shared")
    }

    @Test
    fun aPictureInTheRoute_whoseFileIsMissing_opensNoCrop() = runTest { // #151: e.g. swept while the app was away
        val viewModel = viewModel(SavedStateHandle(route = StoreLogo("shop", picture = "shared")))

        assertThat(viewModel.state.value.ready).isTrue()
        assertThat(viewModel.state.value.cropping).isNull()
    }

    @Test
    fun aPictureInTheRoute_isUnfinished_beforeAndInTheCrop_andNotOnceSaved() = runTest { // #85
        photos.stored += "shared"
        val checking = CompletableDeferred<Unit>().also { photos.existsGate = it }
        val saving = CompletableDeferred<Unit>().also { stores.setLogoGate = it }
        val viewModel = viewModel(SavedStateHandle(route = StoreLogo("shop", picture = "shared")))
        assertThat(viewModel.state.value.cropping).isNull()
        assertThat(viewModel.state.value.unfinished).isTrue()

        checking.complete(Unit)
        assertThat(viewModel.state.value.cropping).isEqualTo("shared")
        assertThat(viewModel.state.value.unfinished).isTrue()

        viewModel.confirmCrop(square)
        assertThat(viewModel.state.value.cropping).isNull()
        assertThat(viewModel.state.value.unfinished).isTrue() // still saving

        saving.complete(Unit)
        assertThat(viewModel.state.value.unfinished).isFalse()
    }

    @Test
    fun aPictureInTheRoute_cancelled_isFinished_untilAnotherIsPicked() = runTest { // #85
        photos.stored += "shared"
        val viewModel = viewModel(SavedStateHandle(route = StoreLogo("shop", picture = "shared")))

        viewModel.cancelCrop()
        assertThat(viewModel.state.value.unfinished).isFalse()

        viewModel.onPicked(picked)
        assertThat(viewModel.state.value.unfinished).isTrue()
    }

    @Test
    fun aPictureInTheRoute_whoseLogoCouldNotBeSaved_isUnfinished() = runTest { // #85: neither saved nor cancelled
        photos.stored += "shared"
        stores.setLogoFailure = IllegalStateException("disk full")
        val viewModel = viewModel(SavedStateHandle(route = StoreLogo("shop", picture = "shared")))

        viewModel.confirmCrop(square)

        assertThat(viewModel.state.value.failed).isTrue()
        assertThat(viewModel.state.value.unfinished).isTrue()
    }

    @Test
    fun aPictureInTheRoute_withNothingToCrop_isFinished() = runTest { // #85: the store gone, or the file swept
        photos.stored += "shared"

        val gone = viewModel(SavedStateHandle(route = StoreLogo("gone", picture = "shared")))
        val swept = viewModel(SavedStateHandle(route = StoreLogo("shop", picture = "swept")))

        assertThat(gone.state.value.unfinished).isFalse()
        assertThat(swept.state.value.unfinished).isFalse()
    }

    @Test
    fun aLogoStyleThatCouldNotBeSaved_isUnfinished_untilOneIs() = runTest { // #85 review
        val viewModel = viewModelWithALogo(color = "#336699")
        stores.setLogoTreatmentFailure = IllegalStateException("disk full")

        viewModel.onLogoStyle(LogoStyle.SINGLE_COLOUR)
        assertThat(viewModel.state.value.styleFailed).isTrue()
        assertThat(viewModel.state.value.unfinished).isTrue()

        stores.setLogoTreatmentFailure = null
        viewModel.onLogoStyle(LogoStyle.SINGLE_COLOUR)
        assertThat(viewModel.state.value.unfinished).isFalse()
    }

    @Test
    fun theRemoveBackgroundPanel_isUnfinished_untilItIsClosed() = runTest { // #85
        val viewModel = viewModelWithALogo(color = "#336699")
        assertThat(viewModel.state.value.unfinished).isFalse()

        viewModel.openRemoveBackground()
        assertThat(viewModel.state.value.backgroundCut).isNotNull()
        assertThat(viewModel.state.value.unfinished).isTrue()

        viewModel.cancelRemoveBackground()
        assertThat(viewModel.state.value.unfinished).isFalse()
    }

    @Test
    fun choosingSingleColour_onADarkBrandColour_drawsTheLogoWhite() = runTest { // #240: whichever contrasts more
        val viewModel = viewModelWithALogo(color = "#336699")

        viewModel.onLogoStyle(LogoStyle.SINGLE_COLOUR)

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#FFFFFF"))
        assertThat(viewModel.state.value.store?.logoTreatment).isEqualTo(shop().logoTreatment)
    }

    @Test
    fun choosingSingleColour_onALightBrandColour_drawsTheLogoBlack() = runTest { // #240
        val viewModel = viewModelWithALogo(color = "#FFD500")

        viewModel.onLogoStyle(LogoStyle.SINGLE_COLOUR)

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#000000"))
    }

    @Test
    fun choosingAColour_drawsTheLogoInIt() = runTest { // #240
        val viewModel = viewModelWithALogo()
        viewModel.onLogoStyle(LogoStyle.SINGLE_COLOUR)

        viewModel.onLogoTint("#C62828")

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#C62828"))
        assertThat(viewModel.state.value.store?.logoTreatment?.tint).isEqualTo("#C62828")
    }

    @Test
    fun choosingAsIs_drawsTheLogoAsIs_andKeepsItsOutline() = runTest { // #240: the outline goes with any style
        val viewModel = viewModelWithALogo()
        stores.setLogoTreatment("shop", LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#C62828", outline = true))

        viewModel.onLogoStyle(null)

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment(outline = true))
    }

    @Test
    fun turningOnTheOutline_savesIt_keepingTheStyleAndColour() = runTest { // #240: the outline goes with any style
        val viewModel = viewModelWithALogo()
        viewModel.onLogoStyle(LogoStyle.RECOLOUR)

        viewModel.onLogoOutline(true)

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment(style = LogoStyle.RECOLOUR, tint = "#FFFFFF", outline = true))
        assertThat(viewModel.state.value.store?.logoTreatment?.outline).isTrue()
    }

    @Test
    fun turningOnTheOutline_ofALogoAsIs_savesIt() = runTest { // #240
        val viewModel = viewModelWithALogo()

        viewModel.onLogoOutline(true)

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment(outline = true))
    }

    @Test
    fun turningOffTheOutline_savesIt() = runTest { // #240
        val viewModel = viewModelWithALogo()
        viewModel.onLogoOutline(true)

        viewModel.onLogoOutline(false)

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment.AS_IS)
    }

    @Test
    fun withoutALogo_theOutlineIsNotSaved() = runTest { // #240: the switch shows only with a logo
        val viewModel = viewModel()

        viewModel.onLogoOutline(true)

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment.AS_IS)
    }

    @Test
    fun aColour_whileTheLogoIsAsIs_isNotSaved() = runTest { // #240: the swatches show only for another style
        val viewModel = viewModelWithALogo()

        viewModel.onLogoTint("#C62828")

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment.AS_IS)
    }

    @Test
    fun withoutALogo_aStyleIsNotSaved() = runTest { // #240: the controls show only with a logo
        val viewModel = viewModel()

        viewModel.onLogoStyle(LogoStyle.SINGLE_COLOUR)

        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment.AS_IS)
    }

    @Test
    fun aStyleThatCantBeSaved_saysSo() = runTest { // #240
        val viewModel = viewModelWithALogo()
        stores.setLogoTreatmentFailure = IllegalStateException("disk full")

        viewModel.onLogoStyle(LogoStyle.SINGLE_COLOUR)

        assertThat(viewModel.state.value.styleFailed).isTrue()
        assertThat(viewModel.state.value.failed).isFalse() // not "the picture couldn't be used"
        assertThat(viewModel.state.value.working).isFalse()
        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment.AS_IS)
    }

    @Test
    fun aStyleSavedWhileAPictureIsCopiedIn_keepsTheScreenWorking() = runTest { // review of PR #244
        val viewModel = viewModelWithALogo()
        val styleSaved = CompletableDeferred<Unit>()
        stores.setLogoTreatmentGate = styleSaved
        photos.importGate = CompletableDeferred()
        viewModel.onLogoStyle(LogoStyle.SINGLE_COLOUR)
        viewModel.onPicked(picked)

        styleSaved.complete(Unit)

        assertThat(viewModel.state.value.working).isTrue()
        assertThat(shop().logoTreatment.style).isEqualTo(LogoStyle.SINGLE_COLOUR)
    }

    @Test
    fun aLogoOnAPlainBackground_canHaveItRemoved() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()

        assertThat(viewModel.state.value.canRemoveBackground).isTrue()
    }

    @Test
    fun anyLogo_canHaveItsBackgroundRemoved_evenOneAlreadyTransparent_orUnreadable() = runTest { // #252 slice 2
        assertThat(viewModelWithALogoOnWhite(picture = ALREADY_CLEAR).state.value.canRemoveBackground).isTrue()

        photos.logos.remove("logo")
        assertThat(viewModelWithALogoOnWhite(picture = null).state.value.canRemoveBackground).isTrue()
    }

    @Test
    fun aLogoThatCantBeRead_orHasNoVisiblePixel_opensThePanel_withNothingToApply() = runTest { // #252 slice 2
        for (picture in listOf(null, LogoPicture(2, 1, intArrayOf(0, 0)))) {
            photos.logos.remove("logo")
            val viewModel = viewModelWithALogoOnWhite(picture = picture)

            viewModel.openRemoveBackground()
            viewModel.applyRemoveBackground()

            assertThat(viewModel.state.value.backgroundCut).isEqualTo(BackgroundCutPreview(picture = null, tolerance = 10f))
            assertThat(photos.storedLogos).isEmpty()
            assertThat(shop().logo).isEqualTo("logo")
        }
    }

    @Test
    fun aLogoAlreadyOnTransparency_isCutToNothing_andThatCanBeApplied() = runTest { // #252 slice 2, owner's choice
        val viewModel = viewModelWithALogoOnWhite(picture = ALREADY_CLEAR)
        viewModel.openRemoveBackground()

        // Red, its own colour, is the only opaque one on its box's edge, so it is the background.
        assertThat(viewModel.state.value.backgroundCut?.picture?.pixels?.toList()).containsExactlyElementsIn(List(9) { 0 })
        viewModel.applyRemoveBackground()

        assertThat(photos.storedLogos.single().pixels.toList()).containsExactlyElementsIn(List(9) { 0 })
        assertThat(shop().logo).isEqualTo("cut-1")
        assertThat(viewModel.state.value.canUndoBackground).isTrue()
    }

    @Test
    fun withoutALogo_thereIsNoBackgroundToRemove() = runTest { // #252
        val viewModel = viewModel()

        viewModel.openRemoveBackground()

        assertThat(viewModel.state.value.canRemoveBackground).isFalse()
        assertThat(viewModel.state.value.backgroundCut).isNull()
    }

    @Test
    fun openingRemoveBackground_showsTheCutAtTolerance10() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()

        viewModel.openRemoveBackground()

        val cut = viewModel.state.value.backgroundCut!!
        assertThat(cut.tolerance).isEqualTo(10f)
        assertThat(cut.picture?.pixels?.toList()).containsExactly(0, 0, 0, 0, BRAND, 0, 0, 0, 0).inOrder()
        assertThat(viewModel.state.value.canChange).isFalse() // the panel is open
    }

    @Test
    fun movingTheTolerance_recutsThePreview() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()

        viewModel.onCutTolerance(0f)

        // #F5F5F5 is ΔE 3.4625 from white (worked out outside the app): at 0 it is next to the cut, in the ramp, alpha
        // round(255 · 0.34625) = 88, its grey un-mixed (245 − 0.65375 · 255) / 0.34625 = 226.
        val cut = viewModel.state.value.backgroundCut!!
        assertThat(cut.tolerance).isEqualTo(0f)
        assertThat(cut.picture?.pixels?.get(5)).isEqualTo(0x58E2E2E2)
    }

    @Test
    fun theTolerance_staysWithin0And40() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()

        viewModel.onCutTolerance(55f)
        assertThat(viewModel.state.value.backgroundCut?.tolerance).isEqualTo(40f)
        viewModel.onCutTolerance(-3f)
        assertThat(viewModel.state.value.backgroundCut?.tolerance).isEqualTo(0f)
    }

    @Test
    fun cancellingRemoveBackground_closesThePanel_andChangesNothing() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()

        viewModel.cancelRemoveBackground()

        assertThat(viewModel.state.value.backgroundCut).isNull()
        assertThat(shop().logo).isEqualTo("logo")
        assertThat(photos.storedLogos).isEmpty()
        assertThat(photos.stored).containsExactly("logo")
    }

    @Test
    fun theOpenPanel_andItsTolerance_areBackAfterProcessDeath() = runTest { // #252
        val handle = SavedStateHandle(route = StoreLogo("shop"))
        val viewModel = viewModelWithALogoOnWhite(handle)
        viewModel.openRemoveBackground()
        viewModel.onCutTolerance(25f)

        val restored = viewModel(restoredFrom(handle))

        assertThat(restored.state.value.backgroundCut?.tolerance).isEqualTo(25f)
        assertThat(restored.state.value.backgroundCut?.picture).isNotNull()
    }

    @Test
    fun applying_savesTheCutAsTheLogo_drawnAsTheContrastCheckChooses_withoutTheOutline() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite(treatment = A_TREATMENT)
        viewModel.openRemoveBackground()

        viewModel.applyRemoveBackground()

        // What is left is the logo's brand-coloured middle: it blends into the brand colour, so it is Recoloured white.
        assertThat(photos.storedLogos.single().pixels.toList()).containsExactly(0, 0, 0, 0, BRAND, 0, 0, 0, 0).inOrder()
        assertThat(shop().logo).isEqualTo("cut-1")
        assertThat(shop().logoTreatment).isEqualTo(LogoTreatment(style = LogoStyle.RECOLOUR, tint = "#FFFFFF"))
        assertThat(viewModel.state.value.backgroundCut).isNull()
        assertThat(viewModel.state.value.canUndoBackground).isTrue()
        assertThat(viewModel.state.value.working).isFalse()
    }

    @Test
    fun applying_replacesTheOriginal_withACopyKeptForUndo() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()

        viewModel.applyRemoveBackground()

        assertThat(photos.stagedPhotos).containsExactly("logo")
        assertThat(photos.stored).containsExactly("cut-1", "staged-1")
    }

    @Test
    fun undo_bringsTheLogoBack_drawnAsItWas() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite(treatment = A_TREATMENT)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.undoRemoveBackground()

        assertThat(shop().logo).isEqualTo("staged-1") // the original's copy
        assertThat(shop().logoTreatment).isEqualTo(A_TREATMENT)
        assertThat(photos.stored).containsExactly("staged-1")
        assertThat(viewModel.state.value.canUndoBackground).isFalse()
        assertThat(viewModel.state.value.canRemoveBackground).isTrue() // the copy reads as the original
    }

    @Test
    fun undo_isBackAfterProcessDeath() = runTest { // #252
        val handle = SavedStateHandle(route = StoreLogo("shop"))
        val viewModel = viewModelWithALogoOnWhite(handle, treatment = A_TREATMENT)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        val restored = viewModel(restoredFrom(handle))
        assertThat(restored.state.value.canUndoBackground).isTrue()
        restored.undoRemoveBackground()

        assertThat(shop().logo).isEqualTo("staged-1")
        assertThat(shop().logoTreatment).isEqualTo(A_TREATMENT)
    }

    @Test
    fun aKeptCopyThatIsGone_offersNoUndo() = runTest { // #252: swept after a long process death
        val handle = SavedStateHandle(route = StoreLogo("shop"))
        val viewModel = viewModelWithALogoOnWhite(handle)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()
        photos.stored -= "staged-1"

        val restored = viewModel(restoredFrom(handle))
        restored.undoRemoveBackground()

        assertThat(restored.state.value.canUndoBackground).isFalse()
        assertThat(shop().logo).isEqualTo("cut-1")
    }

    @Test
    fun aStyleTap_keepsUndo() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite(treatment = A_TREATMENT)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.onLogoOutline(true)

        assertThat(viewModel.state.value.canUndoBackground).isTrue()
        viewModel.undoRemoveBackground()
        assertThat(shop().logoTreatment).isEqualTo(A_TREATMENT)
    }

    @Test
    fun aNewLogo_endsUndo_andDeletesTheKeptCopy() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.onPicked(picked)
        viewModel.confirmCrop(square)

        assertThat(viewModel.state.value.canUndoBackground).isFalse()
        assertThat(photos.stored).containsExactly("logo-1")
    }

    @Test
    fun removingTheLogo_endsUndo_andDeletesTheKeptCopy() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.removeLogo()

        assertThat(viewModel.state.value.canUndoBackground).isFalse()
        assertThat(photos.stored).isEmpty()
    }

    @Test
    fun aLogoChangedElsewhere_endsUndo() = runTest { // #252: Undo would bring back what another change replaced
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        stores.setLogo("shop", null)
        photos.stored += "restored"
        stores.setLogo("shop", "restored")
        viewModel.undoRemoveBackground()

        assertThat(viewModel.state.value.canUndoBackground).isFalse()
        assertThat(shop().logo).isEqualTo("restored")
    }

    @Test
    fun leaving_deletesTheKeptCopy() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.leave()

        assertThat(photos.stored).containsExactly("cut-1")
    }

    @Test
    fun clearingTheViewModel_deletesNothing() = runTest { // #95: an activity destroyed with the screen restored later
        val owner = ViewModelStore()
        givenALogoOnWhite()
        val viewModel = owner.keep { viewModel() }
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        owner.clear()

        assertThat(photos.stored).containsExactly("cut-1", "staged-1")
    }

    @Test
    fun anApplyFinishingAfterTheScreenIsLeft_deletesTheCopy() = runTest { // #252: no Undo is left to use it
        val gate = CompletableDeferred<Unit>()
        stores.setLogoGate = gate
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.leave()
        gate.complete(Unit)

        assertThat(shop().logo).isEqualTo("cut-1")
        assertThat(photos.stored).containsExactly("cut-1")
    }

    @Test
    fun whileApplying_thePanelWorks_andNothingElseStarts() = runTest { // #252
        stores.setLogoGate = CompletableDeferred()
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()

        viewModel.applyRemoveBackground()
        viewModel.onPicked(picked)
        viewModel.removeLogo()

        assertThat(viewModel.state.value.working).isTrue()
        assertThat(viewModel.state.value.backgroundCut).isNotNull()
        assertThat(viewModel.state.value.canChange).isFalse()
        assertThat(photos.staged).isEmpty()
    }

    @Test
    fun anApplyThatFails_keepsTheLogo_andLeavesNoFile() = runTest { // #252
        listOf<FakeCardPhotos.() -> Unit>(
            { importFailure = IOException("copy") },
            { storeLogoFailure = IOException("write") },
        ).forEach { failure ->
            photos.failure()
            val viewModel = viewModelWithALogoOnWhite()
            viewModel.openRemoveBackground()

            viewModel.applyRemoveBackground()

            assertThat(viewModel.state.value.failed).isTrue()
            assertThat(viewModel.state.value.canUndoBackground).isFalse()
            assertThat(shop().logo).isEqualTo("logo")
            assertThat(photos.stored).containsExactly("logo")
            photos.importFailure = null
            photos.storeLogoFailure = null
        }
    }

    @Test
    fun anApplyThatCantBeSaved_keepsTheLogo_andLeavesNoFile() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite(treatment = A_TREATMENT)
        stores.setLogoFailure = IllegalStateException("disk full")
        viewModel.openRemoveBackground()

        viewModel.applyRemoveBackground()

        assertThat(viewModel.state.value.failed).isTrue()
        assertThat(viewModel.state.value.backgroundCut).isNull()
        assertThat(shop().logo).isEqualTo("logo")
        assertThat(shop().logoTreatment).isEqualTo(A_TREATMENT)
        assertThat(photos.stored).containsExactly("logo")
    }

    @Test
    fun anUndoThatFails_saysSo_andKeepsUndo() = runTest { // #252
        val viewModel = viewModelWithALogoOnWhite()
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()
        stores.setLogoFailure = IllegalStateException("disk full")

        viewModel.undoRemoveBackground()

        assertThat(viewModel.state.value.failed).isTrue()
        assertThat(viewModel.state.value.canUndoBackground).isTrue()
        assertThat(shop().logo).isEqualTo("cut-1")
    }

    /** The shop with a 3 × 3 logo: white around a brand-coloured middle and a near-white `#F5F5F5` on the right. */
    private fun givenALogoOnWhite(picture: LogoPicture? = ON_WHITE, treatment: LogoTreatment = LogoTreatment.AS_IS) {
        stores.stores.value = stores.stores.value.map {
            if (it.id == "shop") it.copy(color = "#336699", logo = "logo", logoTreatment = treatment) else it
        }
        photos.stored += "logo"
        picture?.let { photos.logos["logo"] = it }
    }

    private fun viewModelWithALogoOnWhite(
        handle: SavedStateHandle = SavedStateHandle(route = StoreLogo("shop")),
        picture: LogoPicture? = ON_WHITE,
        treatment: LogoTreatment = LogoTreatment.AS_IS,
    ): StoreLogoViewModel {
        givenALogoOnWhite(picture, treatment)
        return viewModel(handle)
    }

    private suspend fun viewModelWithALogo(color: String = "#336699"): StoreLogoViewModel {
        stores.stores.value = stores.stores.value.map { if (it.id == "shop") it.copy(color = color) else it }
        stores.setLogo("shop", "logo")
        photos.stored += "logo"
        return viewModel()
    }

    private fun shop() = stores.stores.value.single { it.id == "shop" }

    @Test
    fun removingTheLogo_clearsIt() = runTest {
        stores.setLogo("shop", "logo")
        photos.stored += "logo"
        val viewModel = viewModel()

        viewModel.removeLogo()

        assertThat(stores.stores.value.single { it.id == "shop" }.logo).isNull()
        assertThat(viewModel.state.value.store?.logo).isNull()
    }

    @Test
    fun aRemoveThatFails_saysSo_andKeepsTheLogo() = runTest {
        stores.setLogo("shop", "logo")
        photos.stored += "logo"
        stores.setLogoFailure = IllegalStateException("disk full")
        val viewModel = viewModel()

        viewModel.removeLogo()

        assertThat(viewModel.state.value.failed).isTrue()
        assertThat(viewModel.state.value.store?.logo).isEqualTo("logo")
    }

    @Test
    fun anotherStoresLogo_isLeftAlone() = runTest {
        val viewModel = viewModel()

        viewModel.onPicked(picked)
        viewModel.confirmCrop(square)

        assertThat(stores.stores.value.single { it.id == "other" }.logo).isNull()
    }

    private fun givenTheShopIs(color: String) {
        stores.stores.value = stores.stores.value.map { if (it.id == "shop") it.copy(color = color) else it }
    }

    private fun cropAPickedPicture() {
        val viewModel = viewModel()
        viewModel.onPicked(picked)
        viewModel.confirmCrop(square)
    }

    private fun viewModel(storeId: String = "shop") = viewModel(SavedStateHandle(route = StoreLogo(storeId)))

    private fun viewModel(handle: SavedStateHandle) = StoreLogoViewModel(handle, stores, cards, photos, mainDispatcherRule.testDispatcher)

    /** The handle a ViewModel is restored from after process death: a snapshot, not the same handle. */
    private fun restoredFrom(handle: SavedStateHandle) = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })

    private fun givenACardPhoto() {
        photos.stored += "front"
        cards.cards.value = listOf(
            aLoyaltyCard(id = "card", store = stores.stores.value.single { it.id == "shop" }, frontPhotoPath = "front"),
        )
    }

    private companion object {
        val RED = 0xFFFF0000.toInt()
        val WHITE = 0xFFFFFFFF.toInt()
        val BRAND = 0xFF336699.toInt()
        val NEAR_WHITE = 0xFFF5F5F5.toInt()

        val ON_WHITE = LogoPicture(3, 3, intArrayOf(WHITE, WHITE, WHITE, WHITE, BRAND, NEAR_WHITE, WHITE, WHITE, WHITE))

        /** A red logo already on transparency: five of its box's eight edge pixels are clear. */
        val ALREADY_CLEAR = LogoPicture(3, 3, intArrayOf(RED, 0, RED, 0, RED, 0, RED, 0, 0))

        val A_TREATMENT = LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#C62828", outline = true)
    }
}
