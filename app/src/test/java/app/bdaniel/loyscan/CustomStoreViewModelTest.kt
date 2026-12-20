package app.bdaniel.loyscan

import app.bdaniel.loyscan.domain.LogoStyle
import app.bdaniel.loyscan.domain.LogoTreatment
import android.net.Uri
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.SavedStateHandle
import app.bdaniel.loyscan.data.photos.PhotoCrop
import androidx.lifecycle.ViewModelStore
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.domain.cardnumber.CheckDigitAlgorithm
import app.bdaniel.loyscan.testing.FakeCardPhotos
import app.bdaniel.loyscan.testing.FakeLoyaltyCardRepository
import app.bdaniel.loyscan.testing.FakeStoreRepository
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.cardId
import app.bdaniel.loyscan.testing.MainDispatcherRule
import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.keep
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import app.bdaniel.loyscan.data.photos.LogoPicture
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** Reads its route (`CustomStore.storeId`), which needs a Bundle, so it runs on Robolectric. */
@RunWith(AndroidJUnit4::class)
class CustomStoreViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val now = Instant.parse("2026-10-22T10:00:00Z")
    private val existing = aStore(id = "existing", name = "Existing Store")
    private val stores = FakeStoreRepository(listOf(existing))
    private val cards = FakeLoyaltyCardRepository()
    // 8 digits, the last a Luhn check digit (12345674 is valid); the same rule for GS1-128, for QR, and starting with 9.
    private val rule = CardNumberRule(
        id = "example",
        format = BarcodeFormat.CODE_128,
        minLength = 8,
        maxLength = 8,
        checkDigit = CardNumberRule.CheckDigit(CheckDigitAlgorithm.LUHN, CardNumberRule.CheckDigit.Mode.VERIFY),
    )
    private val ruledStore = aStore(id = "ruled", name = "Ruled Store", cardNumberRule = rule)
    private val gs1Store = aStore(id = "gs1", name = "Gs1 Store", cardNumberRule = rule.copy(format = BarcodeFormat.GS1_128))
    private val qrStore = aStore(id = "qr", name = "A QR Store", cardNumberRule = rule.copy(format = BarcodeFormat.QR_CODE))
    private val nineStore = aStore(id = "nine", name = "Nine Store", cardNumberRule = rule.copy(coreStartsWith = listOf("9")))
    private val photos = FakeCardPhotos()
    private val picked: Uri = Uri.parse("content://media/picker/0/1")
    private val square = PhotoCrop(0.25f, 0f, 0.75f, 1f)

    @Test
    fun theForm_startsWithNoName_andTheFirstColour_andCantBeCreated() = runTest {
        val viewModel = viewModel()
        assertThat(viewModel.name).isEmpty()
        viewModel.state.test {
            val state = awaitItem()
            assertThat(state.name).isEmpty()
            assertThat(state.color).isEqualTo(CustomStoreViewModel.COLORS.first().hex)
            assertThat(state.canSave).isFalse()
        }
    }

    @Test
    fun aScan_isShownOnTheNewStoreForm_asItsNumberAndType() = runTest { // #188
        viewModel(SavedStateHandle(route = CustomStore(scannedContent = "5901234123457", scannedFormat = BarcodeFormat.EAN_13)))
            .state.test {
                assertThat(expectMostRecentItem().scan).isEqualTo(ScanLine.Scanned("5901234123457", BarcodeFormat.EAN_13))
            }
    }

    @Test
    fun aGs1Scan_isShownOnTheNewStoreForm_asItsDataIsPrinted() = runTest { // #188, as a card shows it (#42)
        val content = "010950110102091710ABC"
        viewModel(SavedStateHandle(route = CustomStore(scannedContent = content, scannedFormat = BarcodeFormat.GS1_128)))
            .state.test {
                assertThat(expectMostRecentItem().scan).isEqualTo(ScanLine.Scanned("(01)09501101020917(10)ABC", BarcodeFormat.GS1_128))
            }
    }

    @Test
    fun aScansControlCharacters_areShownAsOneSpace_onTheNewStoreForm() = runTest { // #188
        viewModel(SavedStateHandle(route = CustomStore(scannedContent = "AB		CD", scannedFormat = BarcodeFormat.CODE_128)))
            .state.test {
                assertThat(expectMostRecentItem().scan).isEqualTo(ScanLine.Scanned("AB CD", BarcodeFormat.CODE_128))
            }
    }

    @Test
    fun aNumberToTypeByHand_isSaidOnTheNewStoreForm() = runTest { // #188
        viewModel(SavedStateHandle(route = CustomStore(manualEntry = true))).state.test {
            assertThat(expectMostRecentItem().scan).isEqualTo(ScanLine.ByHand)
        }
    }

    @Test
    fun aScanCatalogueRulesRead_suggestsThoseStores_exactFormatFirst() = runTest { // #188, ranked as the card form ranks them
        stores.stores.value = listOf(nineStore, qrStore, gs1Store, ruledStore, aStore(id = "custom", name = "Any Shop", isCustom = true))
        viewModel(SavedStateHandle(route = CustomStore(scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)))
            .state.test {
                // Code 128 exactly, then GS1-128 (the same symbology), then QR; Nine Store needs a leading 9, the custom store has no rule.
                assertThat(expectMostRecentItem().scanSuggestions).containsExactly(ruledStore, gs1Store, qrStore).inOrder()
            }
    }

    @Test
    fun aNumberToTypeByHand_suggestsNoStore() = runTest { // #188
        stores.stores.value = listOf(ruledStore)
        viewModel(SavedStateHandle(route = CustomStore(manualEntry = true))).state.test {
            assertThat(expectMostRecentItem().scanSuggestions).isEmpty()
        }
    }

    @Test
    fun aNameEqualToAStoresNameOrAlias_hintsAtThatStore_andTheStoreCanStillBeCreated() = runTest { // #188
        val tesco = aStore(id = "tesco", name = "Tesco", aliases = listOf("Tesco Clubcard"))
        val gym = aStore(id = "gym", name = "Gym", isCustom = true) // the user's own stores too: a duplicate name
        stores.stores.value = listOf(existing, tesco, gym)
        val viewModel = viewModel(SavedStateHandle(route = CustomStore(manualEntry = true)))
        viewModel.state.test {
            viewModel.onNameChange(" existing STORE ")
            expectMostRecentItem().let { state ->
                assertThat(state.nameMatches).containsExactly(existing)
                assertThat(state.canSave).isTrue()
            }
            viewModel.onNameChange("tesco clubcard")
            assertThat(expectMostRecentItem().nameMatches).containsExactly(tesco)
            viewModel.onNameChange("GYM")
            assertThat(expectMostRecentItem().nameMatches).containsExactly(gym)
        }
    }

    @Test
    fun aNameHoldingOnlyPartOfAStoresName_hintsAtNoStore() = runTest { // #188
        stores.stores.value = listOf(aStore(id = "tesco", name = "Tesco"))
        val viewModel = viewModel(SavedStateHandle(route = CustomStore(manualEntry = true)))
        viewModel.state.test {
            viewModel.onNameChange("Tesco Express")
            assertThat(expectMostRecentItem().nameMatches).isEmpty()
            viewModel.onNameChange("Tes")
            assertThat(expectMostRecentItem().nameMatches).isEmpty()
        }
    }

    @Test
    fun theEditForm_hintsAtNoStore() = runTest { // #188: the hint is for a new store
        stores.stores.value = listOf(custom, aStore(id = "tesco", name = "Tesco"))
        val viewModel = editViewModel()
        viewModel.state.test {
            viewModel.onNameChange("Tesco")
            assertThat(expectMostRecentItem().nameMatches).isEmpty()
        }
    }

    @Test
    fun aStoreTheScanSuggests_isNotHintedAtAgainByName() = runTest { // #188: one Use <store> per store
        stores.stores.value = listOf(ruledStore)
        val viewModel = viewModel(SavedStateHandle(route = CustomStore(scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)))
        viewModel.state.test {
            viewModel.onNameChange("Ruled Store")
            expectMostRecentItem().let { state ->
                assertThat(state.scanSuggestions).containsExactly(ruledStore)
                assertThat(state.nameMatches).isEmpty()
            }
        }
    }

    @Test
    fun theCreatedStore_isNotHintedAtByItsOwnName() = runTest { // #188: the list then holds it, under the typed name
        stores.stores.value = emptyList()
        val viewModel = viewModel(SavedStateHandle(route = CustomStore(manualEntry = true)))
        viewModel.state.test {
            viewModel.onNameChange("My Shop")
            viewModel.save()
            val created = expectMostRecentItem()
            assertThat(created.createdStoreId).isNotNull()
            assertThat(stores.stores.value.map { it.name }).containsExactly("My Shop")
            assertThat(created.nameMatches).isEmpty()
        }
    }

    @Test
    fun theNameHint_isBackAfterProcessDeath() = runTest { // #188: the name is in the saved state
        stores.stores.value = listOf(aStore(id = "tesco", name = "Tesco"))
        val handle = SavedStateHandle(route = CustomStore(manualEntry = true))
        viewModel(handle).onNameChange("tesco")

        viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })).state.test {
            assertThat(expectMostRecentItem().nameMatches.map { it.id }).containsExactly("tesco")
        }
    }

    @Test
    fun theStoresTheScanSuggests_areTheOnesPassedOver_notThoseHintedAtByName() = runTest { // #188: the card form suggests only for the scan
        stores.stores.value = listOf(existing, qrStore, ruledStore)
        val viewModel = viewModel(SavedStateHandle(route = CustomStore(scannedContent = "12345674", scannedFormat = BarcodeFormat.CODE_128)))
        viewModel.state.test {
            viewModel.onNameChange("Existing Store")
            expectMostRecentItem().let { state ->
                assertThat(state.nameMatches).containsExactly(existing)
                assertThat(state.passedOver).containsExactly("ruled", "qr").inOrder()
            }
        }
    }

    @Test
    fun aNumberToTypeByHand_passesOverNoStore() = runTest { // #188
        stores.stores.value = listOf(ruledStore)
        viewModel(SavedStateHandle(route = CustomStore(manualEntry = true))).state.test {
            assertThat(expectMostRecentItem().passedOver).isEmpty()
        }
    }

    @Test
    fun theEditForm_showsNoScan() = runTest { // #188: only a new store follows a scan
        stores.stores.value = listOf(custom)
        editViewModel().state.test {
            assertThat(expectMostRecentItem().scan).isNull()
        }
    }

    @Test
    fun aName_letsTheStoreBeCreated_butABlankOneDoesNot() = runTest {
        val viewModel = viewModel()

        viewModel.state.test {
            skipItems(1)

            viewModel.onNameChange("My Shop")
            assertThat(awaitItem().canSave).isTrue()

            viewModel.onNameChange("   ")
            assertThat(awaitItem().canSave).isFalse()
        }
    }

    @Test
    fun create_savesACustomStoreWithTheTrimmedNameAndColour_inCode128_andNamesIt() = runTest { // Code 128: #187
        val viewModel = viewModel()
        val color = CustomStoreViewModel.COLORS[2].hex

        viewModel.onNameChange("  My Shop ")
        viewModel.onColorChange(color)

        viewModel.state.test {
            skipItems(1)
            viewModel.save()

            val created = expectMostRecentItem().createdStoreId
            val saved = stores.stores.value.single { it.id == created }
            assertThat(UUID.fromString(saved.id).toString()).isEqualTo(saved.id)
            assertThat(saved).isEqualTo(
                aStore(
                    id = saved.id,
                    name = "My Shop",
                    color = color,
                    logo = null,
                    aliases = emptyList(),
                    countryCodes = emptyList(),
                    defaultBarcodeFormat = BarcodeFormat.CODE_128,
                    cardNumberRule = null,
                    isCustom = true,
                    updatedAt = now,
                )
            )
        }
    }

    @Test
    fun create_savesTheStoreOnce() = runTest {
        val viewModel = viewModel()
        viewModel.onNameChange("My Shop")

        viewModel.save()
        viewModel.save()

        assertThat(stores.stores.value.filter { it.isCustom }).hasSize(1)
    }

    @Test
    fun aSecondCreateWhileTheFirstIsSaving_savesNothing() = runTest { // #47 review: a double tap
        val viewModel = viewModel()
        viewModel.onNameChange("My Shop")
        val gate = CompletableDeferred<Unit>()
        stores.addGate = gate

        viewModel.save()
        viewModel.save()
        gate.complete(Unit)

        assertThat(stores.stores.value.filter { it.isCustom }).hasSize(1)
    }

    @Test
    fun create_withoutAName_savesNothing() = runTest {
        val viewModel = viewModel()
        viewModel.onNameChange(" ")

        viewModel.save()

        assertThat(stores.stores.value.filter { it.isCustom }).isEmpty()
    }

    @Test
    fun aFailedCreate_saysSo_andCanBeTriedAgain() = runTest {
        val viewModel = viewModel()
        stores.addFailure = IllegalStateException("insert failed")

        viewModel.state.test {
            skipItems(1)
            viewModel.onNameChange("My Shop")
            skipItems(1)

            viewModel.save()
            val failed = expectMostRecentItem()
            assertThat(failed.saveFailed).isTrue()
            assertThat(failed.createdStoreId).isNull()
            assertThat(failed.canSave).isTrue()

            stores.addFailure = null
            viewModel.save()
            val created = expectMostRecentItem()
            assertThat(created.saveFailed).isFalse()
            assertThat(created.createdStoreId).isNotNull()
        }
    }

    @Test
    fun theNameAndColour_areRestoredAfterProcessDeath() = runTest {
        val handle = SavedStateHandle()
        viewModel(handle).apply {
            onNameChange("My Shop")
            onColorChange(CustomStoreViewModel.COLORS[1].hex)
        }

        val restored = viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }))
        assertThat(restored.name).isEqualTo("My Shop")
        restored.state.test {
            val state = awaitItem()
            assertThat(state.name).isEqualTo("My Shop")
            assertThat(state.color).isEqualTo(CustomStoreViewModel.COLORS[1].hex)
        }
    }

    @Test
    fun editingAStore_startsAsTheStore() = runTest { // #53
        stores.stores.value += custom
        val viewModel = editViewModel()

        // The field's text is seeded from the store, once it has loaded (#60).
        assertThat(viewModel.name).isEqualTo("My Shop")
        viewModel.state.test {
            val state = expectMostRecentItem()
            assertThat(state.editing).isTrue()
            assertThat(state.ready).isTrue()
            assertThat(state.name).isEqualTo("My Shop")
            assertThat(state.color).isEqualTo(CustomStoreViewModel.COLORS[4].hex)
            assertThat(state.canSave).isTrue()
        }
    }

    @Test
    fun editingAStore_showsItsLogo() = runTest { // #151
        photos.stored += "logo-1.png"
        stores.stores.value += custom.copy(logo = "logo-1.png")

        editViewModel().state.test {
            val state = expectMostRecentItem()
            assertThat(state.logo).isEqualTo("logo-1.png")
            assertThat(state.storeId).isEqualTo("custom")
        }
    }

    @Test
    fun editingAStore_showsHowItsLogoIsDrawn() = runTest { // #240: the form's logo slot draws it as its tiles do
        val treatment = LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#FFFFFF")
        photos.stored += "logo-1.png"
        stores.stores.value += custom.copy(logo = "logo-1.png", logoTreatment = treatment)

        editViewModel().state.test {
            assertThat(expectMostRecentItem().logoTreatment).isEqualTo(treatment)
        }
    }

    @Test
    fun aLogoWhoseFileIsMissing_isNoLogo() = runTest { // #151
        stores.stores.value += custom.copy(logo = "logo-1.png")

        editViewModel().state.test {
            val state = expectMostRecentItem()
            assertThat(state.ready).isTrue()
            assertThat(state.logo).isNull()
        }
    }

    @Test
    fun aLogoSetWhileTheFormIsOpen_isShown() = runTest { // #151: on the logo screen, opened from the form
        stores.stores.value += custom
        val viewModel = editViewModel()

        viewModel.state.test {
            assertThat(expectMostRecentItem().logo).isNull()
            photos.stored += "logo-1.png"
            stores.setLogo("custom", "logo-1.png")

            assertThat(awaitItem().logo).isEqualTo("logo-1.png")
        }
    }

    @Test
    fun aNewStore_hasNoLogo() = runTest { // #151; #188: until a picture is cropped in its slot
        viewModel().state.test {
            val state = expectMostRecentItem()
            assertThat(state.logo).isNull()
            assertThat(state.storeId).isNull()
        }
    }

    @Test
    fun savingAnEdit_keepsTheStoresLogo() = runTest { // #151
        photos.stored += "logo-1.png"
        stores.stores.value += custom.copy(logo = "logo-1.png")
        val viewModel = editViewModel()

        viewModel.state.test {
            skipItems(1)
            viewModel.onNameChange("My Gym")
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(stores.stores.value.single { it.id == "custom" }.logo).isEqualTo("logo-1.png")
    }

    @Test
    fun savingAnEdit_writesTheNewNameAndColour_keepsTheStoresType_andSaysItIsSaved() = runTest { // #53; the type: #187
        stores.stores.value += custom
        val viewModel = editViewModel()

        viewModel.state.test {
            skipItems(1)
            viewModel.onNameChange(" My Gym ")
            viewModel.onColorChange(CustomStoreViewModel.COLORS[1].hex)
            viewModel.save()

            val state = expectMostRecentItem()
            assertThat(state.saved).isTrue()
            assertThat(state.createdStoreId).isNull()
            assertThat(stores.stores.value.single { it.id == custom.id }).isEqualTo(
                custom.copy(
                    name = "My Gym",
                    color = CustomStoreViewModel.COLORS[1].hex,
                    updatedAt = now,
                )
            )
            assertThat(stores.stores.value).hasSize(2)
        }
    }

    @Test
    fun savingAnEditThatChangesNothing_keepsTheStoresUpdatedAt_andSaysItIsSaved() = runTest { // #57
        stores.stores.value += custom
        val viewModel = editViewModel()

        viewModel.state.test {
            skipItems(1)
            viewModel.onNameChange(" ${custom.name} ") // trimmed on save, so the stored name again
            viewModel.save()

            assertThat(expectMostRecentItem().saved).isTrue()
            assertThat(stores.stores.value.single { it.id == custom.id }).isEqualTo(custom)
        }
    }

    @Test
    fun aColourChangedAndChangedBack_keepsTheStoresUpdatedAt() = runTest { // #57
        stores.stores.value += custom
        val viewModel = editViewModel()

        viewModel.state.test {
            skipItems(1)
            viewModel.onColorChange(CustomStoreViewModel.COLORS[1].hex)
            viewModel.onColorChange(custom.color)
            viewModel.save()

            assertThat(expectMostRecentItem().saved).isTrue()
            assertThat(stores.stores.value.single { it.id == custom.id }.updatedAt).isEqualTo(custom.updatedAt)
        }
    }

    @Test
    fun aColourOnlyChange_movesUpdatedAt() = runTest { // #57
        stores.stores.value += custom
        val viewModel = editViewModel()

        viewModel.state.test {
            skipItems(1)
            viewModel.onColorChange(CustomStoreViewModel.COLORS[1].hex)
            viewModel.save()

            assertThat(expectMostRecentItem().saved).isTrue()
            assertThat(stores.stores.value.single { it.id == custom.id })
                .isEqualTo(custom.copy(color = CustomStoreViewModel.COLORS[1].hex, updatedAt = now))
        }
    }

    @Test
    fun aFailedEdit_saysSo_andCanBeTriedAgain() = runTest { // #53
        stores.stores.value += custom
        stores.updateFailure = IllegalStateException("update failed")
        val viewModel = editViewModel()

        viewModel.state.test {
            skipItems(1)
            viewModel.onNameChange("My Gym")
            viewModel.save()
            val failed = expectMostRecentItem()
            assertThat(failed.saveFailed).isTrue()
            assertThat(failed.saved).isFalse()
            assertThat(failed.canSave).isTrue()

            stores.updateFailure = null
            viewModel.save()
            assertThat(expectMostRecentItem().saved).isTrue()
            assertThat(stores.stores.value.single { it.id == custom.id }.name).isEqualTo("My Gym")
        }
    }

    @Test
    fun editingAStoreThatIsGone_saysSo_andCantBeSaved() = runTest { // #53
        val viewModel = editViewModel()

        viewModel.state.test {
            val state = expectMostRecentItem()
            assertThat(state.storeGone).isTrue()
            assertThat(state.ready).isFalse()
            assertThat(state.canSave).isFalse()
            viewModel.save()
            assertThat(stores.stores.value).hasSize(1)
        }
    }

    @Test
    fun aCatalogueStore_cantBeEdited() = runTest { // #53
        val viewModel = editViewModel("existing")

        viewModel.state.test {
            assertThat(expectMostRecentItem().storeGone).isTrue()
            viewModel.onNameChange("Renamed")
            viewModel.save()
            assertThat(expectMostRecentItem().canSave).isFalse()
            assertThat(stores.stores.value.single().name).isEqualTo("Existing Store")
        }
    }

    @Test
    fun anEdit_isRestoredAfterProcessDeath() = runTest { // #53
        stores.stores.value += custom
        val handle = SavedStateHandle(route = CustomStore(custom.id))
        viewModel(handle).onNameChange("My Gym")

        // The typed name, in the saved state, wins over seeding from the store (#60).
        val restored = viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }))
        assertThat(restored.name).isEqualTo("My Gym")
        restored.state.test {
            val state = expectMostRecentItem()
            assertThat(state.name).isEqualTo("My Gym")
        }
    }

    @Test
    fun anUntouchedEdit_isRestoredAsTheStore() = runTest { // #60: the saved key stays null, so the name is seeded again
        stores.stores.value += custom
        val handle = SavedStateHandle(route = CustomStore(custom.id))
        viewModel(handle)

        // Seeding never writes the store's name into the saved key: untouched stays null (#209).
        assertThat(handle.get<String>("name")).isNull()

        val restored = viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }))

        assertThat(restored.name).isEqualTo("My Shop")
    }

    @Test
    fun aNameTypedBeforeTheStoreLoads_winsOverTheSeeding() = runTest { // #60
        val viewModel = editViewModel()
        viewModel.onNameChange("My Gym")

        stores.stores.value += custom

        assertThat(viewModel.name).isEqualTo("My Gym")
    }

    @Test
    fun theName_isComposeState_writtenAndReadBackAtOnce() { // #60
        val viewModel = viewModel()
        val writes = mutableListOf<Any>()
        val reads = mutableListOf<Any>()

        Snapshot.observe(writeObserver = { writes += it }) { viewModel.onNameChange("My Gym") }
        val name = Snapshot.observe(readObserver = { reads += it }) { viewModel.name }

        // The text field reading the name recomposes on the write itself, with no flow collected in between.
        assertThat(name).isEqualTo("My Gym")
        assertThat(writes).isNotEmpty()
        assertThat(reads).isNotEmpty()
    }

    @Test
    fun aTypedName_isNotOverwritten_whenTheStoreListChanges() = runTest { // #60: seeded once, not per update
        stores.stores.value += custom
        val viewModel = editViewModel()
        viewModel.onNameChange("My Gym")

        photos.stored += "logo-1.png"
        stores.stores.value = stores.stores.value.map { if (it.id == custom.id) it.copy(logo = "logo-1.png") else it }

        assertThat(viewModel.name).isEqualTo("My Gym")
        viewModel.state.test {
            assertThat(expectMostRecentItem().name).isEqualTo("My Gym")
        }
    }

    @Test
    fun aNameClearedToEmpty_staysEmpty_onTheEditForm() = runTest { // #60: only an untouched name is seeded
        stores.stores.value += custom
        val viewModel = editViewModel()
        viewModel.onNameChange("")

        stores.stores.value = stores.stores.value.map { if (it.id == custom.id) it.copy(color = CustomStoreViewModel.COLORS[2].hex) else it }

        assertThat(viewModel.name).isEmpty()
        viewModel.state.test {
            val state = expectMostRecentItem()
            assertThat(state.name).isEmpty()
            assertThat(state.canSave).isFalse()
        }
    }

    @Test
    fun editingAStore_saysHowManyCardsItHas() = runTest { // #53
        stores.stores.value += custom
        cards.cards.value = listOf(
            aLoyaltyCard(id = cardId(1), store = custom),
            aLoyaltyCard(id = cardId(2), store = custom),
            aLoyaltyCard(id = cardId(3), store = stores.stores.value.first()),
        )

        editViewModel().state.test {
            assertThat(expectMostRecentItem().cardCount).isEqualTo(2)
        }
    }

    @Test
    fun delete_removesTheStore_andSaysItIsDeleted() = runTest { // #53
        stores.stores.value += custom
        val viewModel = editViewModel()

        viewModel.state.test {
            skipItems(1)
            viewModel.delete()

            val state = expectMostRecentItem()
            assertThat(state.deletion).isEqualTo(Deletion.DELETED)
            assertThat(state.storeGone).isFalse()
            assertThat(stores.stores.value.map { it.id }).containsExactly("existing")
        }
    }

    @Test
    fun aSecondDeleteWhileTheFirstIsDeleting_deletesOnce() = runTest { // #53: a double tap
        stores.stores.value += custom
        val viewModel = editViewModel()
        val gate = CompletableDeferred<Unit>()
        stores.deleteGate = gate

        viewModel.state.test {
            skipItems(1)
            viewModel.delete()
            viewModel.delete()
            gate.complete(Unit)
            viewModel.delete()

            assertThat(expectMostRecentItem().deletion).isEqualTo(Deletion.DELETED)
            assertThat(stores.deleteCalls).isEqualTo(1)
        }
    }

    @Test
    fun aStoreGoneBeforeItsDeleteReturns_isNotSaidToBeGone() = runTest { // #53 review: Room may re-emit first
        stores.stores.value += custom
        val viewModel = editViewModel()
        val gate = CompletableDeferred<Unit>()
        stores.deleteGate = gate

        viewModel.state.test {
            skipItems(1)
            viewModel.delete()
            stores.stores.value = stores.stores.value.filterNot { it.id == custom.id }

            val state = expectMostRecentItem()
            assertThat(state.deletion).isEqualTo(Deletion.DELETING)
            assertThat(state.storeGone).isFalse()
            gate.complete(Unit)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aFailedDelete_saysSo_canBeTriedAgain_andIsForgottenWhenDismissed() = runTest { // #53
        stores.stores.value += custom
        stores.deleteFailure = IllegalStateException("delete failed")
        val viewModel = editViewModel()

        viewModel.state.test {
            skipItems(1)
            viewModel.delete()
            assertThat(expectMostRecentItem().deletion).isEqualTo(Deletion.FAILED)

            viewModel.dismissDeletion()
            assertThat(expectMostRecentItem().deletion).isEqualTo(Deletion.NONE)

            stores.deleteFailure = null
            viewModel.delete()
            assertThat(expectMostRecentItem().deletion).isEqualTo(Deletion.DELETED)
        }
    }

    @Test
    fun aNewStoreStillSavingWhenTheFormCloses_isStillSaved() = runTest { // #65: Back pressed during the save
        val gate = CompletableDeferred<Unit>()
        stores.addGate = gate
        val owner = ViewModelStore()
        val viewModel = owner.keep { viewModel() }
        viewModel.state.test {
            skipItems(1)
            viewModel.onNameChange("My Gym")
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        owner.clear()
        gate.complete(Unit)

        assertThat(stores.stores.value.map { it.name }).containsExactly("Existing Store", "My Gym")
    }

    @Test
    fun anEditStillSavingWhenTheFormCloses_isStillSaved() = runTest { // #65
        stores.stores.value += custom
        val gate = CompletableDeferred<Unit>()
        stores.updateGate = gate
        val owner = ViewModelStore()
        val viewModel = owner.keep { editViewModel() }
        viewModel.state.test {
            skipItems(1)
            viewModel.onNameChange("My Gym")
            viewModel.save()
            cancelAndIgnoreRemainingEvents()
        }

        owner.clear()
        gate.complete(Unit)

        assertThat(stores.stores.value.single { it.id == custom.id }.name).isEqualTo("My Gym")
    }

    @Test
    fun aDeleteStillRunningWhenTheFormCloses_isStillDone() = runTest { // #65
        stores.stores.value += custom
        val gate = CompletableDeferred<Unit>()
        stores.deleteGate = gate
        val owner = ViewModelStore()
        val viewModel = owner.keep { editViewModel() }
        viewModel.state.test {
            skipItems(1)
            viewModel.delete()
            cancelAndIgnoreRemainingEvents()
        }

        owner.clear()
        gate.complete(Unit)

        assertThat(stores.stores.value.map { it.id }).containsExactly("existing")
    }

    @Test
    fun aNewStore_orOneThatIsGone_isNotDeleted() = runTest { // #53
        viewModel().delete()
        editViewModel("existing").delete()

        assertThat(stores.deleteCalls).isEqualTo(0)
    }

    private val custom = aStore(
        id = "custom",
        name = "My Shop",
        color = CustomStoreViewModel.COLORS[4].hex,
        countryCodes = emptyList(),
        defaultBarcodeFormat = BarcodeFormat.EAN_13,
        isCustom = true,
    )

    @Test
    fun nearestColor_isTheCustomStoreColourNearestInLab() { // #22 slice 2; expected values worked out outside the app
        fun nearest(hex: String?) = CustomStoreViewModel.nearestColor(hex)

        assertThat(nearest("#1E5AA8")).isEqualTo("#1E5AA8") // a swatch itself
        assertThat(nearest("#C62828")).isEqualTo("#C62828")
        assertThat(nearest("#142864")).isEqualTo("#1E5AA8") // navy: blue in Lab, grey by RGB distance
        assertThat(nearest("#003366")).isEqualTo("#1E5AA8") // teal by RGB distance
        assertThat(nearest("#0000FF")).isEqualTo("#6A1B9A") // pure blue lands on purple, a known odd pick
        assertThat(nearest("#8B4513")).isEqualTo("#C62828") // saddle-brown on red, likewise
        // #340: white and black aren't in the search; in it, they'd be the nearest to these (ΔE 24.4 and 21.5).
        assertThat(nearest("#001030")).isEqualTo("#455A64") // a near-black navy, chroma 23.8: grey, as before
        assertThat(nearest("#FFF5CC")).isEqualTo("#00796B") // a pale yellow, chroma 21.2: teal, as before
        assertThat(nearest(null)).isEqualTo("#1E5AA8")
        assertThat(nearest("rgb(1,2,3)")).isEqualTo("#1E5AA8")
    }

    @Test
    fun aNeutralPassColour_isWhiteOrBlackByItsLightness_orTheDefaultBetween() { // #340; L* worked out outside the app
        fun nearest(hex: String) = CustomStoreViewModel.nearestColor(hex)

        // White at L* 90 and up, black at 20 and under; chroma under 5 is neutral, as before (an off-white is 2.5).
        for (white in listOf("#FFFFFF", "#F5F5F0", "#E3E3E3")) assertWithMessage(white).that(nearest(white)).isEqualTo("#FFFFFF") // L* 100, 96.5, 90.2
        for (black in listOf("#000000", "#1C1C1E", "#2B2B2B", "#303030")) assertWithMessage(black).that(nearest(black)).isEqualTo("#000000") // L* 0, 11, 17.5, 19.9
        for (grey in listOf("#E2E2E2", "#808080", "#313131")) assertWithMessage(grey).that(nearest(grey)).isEqualTo("#1E5AA8") // L* 89.9, 53.6, 20.3
        assertThat(nearest("#455A64")).isEqualTo("#455A64") // the grey swatch is no neutral (chroma 9.9)
    }

    @Test
    fun createUntouched_forAWhitePass_savesAWhiteStore() = runTest { // #340
        val form = viewModel(SavedStateHandle(route = passRoute().copy(passColor = "#FFFFFF")))

        form.state.test {
            skipItems(1)
            form.save()

            val created = expectMostRecentItem().createdStoreId
            assertThat(stores.stores.value.single { it.id == created }.color).isEqualTo("#FFFFFF")
        }
    }

    @Test
    fun aPassesNameAndColour_openTheNewStoreForm_fromItsFirstState() = runTest { // #22 slice 2
        val form = viewModel(SavedStateHandle(route = passRoute()))

        assertThat(form.name).isEqualTo("Example Market")
        form.state.test {
            val first = awaitItem()
            assertThat(first.name).isEqualTo("Example Market")
            assertThat(first.color).isEqualTo("#C62828")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun createUntouched_savesThePassesNameAndNearestColour() = runTest { // #22 slice 2
        val form = viewModel(SavedStateHandle(route = passRoute()))

        form.state.test {
            skipItems(1)
            form.save()

            val created = expectMostRecentItem().createdStoreId
            val saved = stores.stores.value.single { it.id == created }
            assertThat(saved.name).isEqualTo("Example Market")
            assertThat(saved.color).isEqualTo("#C62828")
        }
    }

    @Test
    fun aNameOrColourTheUserGives_winsOverThePasses_andOutlastsProcessDeath() = runTest { // #22 slice 2
        val handle = SavedStateHandle(route = passRoute())
        val form = viewModel(handle)
        form.onNameChange("My Market")
        form.onColorChange(CustomStoreViewModel.COLORS[2].hex)

        val restored = viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }))

        restored.state.test {
            val state = expectMostRecentItem()
            assertThat(state.name).isEqualTo("My Market")
            assertThat(state.color).isEqualTo(CustomStoreViewModel.COLORS[2].hex)
        }
    }

    @Test
    fun anUntouchedPassNameAndColour_areNoChange_butAnEditIs() = runTest { // #22 slice 2, #209
        val form = viewModel(SavedStateHandle(route = passRoute()))

        form.state.test {
            assertThat(expectMostRecentItem().hasChanges).isFalse()
            form.onColorChange(CustomStoreViewModel.COLORS[0].hex)
            assertThat(expectMostRecentItem().hasChanges).isTrue()
            form.onColorChange("#C62828")
            form.onNameChange(" Example Market ")
            assertThat(expectMostRecentItem().hasChanges).isFalse()
            form.onNameChange("Example")
            assertThat(expectMostRecentItem().hasChanges).isTrue()
        }
    }

    private fun passRoute() = CustomStore(
        scannedContent = "123", scannedFormat = BarcodeFormat.CODE_128,
        passName = "Example Market", passColor = "#8B4513", passLabel = "Rewards",
    )

    @Test
    fun anUntouchedForm_hasNoChanges_creatingOrEditing() = runTest { // #209
        stores.stores.value += custom

        viewModel().state.test { assertThat(expectMostRecentItem().hasChanges).isFalse() }
        editViewModel().state.test { assertThat(expectMostRecentItem().hasChanges).isFalse() }
    }

    @Test
    fun theNameOrColour_isAChange_whenItDiffersFromTheStoreOrTheDefaults() = runTest { // #209
        stores.stores.value += custom
        val edits: List<Pair<String, CustomStoreViewModel.() -> Unit>> = listOf(
            "name" to { onNameChange("My Gym") },
            "colour" to { onColorChange(CustomStoreViewModel.COLORS[1].hex) },
        )

        for ((what, edit) in edits) {
            for (form in listOf(viewModel(), editViewModel())) {
                form.state.test {
                    skipItems(1)
                    form.edit()
                    assertWithMessage(what).that(expectMostRecentItem().hasChanges).isTrue()
                }
            }
        }
    }

    @Test
    fun aValueChangedAndChangedBack_orOnlyPaddedWithSpaces_isNoChange() = runTest { // #209
        stores.stores.value += custom
        val form = editViewModel()

        form.state.test {
            skipItems(1)
            form.onNameChange("My Gym")
            form.onNameChange(" My Shop ")
            form.onColorChange(CustomStoreViewModel.COLORS[1].hex)
            form.onColorChange(CustomStoreViewModel.COLORS[4].hex)

            assertThat(expectMostRecentItem().hasChanges).isFalse()
        }
    }

    @Test
    fun aChange_isStillAChange_afterProcessDeath() = runTest { // #209
        stores.stores.value += custom
        val handle = SavedStateHandle(route = CustomStore(custom.id))
        viewModel(handle).onNameChange("My Gym")

        viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })).state.test {
            assertThat(expectMostRecentItem().hasChanges).isTrue()
        }
    }

    @Test
    fun onceSavingHasStarted_orTheStoreIsDeleting_theFormHasNoChangesToAskAbout() = runTest { // #209: Back leaves (#65)
        stores.stores.value += custom
        stores.updateGate = CompletableDeferred()
        stores.deleteGate = CompletableDeferred()
        val saving = editViewModel()
        val deleting = editViewModel()

        saving.state.test {
            skipItems(1)
            saving.onNameChange("My Gym")
            saving.save()
            assertThat(expectMostRecentItem().hasChanges).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
        deleting.state.test {
            skipItems(1)
            deleting.onNameChange("My Gym")
            deleting.delete()
            assertThat(expectMostRecentItem().hasChanges).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
        stores.updateGate!!.complete(Unit)
        stores.deleteGate!!.complete(Unit)
    }

    // --- The new store's logo slot (#188) ---

    @Test
    fun aPickedPicture_opensTheSquareCrop_andTheCropIsHeldAsTheNewStoresLogo() = runTest { // #188
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onLogoPicked(picked)
            assertThat(expectMostRecentItem().cropping).isEqualTo("staged-1")

            viewModel.confirmLogoCrop(square)
            val state = expectMostRecentItem()
            assertThat(state.cropping).isNull()
            assertThat(state.logo).isEqualTo("logo-1")
            assertThat(photos.croppedLogos).containsExactly("staged-1" to square)
        }
    }

    @Test
    fun aPickedSvg_isStagedAsALogo() = runTest { // #188, #211: stageLogo draws it; stage would refuse it
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onLogoPicked(Uri.parse("content://media/picker/0/logo.svg"))
            assertThat(expectMostRecentItem().cropping).isEqualTo("staged-1")
        }
    }

    @Test
    fun aCancelledPick_opensNothing() = runTest { // #188
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onLogoPicked(null)
            assertThat(expectMostRecentItem().cropping).isNull()
            assertThat(photos.staged).isEmpty()
        }
    }

    @Test
    fun aPictureThatCantBeCopiedIn_orCropped_saysSo() = runTest { // #188
        val viewModel = newForm()
        viewModel.state.test {
            photos.importFailure = java.io.IOException("unreadable")
            viewModel.onLogoPicked(picked)
            expectMostRecentItem().let { state ->
                assertThat(state.logoFailed).isTrue()
                assertThat(state.cropping).isNull()
            }

            photos.importFailure = null
            viewModel.onLogoPicked(picked)
            assertThat(expectMostRecentItem().logoFailed).isFalse()
            photos.cropFailure = java.io.IOException("can't encode")
            viewModel.confirmLogoCrop(square)
            expectMostRecentItem().let { state ->
                assertThat(state.logoFailed).isTrue()
                assertThat(state.logo).isNull()
                assertThat(state.logoWorking).isFalse()
            }
        }
    }

    @Test
    fun whileAPictureIsCopiedIn_aSecondPickAndCreateWait() = runTest { // #188: Create would orphan the copy
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onNameChange("My Shop")
            photos.importGate = CompletableDeferred()
            viewModel.onLogoPicked(picked)
            expectMostRecentItem().let { state ->
                assertThat(state.logoWorking).isTrue()
                assertThat(state.canSave).isFalse()
                assertThat(state.canChangeLogo).isFalse()
            }
            viewModel.onLogoPicked(Uri.parse("content://media/picker/0/2"))
            viewModel.save()
            photos.importGate!!.complete(Unit)

            expectMostRecentItem().let { state ->
                assertThat(state.cropping).isEqualTo("staged-1")
                assertThat(state.canSave).isFalse() // nor while the crop is open
            }
            assertThat(photos.staged).containsExactly(picked)
            assertThat(stores.stores.value).containsExactly(existing)
        }
    }

    @Test
    fun theHeldLogo_andAnOpenCrop_areBackAfterProcessDeath() = runTest { // #188: both are in the saved state
        val handle = SavedStateHandle(route = CustomStore(manualEntry = true))
        val first = viewModel(handle)
        first.state.test {
            first.onLogoPicked(picked)
            first.confirmLogoCrop(square)
            first.onLogoPicked(Uri.parse("content://media/picker/0/2"))
            assertThat(expectMostRecentItem().cropping).isEqualTo("staged-2")
        }

        viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })).state.test {
            val state = expectMostRecentItem()
            assertThat(state.logo).isEqualTo("logo-1")
            assertThat(state.cropping).isEqualTo("staged-2")
        }
    }

    @Test
    fun aHeldLogoWhoseFileIsGone_isNoLogo_andIsNotSaved() = runTest { // #188: swept while the form was away a day
        val handle = SavedStateHandle(route = CustomStore(manualEntry = true))
        val first = viewModel(handle)
        first.state.test {
            first.onNameChange("My Shop")
            first.onLogoPicked(picked)
            first.confirmLogoCrop(square)
            assertThat(expectMostRecentItem().logo).isEqualTo("logo-1")
        }
        photos.stored -= "logo-1"

        val restored = viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }))
        restored.state.test {
            expectMostRecentItem().let { state ->
                assertThat(state.logo).isNull()
                assertThat(state.hasChanges).isTrue() // the name; a logo it doesn't show isn't one (PR #261 review)
            }
            restored.onNameChange("")
            assertThat(expectMostRecentItem().hasChanges).isFalse()
            restored.onNameChange("My Shop")
            restored.save()
            assertThat(expectMostRecentItem().createdStoreId).isNotNull()
        }
        assertThat(stores.stores.value.single { it.name == "My Shop" }.logo).isNull()
    }

    @Test
    fun creatingTheStore_savesItWithTheHeldLogo() = runTest { // #188
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onNameChange("My Shop")
            viewModel.onLogoPicked(picked)
            viewModel.confirmLogoCrop(square)
            viewModel.save()
            val created = expectMostRecentItem().createdStoreId
            assertThat(stores.stores.value.single { it.id == created }.logo).isEqualTo("logo-1")
            assertThat(photos.stored).contains("logo-1")
        }
    }

    @Test
    fun theLogo_isCheckedAgainstTheColour_asTheFormShowsIt_andAsCreateSavesIt() = runTest { // #188, #240
        // Light grey #C0C0C0 (luminance 0.527) has 3.74:1 contrast with blue #1E5AA8 (0.104): legible, drawn as is. On
        // orange #EF6C00 (0.291) it has 1.69:1: it blends in; recolouring leaves grey alone (not near orange), so it is
        // drawn in a single colour, black, which contrasts more with orange (6.82:1) than white (3.08:1).
        val grey = 0xFFC0C0C0.toInt()
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onNameChange("My Shop")
            viewModel.onLogoPicked(picked)
            photos.logoPixels["logo-1"] = IntArray(4) { grey }
            viewModel.confirmLogoCrop(square)
            assertThat(expectMostRecentItem().logoTreatment).isEqualTo(LogoTreatment.AS_IS)

            viewModel.onColorChange("#EF6C00")
            val inBlack = LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#000000")
            assertThat(expectMostRecentItem().logoTreatment).isEqualTo(inBlack)

            viewModel.save()
            val created = expectMostRecentItem().createdStoreId
            assertThat(stores.stores.value.single { it.id == created }.logoTreatment).isEqualTo(inBlack)
        }
    }

    @Test
    fun aFailedCreate_keepsTheLogoHeld_forTheNextTry() = runTest { // #188
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onNameChange("My Shop")
            viewModel.onLogoPicked(picked)
            viewModel.confirmLogoCrop(square)
            stores.addFailure = IllegalStateException("disk full")
            viewModel.save()
            expectMostRecentItem().let { state ->
                assertThat(state.saveFailed).isTrue()
                assertThat(state.logo).isEqualTo("logo-1")
            }
            viewModel.discard() // a failed Create hands nothing on: Discard deletes it again
            assertThat(photos.stored).doesNotContain("logo-1")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theEditForm_holdsNoNewLogo() = runTest { // #188: its logo is changed on the logo screen (#151)
        val viewModel = editViewModel()
        viewModel.state.test {
            viewModel.onLogoPicked(picked)
            val state = expectMostRecentItem()
            assertThat(state.cropping).isNull()
            assertThat(state.canChangeLogo).isFalse()
            assertThat(photos.staged).isEmpty()
        }
    }

    @Test
    fun aNewCrop_deletesTheLogoItReplaces_onceTheNewOneIsHeld() = runTest { // #188
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onLogoPicked(picked)
            viewModel.confirmLogoCrop(square)
            viewModel.onLogoPicked(Uri.parse("content://media/picker/0/2"))
            viewModel.confirmLogoCrop(square)
            assertThat(expectMostRecentItem().logo).isEqualTo("logo-2")
            assertThat(photos.stored).doesNotContain("logo-1")
            assertThat(photos.stored).contains("logo-2")
        }
    }

    @Test
    fun aCropThatFails_keepsTheLogoItWouldHaveReplaced() = runTest { // #188
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onLogoPicked(picked)
            viewModel.confirmLogoCrop(square)
            viewModel.onLogoPicked(Uri.parse("content://media/picker/0/2"))
            photos.cropFailure = java.io.IOException("can't encode")
            viewModel.confirmLogoCrop(square)
            assertThat(expectMostRecentItem().logo).isEqualTo("logo-1")
            assertThat(photos.stored).contains("logo-1")
        }
    }

    @Test
    fun cancellingTheCrop_deletesTheStagedPicture_andKeepsTheHeldLogo() = runTest { // #188
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onLogoPicked(picked)
            viewModel.confirmLogoCrop(square)
            viewModel.onLogoPicked(Uri.parse("content://media/picker/0/2"))
            viewModel.cancelLogoCrop()
            val state = expectMostRecentItem()
            assertThat(state.cropping).isNull()
            assertThat(state.logo).isEqualTo("logo-1")
            assertThat(photos.stored).doesNotContain("staged-2")
        }
    }

    @Test
    fun removingTheHeldLogo_deletesIt() = runTest { // #188
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onLogoPicked(picked)
            viewModel.confirmLogoCrop(square)
            viewModel.removeLogo()
            assertThat(expectMostRecentItem().logo).isNull()
            assertThat(photos.stored).doesNotContain("logo-1")
        }
    }

    @Test
    fun aHeldLogo_isAChange() = runTest { // #188, #209: Back asks before it is deleted
        val viewModel = newForm()
        viewModel.state.test {
            assertThat(expectMostRecentItem().hasChanges).isFalse()
            viewModel.onLogoPicked(picked)
            viewModel.confirmLogoCrop(square)
            assertThat(expectMostRecentItem().hasChanges).isTrue()
            viewModel.removeLogo()
            assertThat(expectMostRecentItem().hasChanges).isFalse()
        }
    }

    @Test
    fun discard_deletesTheHeldLogo_andAStagedCropPicture() = runTest { // #188: Discard on Back, and Use <store>
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onLogoPicked(picked)
            viewModel.confirmLogoCrop(square)
            viewModel.onLogoPicked(Uri.parse("content://media/picker/0/2"))
            viewModel.discard()
            val state = expectMostRecentItem()
            assertThat(state.logo).isNull()
            assertThat(state.cropping).isNull()
            assertThat(photos.stored).containsNoneOf("logo-1", "staged-2")
        }
    }

    @Test
    fun aCropFinishingAfterADiscard_isDeletedToo() = runTest { // #188: Use <store> tapped while the crop is stored
        val owner = ViewModelStore()
        val viewModel = owner.keep { newForm() }
        viewModel.onLogoPicked(picked)
        photos.cropGate = CompletableDeferred()
        viewModel.confirmLogoCrop(square)
        viewModel.discard()
        owner.clear() // the form leaves, as Use <store> and Discard make it

        photos.cropGate!!.complete(Unit)

        assertThat(photos.croppedLogos).hasSize(1)
        assertThat(photos.stored).doesNotContain("logo-1")
    }

    @Test
    fun aCropFinishingAfterTheFormIsLeft_withoutADiscard_isDeleted() = runTest { // #188, PR #261 review
        // Back with no name and no logo held yet leaves without asking, so without Discard.
        val owner = ViewModelStore()
        val viewModel = owner.keep { newForm() }
        viewModel.onLogoPicked(picked)
        photos.cropGate = CompletableDeferred()
        viewModel.confirmLogoCrop(square)
        owner.clear()

        photos.cropGate!!.complete(Unit)

        assertThat(photos.croppedLogos).hasSize(1)
        assertThat(photos.stored).doesNotContain("logo-1")
    }

    @Test
    fun aDiscard_whileCreateRuns_orAfterIt_leavesTheStoresLogo() = runTest { // #188: the store names it
        val viewModel = newForm()
        viewModel.state.test {
            viewModel.onNameChange("My Shop")
            viewModel.onLogoPicked(picked)
            viewModel.confirmLogoCrop(square)
            stores.addGate = CompletableDeferred()
            viewModel.save()
            viewModel.discard()
            stores.addGate!!.complete(Unit)
            assertThat(expectMostRecentItem().createdStoreId).isNotNull()
            viewModel.discard()
            assertThat(photos.stored).contains("logo-1")
        }
    }

    @Test
    fun aFormRestoredWhileItsCreateRan_doesntDeleteTheLogoHandedToIt() = runTest { // #188, as #99/#141
        val handle = SavedStateHandle(route = CustomStore(manualEntry = true))
        val first = viewModel(handle)
        stores.addGate = CompletableDeferred()
        first.state.test {
            first.onNameChange("My Shop")
            first.onLogoPicked(picked)
            first.confirmLogoCrop(square)
            first.save()
            cancelAndIgnoreRemainingEvents()
        }
        val snapshot = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }) // the activity saves its state
        stores.addGate!!.complete(Unit)

        val restored = viewModel(snapshot)
        restored.state.test {
            assertThat(expectMostRecentItem().canChangeLogo).isFalse() // PR #261 review: it would do nothing
        }
        restored.discard()
        assertThat(photos.stored).contains("logo-1")
    }


    // Remove background on the held logo (#252 slice 2). The logo cropped first is `logo-1`, read as LOGO_ON_WHITE; a cut
    // is stored as `cut-1`, `cut-2`…

    @Test
    fun aHeldLogo_offersRemoveBackground_andItOpensOnTheCutAtTolerance10() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        assertThat(viewModel.state.value.canRemoveBackground).isFalse()
        holdALogoOnWhite(viewModel)
        assertThat(viewModel.state.value.canRemoveBackground).isTrue()

        viewModel.openRemoveBackground()

        val cut = viewModel.state.value.backgroundCut!!
        assertThat(cut.tolerance).isEqualTo(10f)
        assertThat(cut.picture?.pixels?.toList()).containsExactly(0, 0, 0, 0, BRAND, 0, 0, 0, 0).inOrder()
        assertThat(viewModel.state.value.canChangeLogo).isFalse()
        assertThat(viewModel.state.value.canSave).isFalse()
    }

    @Test
    fun aHeldLogoWhoseFileIsGone_offersNoRemoveBackground() = runTest { // PR #302 review: it is no logo
        val handle = SavedStateHandle(route = CustomStore(manualEntry = true))
        holdALogoOnWhite(viewModel(handle).also { subscribe(it) })
        photos.stored -= "logo-1" // swept while the form was away

        val restored = viewModel(snapshotOf(handle)).also { subscribe(it) }

        assertThat(restored.state.value.logo).isNull()
        assertThat(restored.state.value.canRemoveBackground).isFalse()
    }

    @Test
    fun theEditForm_hasNoRemoveBackground() = runTest {
        val viewModel = editViewModel().also { subscribe(it) }

        viewModel.openRemoveBackground()

        assertThat(viewModel.state.value.canRemoveBackground).isFalse()
        assertThat(viewModel.state.value.backgroundCut).isNull()
    }

    @Test
    fun aHeldLogoThatCantBeRead_opensThePanel_withNothingToApply() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        holdALogoOnWhite(viewModel, picture = null)

        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        assertThat(viewModel.state.value.backgroundCut).isEqualTo(BackgroundCutPreview(picture = null, tolerance = 10f))
        assertThat(photos.storedLogos).isEmpty()
        assertThat(viewModel.state.value.logo).isEqualTo("logo-1")
    }

    @Test
    fun theSliderRecutsWithin0And40_andCancelClosesThePanel_writingNothing() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()

        viewModel.onCutTolerance(55f)
        assertThat(viewModel.state.value.backgroundCut?.tolerance).isEqualTo(40f)
        viewModel.onCutTolerance(0f)
        // #F5F5F5 is ΔE 3.4625 from white: at 0 it is in the ramp, alpha 88, its grey un-mixed to 226 (as on the logo screen).
        assertThat(viewModel.state.value.backgroundCut?.picture?.pixels?.get(5)).isEqualTo(0x58E2E2E2)
        viewModel.cancelRemoveBackground()

        assertThat(viewModel.state.value.backgroundCut).isNull()
        assertThat(viewModel.state.value.logo).isEqualTo("logo-1")
        assertThat(photos.stored).containsExactly("logo-1")
        assertThat(viewModel.state.value.canUndoBackground).isFalse()
    }

    @Test
    fun theOpenPanel_andItsTolerance_areBackAfterProcessDeath() = runTest {
        val handle = SavedStateHandle(route = CustomStore(manualEntry = true))
        val first = viewModel(handle).also { subscribe(it) }
        holdALogoOnWhite(first)
        first.openRemoveBackground()
        first.onCutTolerance(25f)

        val restored = viewModel(snapshotOf(handle)).also { subscribe(it) }

        assertThat(restored.state.value.backgroundCut?.tolerance).isEqualTo(25f)
        assertThat(restored.state.value.backgroundCut?.picture).isNotNull()
    }

    @Test
    fun applying_holdsTheCut_drawnAsTheContrastCheckChooses_andKeepsTheOriginalForUndo() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        viewModel.onColorChange("#336699")
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()

        viewModel.applyRemoveBackground()

        val state = viewModel.state.value
        assertThat(photos.storedLogos.single().pixels.toList()).containsExactly(0, 0, 0, 0, BRAND, 0, 0, 0, 0).inOrder()
        assertThat(state.logo).isEqualTo("cut-1")
        // What is left is the brand-coloured middle: it blends into the form's colour, so it is Recoloured white.
        assertThat(state.logoTreatment).isEqualTo(LogoTreatment(style = LogoStyle.RECOLOUR, tint = "#FFFFFF"))
        assertThat(state.backgroundCut).isNull()
        assertThat(state.canUndoBackground).isTrue()
        assertThat(state.logoWorking).isFalse()
        assertThat(photos.stored).containsExactly("logo-1", "cut-1")
    }

    @Test
    fun undo_bringsTheHeldLogoBack_andDeletesTheCut() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.undoRemoveBackground()

        assertThat(viewModel.state.value.logo).isEqualTo("logo-1")
        assertThat(viewModel.state.value.canUndoBackground).isFalse()
        assertThat(photos.stored).containsExactly("logo-1")
    }

    @Test
    fun undo_isBackAfterProcessDeath() = runTest {
        val handle = SavedStateHandle(route = CustomStore(manualEntry = true))
        val first = viewModel(handle).also { subscribe(it) }
        holdALogoOnWhite(first)
        first.openRemoveBackground()
        first.applyRemoveBackground()

        val restored = viewModel(snapshotOf(handle)).also { subscribe(it) }
        assertThat(restored.state.value.canUndoBackground).isTrue()
        restored.undoRemoveBackground()

        assertThat(restored.state.value.logo).isEqualTo("logo-1")
        assertThat(photos.stored).containsExactly("logo-1")
    }

    @Test
    fun anOriginalWhoseFileIsGone_offersNoUndo() = runTest {
        val handle = SavedStateHandle(route = CustomStore(manualEntry = true))
        val viewModel = viewModel(handle).also { subscribe(it) }
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()
        photos.stored -= "logo-1" // swept while the form was away

        val restored = viewModel(snapshotOf(handle)).also { subscribe(it) }

        assertThat(restored.state.value.canUndoBackground).isFalse()
        restored.undoRemoveBackground()
        assertThat(restored.state.value.logo).isEqualTo("cut-1")
    }

    @Test
    fun aSecondApply_keepsOnlyTheLatestStep() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        assertThat(viewModel.state.value.logo).isEqualTo("cut-2")
        assertThat(photos.stored).containsExactly("cut-1", "cut-2")
        viewModel.undoRemoveBackground()
        assertThat(viewModel.state.value.logo).isEqualTo("cut-1")
        assertThat(photos.stored).containsExactly("cut-1")
    }

    @Test
    fun aNewCrop_endsUndo_onceItIsHeld_andAFailedOneKeepsIt() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.onLogoPicked(picked)
        photos.cropFailure = IllegalStateException("decode failed")
        viewModel.confirmLogoCrop(square)
        assertThat(viewModel.state.value.canUndoBackground).isTrue()
        assertThat(photos.stored).containsExactly("logo-1", "cut-1")

        photos.cropFailure = null
        viewModel.onLogoPicked(picked)
        viewModel.confirmLogoCrop(square)

        assertThat(viewModel.state.value.logo).isEqualTo("logo-3")
        assertThat(viewModel.state.value.canUndoBackground).isFalse()
        assertThat(photos.stored).containsExactly("logo-3")
    }

    @Test
    fun removingTheLogo_deletesTheCut_andTheOriginal() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.removeLogo()

        assertThat(viewModel.state.value.logo).isNull()
        assertThat(viewModel.state.value.canUndoBackground).isFalse()
        assertThat(photos.stored).isEmpty()
    }

    @Test
    fun discard_deletesTheCut_andTheOriginal() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.discard()

        assertThat(photos.stored).isEmpty()
    }

    @Test
    fun anApplyFinishingAfterADiscard_orAfterTheFormIsCleared_deletesTheCut() = runTest {
        for (discards in listOf(true, false)) {
            photos.stored.clear()
            photos.storedLogos.clear()
            photos.croppedLogos.clear()
            val owner = ViewModelStore()
            val viewModel = owner.keep { newForm() }
            holdALogoOnWhite(viewModel)
            viewModel.openRemoveBackground()
            photos.storeLogoGate = CompletableDeferred()
            viewModel.applyRemoveBackground()
            if (discards) viewModel.discard()
            owner.clear()

            photos.storeLogoGate!!.complete(Unit)

            assertWithMessage("discards: $discards").that(photos.storedLogos).hasSize(1)
            // Without a Discard the saved state still names the held original (a form restored after its activity was
            // destroyed, #95, still has it); the cut nothing names is deleted either way.
            assertWithMessage("discards: $discards").that(photos.stored).isEqualTo(if (discards) emptySet() else setOf("logo-1"))
        }
    }

    @Test
    fun create_withACut_savesTheStoreWithIt_andDeletesTheOriginal() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        viewModel.onNameChange("My Shop")
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()

        viewModel.save()

        assertThat(stores.stores.value.single { it.name == "My Shop" }.logo).isEqualTo("cut-1")
        assertThat(photos.stored).containsExactly("cut-1")
        assertThat(viewModel.state.value.canUndoBackground).isFalse()
    }

    @Test
    fun whileCreateRuns_thereIsNoUndo_andACreateThatFailsKeepsIt() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        viewModel.onNameChange("My Shop")
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()
        viewModel.applyRemoveBackground()
        stores.addGate = CompletableDeferred()
        stores.addFailure = IllegalStateException("insert failed")

        viewModel.save()
        assertThat(viewModel.state.value.canUndoBackground).isFalse()
        viewModel.undoRemoveBackground()
        stores.addGate!!.complete(Unit)

        assertThat(viewModel.state.value.saveFailed).isTrue()
        assertThat(viewModel.state.value.logo).isEqualTo("cut-1")
        assertThat(viewModel.state.value.canUndoBackground).isTrue()
        assertThat(photos.stored).containsExactly("logo-1", "cut-1")
    }

    @Test
    fun aFormRestoredWhileItsCreateRan_offersNoUndo_andDeletesNothing() = runTest {
        val handle = SavedStateHandle(route = CustomStore(manualEntry = true))
        val first = viewModel(handle).also { subscribe(it) }
        first.onNameChange("My Shop")
        holdALogoOnWhite(first)
        first.openRemoveBackground()
        first.applyRemoveBackground()
        stores.addGate = CompletableDeferred()
        first.save()
        val snapshot = snapshotOf(handle) // the activity saves its state while Create runs

        val restored = viewModel(snapshot).also { subscribe(it) }

        assertThat(restored.state.value.canUndoBackground).isFalse()
        restored.undoRemoveBackground()
        restored.discard()
        assertThat(photos.stored).containsExactly("logo-1", "cut-1")
    }

    @Test
    fun withThePanelOpen_orAnApplyRunning_createAndTheLogoButtonsWait_butThePanelWorks() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        viewModel.onNameChange("My Shop")
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()

        viewModel.save()
        viewModel.removeLogo()
        viewModel.onLogoPicked(picked)
        assertThat(stores.stores.value.none { it.name == "My Shop" }).isTrue()
        assertThat(viewModel.state.value.logo).isEqualTo("logo-1")
        assertThat(photos.staged).hasSize(1) // only the held logo's picture
        viewModel.onCutTolerance(20f)
        assertThat(viewModel.state.value.backgroundCut?.tolerance).isEqualTo(20f)

        photos.storeLogoGate = CompletableDeferred()
        viewModel.applyRemoveBackground()
        assertThat(viewModel.state.value.logoWorking).isTrue()
        viewModel.cancelRemoveBackground()
        viewModel.onCutTolerance(30f)
        viewModel.save()
        viewModel.removeLogo()
        assertThat(viewModel.state.value.backgroundCut?.tolerance).isEqualTo(20f)
        assertThat(stores.stores.value.none { it.name == "My Shop" }).isTrue()

        photos.storeLogoGate!!.complete(Unit)
        assertThat(viewModel.state.value.logo).isEqualTo("cut-1")
        assertThat(viewModel.state.value.backgroundCut).isNull()
    }

    @Test
    fun anApplyThatFails_keepsTheHeldLogo_saysSo_andLeavesNoFile() = runTest {
        val viewModel = newForm().also { subscribe(it) }
        holdALogoOnWhite(viewModel)
        viewModel.openRemoveBackground()
        photos.storeLogoFailure = IllegalStateException("disk full")

        viewModel.applyRemoveBackground()

        val state = viewModel.state.value
        assertThat(state.logo).isEqualTo("logo-1")
        assertThat(state.logoFailed).isTrue()
        assertThat(state.backgroundCut).isNull()
        assertThat(state.canUndoBackground).isFalse()
        assertThat(photos.stored).containsExactly("logo-1")
    }

    // A Wallet pass's logo (#22 slice 3): `pass-logo-1`, a stored logo the form holds but doesn't own, read as LOGO_ON_WHITE.

    @Test
    fun aPassesLogo_opensTheNewStoreForm_inItsLogoSlot() = runTest {
        val form = passLogoForm().also { subscribe(it) }

        assertThat(form.state.value.logo).isEqualTo(PASS_LOGO)
        assertThat(form.state.value.canRemoveBackground).isTrue()
        assertThat(form.state.value.hasChanges).isFalse()
    }

    @Test
    fun createUntouched_savesACopyOfThePassesLogo_withItsTreatment() = runTest {
        // Light grey #C0C0C0 on the pass's orange #EF6C00 (a store colour, so its own nearest) has 1.69:1: it blends in,
        // and is drawn in black, which contrasts more with orange (6.82:1) than white (3.08:1), as in
        // theLogo_isCheckedAgainstTheColour_asTheFormShowsIt_andAsCreateSavesIt.
        val form = passLogoForm(passColor = "#EF6C00", pixels = IntArray(4) { 0xFFC0C0C0.toInt() }).also { subscribe(it) }

        form.save()

        val saved = stores.stores.value.single { it.id == form.state.value.createdStoreId }
        assertThat(saved.logo).isEqualTo("staged-1") // the fake's name for a copy
        assertThat(saved.logoTreatment).isEqualTo(LogoTreatment(style = LogoStyle.SINGLE_COLOUR, tint = "#000000"))
        assertThat(photos.stagedPhotos).containsExactly(PASS_LOGO)
        assertThat(photos.stored).containsExactly(PASS_LOGO, "staged-1")
    }

    @Test
    fun aPickedLogo_replacesThePassesLogo_withoutDeletingIt() = runTest {
        val form = passLogoForm().also { subscribe(it) }

        form.onLogoPicked(picked)
        form.confirmLogoCrop(square)

        assertThat(form.state.value.logo).isEqualTo("logo-1")
        assertThat(form.state.value.hasChanges).isTrue()
        assertThat(photos.stored).containsExactly(PASS_LOGO, "logo-1")
    }

    @Test
    fun removeLogo_dropsThePassesLogo_withoutDeletingIt_evenAfterProcessDeath() = runTest {
        val handle = SavedStateHandle(route = passRoute().copy(passLogo = PASS_LOGO)).also { holdThePassesLogo() }
        val form = viewModel(handle).also { subscribe(it) }

        form.removeLogo()

        assertThat(form.state.value.logo).isNull()
        assertThat(form.state.value.hasChanges).isTrue()
        assertThat(photos.stored).containsExactly(PASS_LOGO)
        val restored = viewModel(snapshotOf(handle)).also { subscribe(it) }
        assertThat(restored.state.value.logo).isNull()
        restored.save()
        assertThat(stores.stores.value.single { it.id == restored.state.value.createdStoreId }.logo).isNull()
    }

    @Test
    fun anUntouchedPassLogo_isNoChange_butRemovingOrCuttingItIs() = runTest { // #209; a picked one: aPickedLogo_…
        val form = passLogoForm().also { subscribe(it) }
        assertThat(form.state.value.hasChanges).isFalse()

        form.openRemoveBackground()
        form.applyRemoveBackground()
        assertThat(form.state.value.logo).isEqualTo("cut-1")
        assertThat(form.state.value.hasChanges).isTrue()

        form.undoRemoveBackground()
        assertThat(form.state.value.logo).isEqualTo(PASS_LOGO)
        assertThat(form.state.value.hasChanges).isFalse()
        assertThat(photos.stored).containsExactly(PASS_LOGO)

        form.removeLogo()
        assertThat(form.state.value.hasChanges).isTrue()
    }

    @Test
    fun aCutOfThePassesLogo_thenCreateDiscardOrASecondCut_keepsThePassesLogoFile() = runTest {
        for (then in listOf("create", "discard", "second cut")) {
            photos.stored.clear()
            photos.storedLogos.clear()
            val form = passLogoForm().also { subscribe(it) }
            form.openRemoveBackground()
            form.applyRemoveBackground()

            when (then) {
                "create" -> form.save()
                "discard" -> form.discard()
                else -> { form.openRemoveBackground(); form.applyRemoveBackground() }
            }

            assertWithMessage(then).that(photos.stored).contains(PASS_LOGO)
            if (then == "create") {
                assertThat(stores.stores.value.single { it.id == form.state.value.createdStoreId }.logo).isEqualTo("cut-1")
            }
        }
    }

    @Test
    fun discard_keepsThePassesLogo_andASecondNewStoreFormFromThePassStillHasIt() = runTest { // Back, Discard, Use <store>
        val first = passLogoForm().also { subscribe(it) }

        first.discard()

        assertThat(photos.stored).containsExactly(PASS_LOGO)
        val second = viewModel(SavedStateHandle(route = passRoute().copy(passLogo = PASS_LOGO))).also { subscribe(it) }
        assertThat(second.state.value.logo).isEqualTo(PASS_LOGO)
    }

    @Test
    fun aSweptPassLogo_opensTheFormWithNoLogo_andCreateSavesNone() = runTest { // the sweep took it after a day
        val form = viewModel(SavedStateHandle(route = passRoute().copy(passLogo = PASS_LOGO))).also { subscribe(it) }

        assertThat(form.state.value.logo).isNull()
        assertThat(form.state.value.hasChanges).isFalse()
        form.save()
        assertThat(stores.stores.value.single { it.id == form.state.value.createdStoreId }.logo).isNull()
    }

    @Test
    fun aFailedCreate_deletesItsCopy_andKeepsThePassesLogo_forTheNextTry() = runTest {
        val form = passLogoForm().also { subscribe(it) }
        stores.addFailure = IllegalStateException("insert failed")

        form.save()

        assertThat(form.state.value.saveFailed).isTrue()
        assertThat(form.state.value.logo).isEqualTo(PASS_LOGO)
        assertThat(photos.stored).containsExactly(PASS_LOGO)
        stores.addFailure = null
        form.save()
        assertThat(stores.stores.value.single { it.id == form.state.value.createdStoreId }.logo).isEqualTo("staged-2")
        assertThat(photos.stored).containsExactly(PASS_LOGO, "staged-2")
    }

    /** A new-store form after a pass whose logo is [PASS_LOGO], read as [pixels]. */
    private fun passLogoForm(passColor: String = "#8B4513", pixels: IntArray? = null): CustomStoreViewModel {
        holdThePassesLogo(pixels)
        return viewModel(SavedStateHandle(route = passRoute().copy(passColor = passColor, passLogo = PASS_LOGO)))
    }

    /** The pass's logo as the reader stored it: a file, read as LOGO_ON_WHITE, or with [pixels] for the contrast check. */
    private fun holdThePassesLogo(pixels: IntArray? = null) {
        photos.stored += PASS_LOGO
        photos.logos[PASS_LOGO] = LOGO_ON_WHITE
        photos.logoPixels[PASS_LOGO] = pixels ?: LOGO_ON_WHITE.pixels
    }

    /** Keeps [viewModel]'s state collected, so `state.value` follows it as the screen would see it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun TestScope.subscribe(viewModel: CustomStoreViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
    }

    /** Picks and crops a picture, read back as [picture]: the form then holds `logo-<n>`. */
    private fun holdALogoOnWhite(viewModel: CustomStoreViewModel, picture: LogoPicture? = LOGO_ON_WHITE) {
        val next = "logo-${photos.croppedLogos.size + 1}"
        picture?.let { photos.logos[next] = it; photos.logoPixels[next] = it.pixels }
        viewModel.onLogoPicked(picked)
        viewModel.confirmLogoCrop(square)
    }

    /** The activity's saved state, as a process death restores it. */
    private fun snapshotOf(handle: SavedStateHandle) = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })

    private fun editViewModel(storeId: String = custom.id) = viewModel(SavedStateHandle(route = CustomStore(storeId)))

    private fun viewModel(handle: SavedStateHandle = SavedStateHandle()) =
        CustomStoreViewModel(handle, stores, cards, photos, Clock.fixed(now, ZoneOffset.UTC), mainDispatcherRule.testDispatcher)

    private fun newForm() = viewModel(SavedStateHandle(route = CustomStore(manualEntry = true)))

    private companion object {
        const val BRAND = 0xFF336699.toInt()
        const val PASS_LOGO = "pass-logo-1"
        const val WHITE = 0xFFFFFFFF.toInt()
        const val NEAR_WHITE = 0xFFF5F5F5.toInt()

        /** The brand colour framed by white, with one near-white pixel, as on the logo screen's tests. */
        val LOGO_ON_WHITE = LogoPicture(3, 3, intArrayOf(WHITE, WHITE, WHITE, WHITE, BRAND, NEAR_WHITE, WHITE, WHITE, WHITE))
    }
}
