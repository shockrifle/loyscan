package app.bdaniel.loyscan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import androidx.compose.runtime.snapshots.Snapshot
import app.bdaniel.loyscan.domain.CardSort
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.testing.FakeCardPhotos
import app.bdaniel.loyscan.testing.FakeLoyaltyCardRepository
import app.bdaniel.loyscan.testing.FakeUserPreferencesRepository
import app.bdaniel.loyscan.testing.MainDispatcherRule
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.cardId
import app.bdaniel.loyscan.testing.keep
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import timber.log.Timber
import java.io.IOException
import java.time.Instant

/** Example of a plain-JVM ViewModel test: fake repositories, Turbine on the exposed StateFlow. */
class CardListViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = FakeLoyaltyCardRepository()
    private val preferences = FakeUserPreferencesRepository()
    private val photos = FakeCardPhotos()

    private val apple = aLoyaltyCard(id = cardId(1), store = aStore(id = "apple", name = "Apple"), useCount = 1)
    private val berry = aLoyaltyCard(id = cardId(2), store = aStore(id = "berry", name = "Berry"), useCount = 5)
    private val cherry = aLoyaltyCard(id = cardId(3), store = aStore(id = "cherry", name = "Cherry"), label = "Apple pie", useCount = 3)

    private fun viewModel(savedStateHandle: SavedStateHandle = SavedStateHandle()) =
        CardListViewModel(repository, preferences, savedStateHandle, photos)

    @Test
    fun cards_followTheRepository() = runTest {
        repository.loadGate = CompletableDeferred()
        val viewModel = viewModel()

        viewModel.cards.test {
            assertThat(awaitItem()).isNull() // not loaded yet
            repository.loadGate!!.complete(Unit)
            assertThat(awaitItem()).isEmpty()

            val card = aLoyaltyCard()
            repository.cards.value = listOf(card)
            assertThat(awaitItem()).containsExactly(card)
        }
    }

    @Test
    fun cards_reflectAdditionsAndRemovals() = runTest {
        repository.cards.value = listOf(apple)
        val viewModel = viewModel()

        viewModel.cards.test {
            assertThat(awaitItem()).containsExactly(apple)
            repository.cards.value = listOf(apple, berry)
            assertThat(awaitItem()).containsExactly(apple, berry).inOrder()
            repository.cards.value = listOf(berry)
            assertThat(awaitItem()).containsExactly(berry)
        }
    }

    @Test
    fun cards_areInTheStoredSortOrder() = runTest {
        repository.cards.value = listOf(berry, cherry, apple)
        preferences.cardSort.value = CardSort.MOST_USED

        viewModel().cards.test {
            assertThat(awaitItem()).containsExactly(berry, cherry, apple).inOrder()
        }
    }

    @Test
    fun withNoSortChosen_cardsAreByName() = runTest {
        repository.cards.value = listOf(cherry, berry, apple)

        viewModel().cards.test {
            assertThat(awaitItem()).containsExactly(apple, berry, cherry).inOrder()
        }
    }

    @Test
    fun choosingASort_storesIt_andReordersTheCards() = runTest {
        repository.cards.value = listOf(apple, berry, cherry)
        val viewModel = viewModel()

        viewModel.cards.test {
            assertThat(awaitItem()).containsExactly(apple, berry, cherry).inOrder()

            viewModel.onSortChange(CardSort.MOST_USED)

            assertThat(awaitItem()).containsExactly(berry, cherry, apple).inOrder()
        }
        assertThat(preferences.cardSort.value).isEqualTo(CardSort.MOST_USED)
    }

    @Test
    fun aSortThatFailsToSave_leavesTheSortAsItWas() = runTest {
        preferences.setFailure = IOException("disk full")
        val viewModel = viewModel()

        viewModel.onSortChange(CardSort.MOST_USED)

        assertThat(preferences.cardSort.value).isEqualTo(CardSort.NAME)
    }

    @Test
    fun sort_isTheStoredOne() = runTest {
        preferences.cardSort.value = CardSort.RECENTLY_USED

        viewModel().sort.test {
            assertThat(expectMostRecentItem()).isEqualTo(CardSort.RECENTLY_USED)
        }
    }

    @Test
    fun aQuery_narrowsTheCards_keepingTheSortOrder() = runTest {
        repository.cards.value = listOf(apple, berry, cherry)
        preferences.cardSort.value = CardSort.MOST_USED
        val viewModel = viewModel()

        viewModel.cards.test {
            assertThat(awaitItem()).containsExactly(berry, cherry, apple).inOrder()

            viewModel.onQueryChange("apple")

            assertThat(awaitItem()).containsExactly(cherry, apple).inOrder()
        }
        assertThat(viewModel.query).isEqualTo("apple")
    }

    @Test
    fun theQuery_isComposeState_writtenAndReadBackAtOnce() { // #60
        val viewModel = viewModel()
        val writes = mutableListOf<Any>()
        val reads = mutableListOf<Any>()

        Snapshot.observe(writeObserver = { writes += it }) { viewModel.onQueryChange("berry") }
        val query = Snapshot.observe(readObserver = { reads += it }) { viewModel.query }

        // A text field reading the query recomposes on the write itself, with no flow collected in between.
        assertThat(query).isEqualTo("berry")
        assertThat(writes).isNotEmpty()
        assertThat(reads).isNotEmpty()
    }

    @Test
    fun theQuery_isRestoredAfterProcessDeath() = runTest {
        repository.cards.value = listOf(apple, berry, cherry)
        val first = SavedStateHandle()
        viewModel(first).onQueryChange("berry")

        val restored = viewModel(SavedStateHandle(first.keys().associateWith { first.get<Any>(it) }))

        assertThat(restored.query).isEqualTo("berry")
        restored.cards.test {
            assertThat(awaitItem()).containsExactly(berry)
        }
    }

    @Test
    fun deletingTheLastCard_clearsTheQuery() = runTest { // review of #7
        repository.cards.value = listOf(berry)
        val viewModel = viewModel()
        viewModel.onQueryChange("berry")

        viewModel.cards.test {
            assertThat(awaitItem()).containsExactly(berry)

            repository.cards.value = emptyList()

            // An old search would hide the empty state, and the next card added.
            assertThat(expectMostRecentItem()).isEmpty()
        }
        assertThat(viewModel.query).isEmpty()
    }

    @Test
    fun selecting_aCard_selectsIt_andSelectingItAgainDeselectsIt() = runTest { // #7: multi-select
        repository.cards.value = listOf(apple, berry, cherry)
        val viewModel = viewModel()

        viewModel.selection.test {
            assertThat(awaitItem()).isEmpty()

            viewModel.toggleSelection(apple.id)
            assertThat(awaitItem()).containsExactly(apple.id)
            viewModel.toggleSelection(cherry.id)
            assertThat(awaitItem()).containsExactly(apple.id, cherry.id)
            viewModel.toggleSelection(apple.id)
            assertThat(awaitItem()).containsExactly(cherry.id)
        }
    }

    @Test
    fun clearingTheSelection_selectsNothing() = runTest {
        repository.cards.value = listOf(apple, berry)
        val viewModel = viewModel()
        viewModel.toggleSelection(apple.id)
        viewModel.toggleSelection(berry.id)

        viewModel.clearSelection()

        viewModel.selection.test {
            assertThat(awaitItem()).isEmpty()
        }
    }

    @Test
    fun aSelectedCardDeletedElsewhere_leavesTheSelection() = runTest {
        repository.cards.value = listOf(apple, berry)
        val viewModel = viewModel()
        viewModel.toggleSelection(apple.id)
        viewModel.toggleSelection(berry.id)

        viewModel.selection.test {
            assertThat(awaitItem()).containsExactly(apple.id, berry.id)

            repository.cards.value = listOf(berry)

            assertThat(awaitItem()).containsExactly(berry.id)
        }
    }

    @Test
    fun changingTheQuery_clearsTheSelection() = runTest { // a card the search hides mustn't stay selected, nor be deleted
        repository.cards.value = listOf(apple, berry, cherry)
        val viewModel = viewModel()
        viewModel.toggleSelection(berry.id)

        viewModel.onQueryChange("apple")

        viewModel.selection.test {
            assertThat(awaitItem()).isEmpty()
        }
    }

    @Test
    fun theSelection_isRestoredAfterProcessDeath() = runTest {
        repository.cards.value = listOf(apple, berry, cherry)
        val first = SavedStateHandle()
        viewModel(first).toggleSelection(berry.id)

        val restored = viewModel(SavedStateHandle(first.keys().associateWith { first.get<Any>(it) }))

        restored.selection.test {
            assertThat(expectMostRecentItem()).containsExactly(berry.id)
        }
    }

    @Test
    fun deletingTheSelection_deletesThoseCardsInOneWrite_andEndsTheSelection() = runTest {
        repository.cards.value = listOf(apple, berry, cherry)
        val viewModel = viewModel()
        viewModel.toggleSelection(apple.id)
        viewModel.toggleSelection(cherry.id)

        viewModel.deleteSelection()

        assertThat(repository.cards.value).containsExactly(berry)
        assertThat(repository.deleteCalls).isEqualTo(1)
        assertThat(viewModel.deletion.value).isEqualTo(Deletion.NONE)
        viewModel.selection.test {
            assertThat(awaitItem()).isEmpty()
        }
    }

    @Test
    fun aSecondDeleteWhileTheFirstRuns_deletesOnce() = runTest { // a double tap on the dialog's Delete
        val gate = CompletableDeferred<Unit>()
        repository.deleteGate = gate
        repository.cards.value = listOf(apple, berry)
        val viewModel = viewModel()
        viewModel.toggleSelection(apple.id)

        viewModel.deleteSelection()
        assertThat(viewModel.deletion.value).isEqualTo(Deletion.DELETING)
        viewModel.deleteSelection()
        gate.complete(Unit)

        assertThat(repository.deleteCalls).isEqualTo(1)
        assertThat(repository.cards.value).containsExactly(berry)
    }

    @Test
    fun aDeleteStillRunningWhenTheListIsCleared_isStillDone() = runTest { // as on the card screen (#65)
        val gate = CompletableDeferred<Unit>()
        repository.deleteGate = gate
        repository.cards.value = listOf(apple, berry)
        val owner = ViewModelStore()
        val viewModel = owner.keep { viewModel() }
        viewModel.toggleSelection(apple.id)
        viewModel.deleteSelection()

        owner.clear()
        gate.complete(Unit)

        assertThat(repository.cards.value).containsExactly(berry)
    }

    @Test
    fun aFailedDelete_saysSo_keepsTheSelection_andCanBeTriedAgain() = runTest { // a failed write mustn't crash (#49)
        repository.deleteFailure = IllegalStateException("disk I/O error")
        repository.cards.value = listOf(apple, berry)
        val viewModel = viewModel()
        viewModel.toggleSelection(apple.id)

        viewModel.deleteSelection()

        assertThat(viewModel.deletion.value).isEqualTo(Deletion.FAILED)
        assertThat(repository.cards.value).containsExactly(apple, berry)
        viewModel.selection.test {
            assertThat(awaitItem()).containsExactly(apple.id)
        }

        repository.deleteFailure = null
        viewModel.deleteSelection()

        assertThat(repository.cards.value).containsExactly(berry)
        assertThat(viewModel.deletion.value).isEqualTo(Deletion.NONE)
    }

    // #292 slice 3: Reset usage for the selected cards, with Undo.
    private val usedA = Instant.parse("2026-12-01T10:00:00Z")
    private val usedB = Instant.parse("2026-11-20T08:30:00Z")
    private val usedC = Instant.parse("2026-12-05T18:00:00Z")
    private val four = aLoyaltyCard(id = cardId(11), store = aStore(id = "four", name = "Four"), useCount = 4, lastUsedAt = usedA)
    private val none = aLoyaltyCard(id = cardId(12), store = aStore(id = "none", name = "None"), useCount = 0, lastUsedAt = null)
    private val seven = aLoyaltyCard(id = cardId(13), store = aStore(id = "seven", name = "Seven"), useCount = 7, lastUsedAt = usedB)
    private val unselected = aLoyaltyCard(id = cardId(14), store = aStore(id = "five", name = "Five"), useCount = 5, lastUsedAt = usedC)

    private fun usages() = repository.cards.value.associate { it.id to (it.useCount to it.lastUsedAt) }

    /** A ViewModel with [selected] selected, its flows followed as the screen would. */
    private fun TestScope.selecting(vararg selected: LoyaltyCard, owner: ViewModelStore? = null): CardListViewModel {
        val viewModel = owner?.keep { viewModel() } ?: viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.selection.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.canResetUsage.collect {} }
        selected.forEach { viewModel.toggleSelection(it.id) }
        return viewModel
    }

    @Test
    fun canResetUsage_isOnlyWhenASelectedCardHasAUseOrADate() = runTest {
        val strayDate = aLoyaltyCard(id = cardId(15), store = aStore(id = "stray", name = "Stray"), useCount = 0, lastUsedAt = usedC)
        repository.cards.value = listOf(four, none, strayDate)
        val viewModel = selecting()
        assertThat(viewModel.canResetUsage.value).isFalse()

        viewModel.toggleSelection(none.id)
        assertThat(viewModel.canResetUsage.value).isFalse()
        viewModel.toggleSelection(strayDate.id)
        assertThat(viewModel.canResetUsage.value).isTrue()
        viewModel.clearSelection()
        viewModel.toggleSelection(four.id)
        assertThat(viewModel.canResetUsage.value).isTrue()
    }

    @Test
    fun resettingUsage_zeroesTheSelectedCards_endsTheSelection_andOffersUndo() = runTest {
        repository.cards.value = listOf(four, none, seven, unselected)
        val viewModel = selecting(four, none, seven)

        viewModel.resetSelectionUsage()

        assertThat(usages()).containsExactly(
            four.id, 0 to null, none.id, 0 to null, seven.id, 0 to null, unselected.id, 5 to usedC,
        )
        assertThat(viewModel.selection.value).isEmpty()
        assertThat(viewModel.undo.value!!.count).isEqualTo(3)
    }

    @Test
    fun undoReset_putsBackEachCardsOwnUsage_andTheSelectionStaysEnded() = runTest {
        repository.cards.value = listOf(four, none, seven, unselected)
        val viewModel = selecting(four, none, seven)
        viewModel.resetSelectionUsage()

        viewModel.undoReset(viewModel.undo.value!!)

        assertThat(usages()).containsExactly(
            four.id, 4 to usedA, none.id, 0 to null, seven.id, 7 to usedB, unselected.id, 5 to usedC,
        )
        assertThat(viewModel.undo.value).isNull()
        assertThat(viewModel.selection.value).isEmpty()
    }

    @Test
    fun aSelectedCardDeletedElsewhere_isNotCounted_andWithNoneLeftThereIsNoUndo() = runTest { // plan critic
        repository.cards.value = listOf(four, seven)
        val viewModel = selecting(four, seven)
        repository.cards.value = listOf(four)

        viewModel.resetSelectionUsage()

        assertThat(viewModel.undo.value!!.count).isEqualTo(1)

        viewModel.forgetUndo()
        repository.cards.value = listOf(four.copy(useCount = 2), seven)
        viewModel.toggleSelection(four.id)
        repository.cards.value = listOf(seven)
        viewModel.resetSelectionUsage()

        assertThat(viewModel.undo.value).isNull()
    }

    @Test
    fun aFailedReset_changesNothing_isLogged_offersNoUndo_andKeepsTheSelection() = runTest { // a failed write mustn't crash (#49)
        val logged = mutableListOf<String>()
        val tree = object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                logged += message
            }
        }
        Timber.plant(tree)
        try {
            repository.resetUsageFailure = IllegalStateException("disk I/O error")
            repository.cards.value = listOf(four, seven)
            val viewModel = selecting(four, seven)

            viewModel.resetSelectionUsage()

            assertThat(usages()).containsExactly(four.id, 4 to usedA, seven.id, 7 to usedB)
            assertThat(logged.single()).contains("disk I/O error")
            assertThat(viewModel.undo.value).isNull()
            assertThat(viewModel.selection.value).containsExactly(four.id, seven.id)

            repository.resetUsageFailure = null
            viewModel.resetSelectionUsage()

            assertThat(usages()).containsExactly(four.id, 0 to null, seven.id, 0 to null)
        } finally {
            Timber.uproot(tree)
        }
    }

    @Test
    fun aSecondResetWhileTheFirstIsBeingWritten_isIgnored_soUndoPutsBackTheOriginals() = runTest { // a double tap
        val gate = CompletableDeferred<Unit>()
        repository.resetUsageGate = gate
        repository.cards.value = listOf(four, seven)
        val viewModel = selecting(four, seven)

        viewModel.resetSelectionUsage()
        viewModel.resetSelectionUsage()
        gate.complete(Unit)
        viewModel.undoReset(viewModel.undo.value!!)

        assertThat(usages()).containsExactly(four.id, 4 to usedA, seven.id, 7 to usedB)
    }

    @Test
    fun aResetStillRunningWhenTheListIsCleared_isStillDone() = runTest { // as a delete is (#65)
        val gate = CompletableDeferred<Unit>()
        repository.resetUsageGate = gate
        repository.cards.value = listOf(four, seven)
        val owner = ViewModelStore()
        val viewModel = selecting(four, owner = owner)
        viewModel.resetSelectionUsage()

        owner.clear()
        gate.complete(Unit)

        assertThat(usages()).containsExactly(four.id, 0 to null, seven.id, 7 to usedB)
    }

    @Test
    fun anotherReset_replacesTheUndo_andTheFirstOnesEndingLeavesIt() = runTest {
        repository.cards.value = listOf(four, seven)
        val viewModel = selecting(four)
        viewModel.resetSelectionUsage()
        val first = viewModel.undo.value!!

        viewModel.toggleSelection(seven.id)
        viewModel.resetSelectionUsage()
        val second = viewModel.undo.value!!
        viewModel.forgetUndo(first)
        viewModel.undoReset(first)

        assertThat(second).isNotSameInstanceAs(first)
        assertThat(viewModel.undo.value).isSameInstanceAs(second)
        assertThat(usages()).containsExactly(four.id, 0 to null, seven.id, 0 to null)
        viewModel.undoReset(second)
        assertThat(usages()).containsExactly(four.id, 0 to null, seven.id, 7 to usedB)
    }

    @Test
    fun theFirstSnackbarEnding_whileASecondResetIsWritten_leavesTheSecondItsUndo() = runTest { // review of PR #307
        repository.cards.value = listOf(four, seven)
        val viewModel = selecting(four)
        viewModel.resetSelectionUsage()
        val first = viewModel.undo.value!!
        val gate = CompletableDeferred<Unit>()
        repository.resetUsageGate = gate

        viewModel.toggleSelection(seven.id)
        viewModel.resetSelectionUsage()
        viewModel.forgetUndo(first) // the first snackbar times out while the second reset is being written
        gate.complete(Unit)

        viewModel.undoReset(viewModel.undo.value!!)
        assertThat(usages()).containsExactly(four.id, 0 to null, seven.id, 7 to usedB)
    }

    @Test
    fun forgettingUndo_endsIt_andAnUndoOfAForgottenResetDoesNothing() = runTest { // the snackbar ended
        repository.cards.value = listOf(four)
        val viewModel = selecting(four)
        viewModel.resetSelectionUsage()
        val offered = viewModel.undo.value!!

        viewModel.forgetUndo(offered)
        viewModel.undoReset(offered)

        assertThat(viewModel.undo.value).isNull()
        assertThat(usages()).containsExactly(four.id, 0 to null)
    }

    @Test
    fun leavingTheList_forgetsUndo_evenOfAResetStillBeingWritten() = runTest {
        val gate = CompletableDeferred<Unit>()
        repository.resetUsageGate = gate
        repository.cards.value = listOf(four)
        val viewModel = selecting(four)
        viewModel.resetSelectionUsage()

        viewModel.forgetUndo()
        gate.complete(Unit)

        assertThat(usages()).containsExactly(four.id, 0 to null)
        assertThat(viewModel.undo.value).isNull()
    }

    @Test
    fun aFailedUndo_isLogged_andDoesNotCrash() = runTest {
        repository.restoreUsageFailure = IllegalStateException("disk I/O error")
        repository.cards.value = listOf(four)
        val viewModel = selecting(four)
        viewModel.resetSelectionUsage()

        viewModel.undoReset(viewModel.undo.value!!)

        assertThat(viewModel.undo.value).isNull()
        assertThat(usages()).containsExactly(four.id, 0 to null)
    }

    @Test
    fun aFrontPhotoWhoseFileIsMissing_isLeftOffTheTile() = runTest { // #89: a cloud restore brings the row, not the file
        photos.stored += "front"
        repository.cards.value = listOf(apple.copy(frontPhotoPath = "front"), berry.copy(frontPhotoPath = "lost"))

        viewModel().cards.test {
            assertThat(awaitItem()!!.map { it.frontPhotoPath }).containsExactly("front", null).inOrder()
        }
    }

    @Test
    fun aStoresLogo_isLookedUpOnce_forAllItsCards() = runTest { // #151 review: not one file check per card
        photos.stored += "logo"
        val store = aStore(id = "shop", logo = "logo")
        repository.cards.value = (1..3).map { aLoyaltyCard(id = cardId(it), store = store) }

        viewModel().cards.test {
            assertThat(awaitItem()!!.map { it.store.logo }).containsExactly("logo", "logo", "logo")
        }

        assertThat(photos.existsCalls.count { it == "logo" }).isEqualTo(1)
    }

    @Test
    fun aStoresLogoWhoseFileIsMissing_isLeftOffItsTiles() = runTest { // #151
        repository.cards.value = listOf(apple.copy(store = apple.store.copy(logo = "lost")))

        viewModel().cards.test {
            assertThat(awaitItem()!!.single().store.logo).isNull()
        }
    }

    @Test
    fun dismissingAFailedDelete_forgetsTheFailure() = runTest {
        repository.deleteFailure = IllegalStateException("disk I/O error")
        repository.cards.value = listOf(apple)
        val viewModel = viewModel()
        viewModel.toggleSelection(apple.id)
        viewModel.deleteSelection()

        viewModel.dismissDeletion()

        assertThat(viewModel.deletion.value).isEqualTo(Deletion.NONE)
    }
}
