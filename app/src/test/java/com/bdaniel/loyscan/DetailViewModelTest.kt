package com.bdaniel.loyscan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import com.bdaniel.loyscan.domain.LoyaltyCard
import com.bdaniel.loyscan.testing.FakeCardPhotos
import com.bdaniel.loyscan.testing.FakeLoyaltyCardRepository
import com.bdaniel.loyscan.testing.MainDispatcherRule
import com.bdaniel.loyscan.testing.SOME_INSTANT
import com.bdaniel.loyscan.testing.aLoyaltyCard
import com.bdaniel.loyscan.testing.aStore
import com.bdaniel.loyscan.domain.BarcodeFormat
import com.bdaniel.loyscan.domain.CardUsage
import com.bdaniel.loyscan.domain.LastUse
import com.bdaniel.loyscan.testing.cardId
import com.bdaniel.loyscan.testing.keep
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Example of a ViewModel that reads its navigation route. `SavedStateHandle(route = ...)` is backed by a Bundle,
 * so this runs on Robolectric.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class DetailViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = FakeLoyaltyCardRepository(listOf(aLoyaltyCard(id = cardId(1))))

    private val photos = FakeCardPhotos()

    @Test
    fun card_isTheOneNamedByTheRoute() = runTest {
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(2), color = "#336699")), repository, photos)

        viewModel.card.test {
            assertThat(awaitItem()).isEqualTo(LoyaltyCard.EMPTY)

            val card = aLoyaltyCard(id = cardId(2))
            repository.cards.value += card
            assertThat(awaitItem()).isEqualTo(card)
        }
    }

    @Test
    fun aPhotoWhoseFileIsMissing_isLeftOffTheCard() = runTest { // #87: a cloud restore brings the row, not the file
        photos.stored += "front"
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(2), color = "#336699")), repository, photos)

        viewModel.card.test {
            assertThat(awaitItem()).isEqualTo(LoyaltyCard.EMPTY)
            repository.cards.value += aLoyaltyCard(id = cardId(2), frontPhotoPath = "front", backPhotoPath = "lost")
            val card = awaitItem()
            assertThat(card.frontPhotoPath).isEqualTo("front")
            assertThat(card.backPhotoPath).isNull()
        }
    }

    /** The card screen's ViewModel for [cardId] 2, as the app builds it: with the real [DetailViewModel.USE_DELAY]. */
    private fun openCard2(useCount: Int = 0, countUse: Boolean = true): DetailViewModel {
        repository.cards.value += aLoyaltyCard(id = cardId(2), useCount = useCount)
        return DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(2), color = "#336699", countUse = countUse)), repository, photos)
    }

    private val card2 get() = repository.cards.value.single { it.id == cardId(2) }

    @Test
    fun aUse_isCountedOnlyOnceTheScreenHasBeenResumedFor2s_onTheRoutedCardOnly() = runTest { // #292
        val viewModel = openCard2(useCount = 4)

        viewModel.onResumed()
        advanceTimeBy(1.9.seconds)
        runCurrent()
        assertThat(card2.useCount).isEqualTo(4)
        advanceTimeBy(0.1.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(5)
        assertThat(card2.lastUsedAt).isEqualTo(SOME_INSTANT)
        assertThat(repository.cards.value.single { it.id == cardId(1) }.useCount).isEqualTo(0)
    }

    @Test
    fun openingAlone_countsNoUse_untilTheScreenIsResumed() = runTest { // #292
        openCard2()

        advanceTimeBy(10.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
    }

    @Test
    fun pausedBefore2s_countsNothing_andTheReturnStartsAFresh2s() = runTest { // #292: Edit, Home, another app
        val viewModel = openCard2()

        viewModel.onResumed()
        advanceTimeBy(1.9.seconds)
        viewModel.onPaused()
        advanceTimeBy(10.seconds)
        runCurrent()
        assertThat(card2.useCount).isEqualTo(0)
        viewModel.onResumed()
        advanceTimeBy(1.9.seconds)
        runCurrent()
        assertThat(card2.useCount).isEqualTo(0)
        advanceTimeBy(0.1.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(1)
    }

    @Test
    fun closedBefore2s_countsNothing() = runTest { // #292: Back clears the ViewModel
        val store = ViewModelStore()
        val viewModel = store.keep { openCard2() }

        viewModel.onResumed()
        advanceTimeBy(1.9.seconds)
        store.clear()
        advanceTimeBy(10.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
    }

    @Test
    fun deletedBefore2s_countsNothing_whileTheDeleteRuns() = runTest { // #292: the screen stays resumed until it is gone
        val viewModel = openCard2()
        repository.deleteGate = CompletableDeferred()

        viewModel.onResumed()
        advanceTimeBy(1.seconds)
        viewModel.delete()
        viewModel.onResumed()
        advanceTimeBy(10.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
    }

    @Test
    fun aDeleteThatFails_before2s_letsTheOpeningCountAfterAFresh2s() = runTest { // #292, review of PR #305: the card stays
        val viewModel = openCard2()
        repository.deleteFailure = IllegalStateException("disk full")

        viewModel.onResumed()
        advanceTimeBy(1.seconds)
        viewModel.delete()
        runCurrent()
        assertThat(viewModel.deletion.value).isEqualTo(Deletion.FAILED)
        advanceTimeBy(1.9.seconds)
        runCurrent()
        assertThat(card2.useCount).isEqualTo(0)
        advanceTimeBy(0.1.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(1)
    }

    @Test
    fun aDeleteThatFails_whileTheScreenIsPaused_waitsForTheNextResume() = runTest { // #292
        val viewModel = openCard2()
        repository.deleteFailure = IllegalStateException("disk full")

        viewModel.onResumed()
        viewModel.onPaused()
        viewModel.delete()
        advanceTimeBy(10.seconds)
        runCurrent()
        assertThat(card2.useCount).isEqualTo(0)
        viewModel.onResumed()
        advanceTimeBy(2.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(1)
    }

    @Test
    fun aUseThatCantBeWritten_doesNotCrashTheScreen() = runTest { // #292, review of PR #305: as a failed delete (#49)
        val viewModel = openCard2()
        repository.recordUseFailure = IllegalStateException("disk full")

        viewModel.onResumed()
        advanceTimeBy(2.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
        assertThat(viewModel.deletion.value).isEqualTo(Deletion.NONE)
    }

    @Test
    fun aSecond2s_afterAPauseAndAReturn_countsNothingMore() = runTest { // #292: a rotation pauses and resumes too
        val viewModel = openCard2()

        viewModel.onResumed()
        advanceTimeBy(2.seconds)
        runCurrent()
        viewModel.onPaused()
        viewModel.onResumed()
        advanceTimeBy(10.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(1)
    }

    @Test
    fun aPauseWhileTheUseIsBeingWritten_doesNotCountItAgain() = runTest { // #292
        val viewModel = openCard2()
        repository.recordUseGate = CompletableDeferred()

        viewModel.onResumed()
        advanceTimeBy(2.seconds)
        runCurrent()
        viewModel.onPaused()
        viewModel.onResumed()
        advanceTimeBy(10.seconds)
        runCurrent()
        repository.recordUseGate?.complete(Unit)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(1)
    }

    @Test
    fun aCardJustAddedOrEdited_countsNoUse_howeverLongItIsResumed() = runTest {
        val viewModel = openCard2(countUse = false)

        viewModel.onResumed()
        advanceTimeBy(60.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
    }

    /** A card screen whose clock reads 12:00 on 2026-12-02 in Budapest (11:00Z), for its usage line (#292). */
    private fun usageOf(card: LoyaltyCard, cardLoadGate: CompletableDeferred<Unit>? = null): DetailViewModel {
        repository.cards.value += card
        repository.cardLoadGate = cardLoadGate
        return DetailViewModel(
            SavedStateHandle(route = Detail(cardId = card.id, color = "#336699")), repository, photos,
            clock = Clock.fixed(Instant.parse("2026-12-02T11:00:00Z"), ZoneOffset.UTC), zone = ZoneId.of("Europe/Budapest"),
        )
    }

    @Test
    fun usage_isNullBeforeTheCardHasLoaded_andOnceItIsGone() = runTest { // #292: no usage row then
        val gate = CompletableDeferred<Unit>()
        val viewModel = usageOf(aLoyaltyCard(id = cardId(2), useCount = 3), cardLoadGate = gate)

        viewModel.usage.test {
            assertThat(awaitItem()).isNull()
            gate.complete(Unit)
            assertThat(awaitItem()).isNotNull()
            repository.cards.value = emptyList()
            assertThat(awaitItem()).isNull()
        }
    }

    @Test
    fun usage_ofAnUnusedCard_hasNoWhen_andIsNotResettable() = runTest { // #292
        val viewModel = usageOf(aLoyaltyCard(id = cardId(2), useCount = 0, lastUsedAt = null))

        viewModel.usage.test {
            assertThat(expectMostRecentItem()).isEqualTo(Usage(useCount = 0, last = null, resettable = false))
        }
    }

    @Test
    fun usage_withUsesAndADate_saysWhenInThePhonesZone() = runTest { // #292: 22:59Z on Dec 1 is 23:59 that day in Budapest
        val viewModel = usageOf(aLoyaltyCard(id = cardId(2), useCount = 3, lastUsedAt = Instant.parse("2026-12-01T22:59:00Z")))

        viewModel.usage.test {
            assertThat(expectMostRecentItem()).isEqualTo(Usage(useCount = 3, last = LastUse.Yesterday, resettable = true))
        }
    }

    @Test
    fun usage_withUsesButNoDate_hasNoWhen() = runTest { // #292: an imported archive
        val viewModel = usageOf(aLoyaltyCard(id = cardId(2), useCount = 3, lastUsedAt = null))

        viewModel.usage.test {
            assertThat(expectMostRecentItem()).isEqualTo(Usage(useCount = 3, last = null, resettable = true))
        }
    }

    @Test
    fun usage_ofNoUsesWithAStrayDate_hasNoWhen_butIsResettable() = runTest { // #292: Reset clears the date
        val viewModel = usageOf(aLoyaltyCard(id = cardId(2), useCount = 0, lastUsedAt = Instant.parse("2026-12-01T22:59:00Z")))

        viewModel.usage.test {
            assertThat(expectMostRecentItem()).isEqualTo(Usage(useCount = 0, last = null, resettable = true))
        }
    }

    private val usedCard2 = aLoyaltyCard(id = cardId(2), useCount = 4, lastUsedAt = Instant.parse("2026-12-01T22:59:00Z"))

    @Test
    fun resetUsage_zeroesTheCard_andOffersUndoOfTheUsageBefore() = runTest { // #292
        val viewModel = usageOf(usedCard2)

        viewModel.resetUsage()
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
        assertThat(card2.lastUsedAt).isNull()
        assertThat(viewModel.undo.value!!.before).isEqualTo(CardUsage(4, Instant.parse("2026-12-01T22:59:00Z")))
    }

    @Test
    fun undoReset_putsBackTheUsageBefore_andEndsUndo() = runTest { // #292
        val viewModel = usageOf(usedCard2)
        viewModel.resetUsage()
        runCurrent()

        viewModel.undoReset(viewModel.undo.value!!)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(4)
        assertThat(card2.lastUsedAt).isEqualTo(Instant.parse("2026-12-01T22:59:00Z"))
        assertThat(viewModel.undo.value).isNull()
    }

    @Test
    fun aSecondReset_replacesTheUndo_andTheFirstOnesEndingLeavesIt() = runTest { // #292
        val viewModel = usageOf(usedCard2)
        viewModel.resetUsage()
        runCurrent()
        val first = viewModel.undo.value!!
        repository.cards.value = repository.cards.value.map { if (it.id == cardId(2)) it.copy(useCount = 2) else it }

        viewModel.resetUsage()
        runCurrent()
        viewModel.forgetUndo(first) // the first snackbar ends late

        assertThat(viewModel.undo.value!!.before).isEqualTo(CardUsage(2, null))
    }

    @Test
    fun theFirstSnackbarEnding_whileASecondResetIsWritten_leavesTheSecondItsUndo() = runTest { // review of PR #307
        val viewModel = usageOf(usedCard2)
        viewModel.resetUsage()
        runCurrent()
        val first = viewModel.undo.value!!
        repository.cards.value = repository.cards.value.map { if (it.id == cardId(2)) it.copy(useCount = 2) else it }
        val gate = CompletableDeferred<Unit>()
        repository.resetUsageGate = gate

        viewModel.resetUsage()
        runCurrent()
        viewModel.forgetUndo(first) // the first snackbar times out while the second reset is being written
        gate.complete(Unit)
        runCurrent()

        assertThat(viewModel.undo.value!!.before).isEqualTo(CardUsage(2, null))
    }

    @Test
    fun forgettingUndo_endsIt_andAnUndoOfAForgottenResetDoesNothing() = runTest { // #292: the snackbar ended
        val viewModel = usageOf(usedCard2)
        viewModel.resetUsage()
        runCurrent()
        val undo = viewModel.undo.value!!

        viewModel.forgetUndo(undo)
        viewModel.undoReset(undo)
        runCurrent()

        assertThat(viewModel.undo.value).isNull()
        assertThat(card2.useCount).isEqualTo(0)
    }

    @Test
    fun leavingTheScreen_forgetsUndo_evenOfAResetStillBeingWritten() = runTest { // #292
        val viewModel = usageOf(usedCard2)
        repository.resetUsageGate = CompletableDeferred()

        viewModel.resetUsage()
        runCurrent()
        viewModel.forgetUndo()
        repository.resetUsageGate!!.complete(Unit)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
        assertThat(viewModel.undo.value).isNull()
    }

    @Test
    fun aResetWhileTheUseIsPending_cancelsIt_forTheRestOfTheScreensLife() = runTest { // #292
        val viewModel = usageOf(usedCard2)

        viewModel.onResumed()
        advanceTimeBy(1.seconds)
        viewModel.resetUsage()
        viewModel.onPaused()
        viewModel.onResumed()
        advanceTimeBy(5.seconds)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
        assertThat(card2.lastUsedAt).isNull()
    }

    @Test
    fun aResetWhileTheUseIsBeingWritten_waitsForIt_soTheCardEndsUnused() = runTest { // #292, review of PR #306
        val viewModel = usageOf(usedCard2)
        repository.recordUseStartGate = CompletableDeferred()

        viewModel.onResumed()
        advanceTimeBy(2.seconds)
        runCurrent()
        viewModel.resetUsage()
        runCurrent()
        repository.recordUseStartGate!!.complete(Unit)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
        assertThat(card2.lastUsedAt).isNull()
        assertThat(viewModel.undo.value!!.before.useCount).isEqualTo(5)
    }

    @Test
    fun aResetDuringADeleteThatFails_stillLetsNoUseCount() = runTest { // #292: the failed delete gives the 2 s back otherwise
        val viewModel = usageOf(usedCard2)
        repository.deleteGate = CompletableDeferred()
        repository.deleteFailure = IllegalStateException("disk full")

        viewModel.onResumed()
        viewModel.delete()
        viewModel.resetUsage()
        runCurrent()
        repository.deleteGate!!.complete(Unit)
        advanceTimeBy(5.seconds)
        runCurrent()

        assertThat(viewModel.deletion.value).isEqualTo(Deletion.FAILED)
        assertThat(card2.useCount).isEqualTo(0)
    }

    @Test
    fun aResetThatFails_doesNotCrash_andOffersNoUndo() = runTest { // #292, as a failed delete (#49)
        val viewModel = usageOf(usedCard2)
        repository.resetUsageFailure = IllegalStateException("disk full")

        viewModel.resetUsage()
        runCurrent()

        assertThat(card2.useCount).isEqualTo(4)
        assertThat(viewModel.undo.value).isNull()
    }

    @Test
    fun anUndoThatFails_doesNotCrash() = runTest { // #292
        val viewModel = usageOf(usedCard2)
        viewModel.resetUsage()
        runCurrent()
        repository.restoreUsageFailure = IllegalStateException("disk full")

        viewModel.undoReset(viewModel.undo.value!!)
        runCurrent()

        assertThat(card2.useCount).isEqualTo(0)
        assertThat(viewModel.undo.value).isNull()
    }

    @Test
    fun card_staysEmpty_whileNoCardHasTheId() = runTest {
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(99), color = "#336699")), repository, photos)

        viewModel.card.test {
            assertThat(awaitItem()).isEqualTo(LoyaltyCard.EMPTY)
            repository.cards.value += aLoyaltyCard(id = cardId(2))
            expectNoEvents()
        }
    }

    @Test
    fun aCardDeletedElsewhere_isGone_andKeepsItsLastCard() = runTest { // #67: the band keeps its store
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(1), color = "#336699")), repository, photos)
        viewModel.card.test {
            viewModel.gone.test {
                assertThat(awaitItem()).isFalse()

                repository.cards.value = emptyList()

                assertThat(awaitItem()).isTrue()
            }
            assertThat(awaitItem().id).isEqualTo(cardId(1))
            expectNoEvents()
        }
    }

    @Test
    fun aCardThatIsNeverFound_isGone() = runTest { // #67: a stale route
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(99), color = "#336699")), repository, photos)

        viewModel.gone.test {
            assertThat(expectMostRecentItem()).isTrue()
        }
    }

    @Test
    fun beforeTheRepositoryAnswers_theCardIsNotGone() = runTest { // #67: no message before Room's first answer
        repository.cardLoadGate = CompletableDeferred()
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(99), color = "#336699")), repository, photos)

        viewModel.gone.test {
            assertThat(awaitItem()).isFalse()
            expectNoEvents()
        }
    }

    @Test
    fun whileItsOwnDeleteRuns_orOnceDone_theCardIsNotGone() = runTest { // #67: that screen goes back instead
        val gate = CompletableDeferred<Unit>()
        repository.deleteGate = gate
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(1), color = "#336699")), repository, photos)

        viewModel.gone.test {
            assertThat(awaitItem()).isFalse()
            viewModel.delete()
            // Room removes the row, and its query emits, before delete() returns; the fake removes it after the gate.
            repository.cards.value = emptyList()
            expectNoEvents()
            gate.complete(Unit)
            assertThat(viewModel.deletion.value).isEqualTo(Deletion.DELETED)
            expectNoEvents()
        }
    }

    @Test
    fun anOwnDeleteThatFailsAfterTheRowWentAway_isGone() = runTest { // review of #67: the card isn't there to retry
        val gate = CompletableDeferred<Unit>()
        repository.deleteGate = gate
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(1), color = "#336699")), repository, photos)

        viewModel.gone.test {
            assertThat(awaitItem()).isFalse()
            viewModel.delete()
            // Room's transaction removed the row; what follows it (the photo files) throws.
            repository.cards.value = emptyList()
            repository.deleteFailure = IllegalStateException("disk I/O error")
            gate.complete(Unit)

            assertThat(awaitItem()).isTrue()
            assertThat(viewModel.deletion.value).isEqualTo(Deletion.FAILED)
        }
    }

    @Test
    fun afterAFailedOwnDelete_theCardIsNotGone() = runTest { // #67
        repository.deleteFailure = IllegalStateException("disk I/O error")
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(1), color = "#336699")), repository, photos)

        viewModel.gone.test {
            assertThat(awaitItem()).isFalse()
            viewModel.delete()
            assertThat(viewModel.deletion.value).isEqualTo(Deletion.FAILED)
            expectNoEvents()
        }
    }

    @Test
    fun aStoreFormatChange_redrawsNeitherATypedCardNorAScannedOne() = runTest { // #53: a custom store's format is edited; #187
        val store = aStore(isCustom = true, defaultBarcodeFormat = BarcodeFormat.CODE_128)
        repository.cards.value = listOf(
            aLoyaltyCard(id = cardId(1), store = store, number = "4242"),
            aLoyaltyCard(id = cardId(2), store = store, number = "5901234123457", scannedFormat = BarcodeFormat.EAN_13),
        )
        val typed = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(1), color = "#336699", countUse = false)), repository, photos)
        val scanned = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(2), color = "#336699", countUse = false)), repository, photos)

        typed.card.test {
            assertThat(awaitItem().barcodeFormat).isEqualTo(BarcodeFormat.CODE_128)
            // What the Room repository emits once the store's row changes: every card with the edited store.
            val edited = store.copy(defaultBarcodeFormat = BarcodeFormat.QR_CODE)
            repository.cards.value = repository.cards.value.map { it.copy(store = edited) }
            assertThat(awaitItem().barcodeFormat).isEqualTo(BarcodeFormat.CODE_128) // the type it was saved in
        }
        scanned.card.test {
            assertThat(awaitItem().barcodeFormat).isEqualTo(BarcodeFormat.EAN_13)
        }
    }

    @Test
    fun delete_deletesTheRoutedCard_andSaysSo() = runTest {
        repository.cards.value += aLoyaltyCard(id = cardId(2))
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(2), color = "#336699")), repository, photos)

        assertThat(viewModel.deletion.value).isEqualTo(Deletion.NONE)

        viewModel.delete()

        assertThat(viewModel.deletion.value).isEqualTo(Deletion.DELETED)
        assertThat(repository.cards.value.map { it.id }).containsExactly(cardId(1))
    }

    @Test
    fun aDeleteStillRunningWhenTheCardCloses_isStillDone() = runTest { // #65: Back pressed during the delete
        val gate = CompletableDeferred<Unit>()
        repository.deleteGate = gate
        val owner = ViewModelStore()
        val viewModel = owner.keep {
            DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(1), color = "#336699")), repository, photos)
        }
        viewModel.delete()

        owner.clear()
        gate.complete(Unit)

        assertThat(repository.cards.value).isEmpty()
    }

    @Test
    fun delete_whileDeleting_orOnceDeleted_isIgnored() = runTest { // review of #8: a double tap deletes once
        val gate = CompletableDeferred<Unit>()
        repository.deleteGate = gate
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(1), color = "#336699")), repository, photos)

        viewModel.delete()
        assertThat(viewModel.deletion.value).isEqualTo(Deletion.DELETING)
        viewModel.delete()
        gate.complete(Unit)
        viewModel.delete()

        assertThat(viewModel.deletion.value).isEqualTo(Deletion.DELETED)
        assertThat(repository.deleteCalls).isEqualTo(1)
    }

    @Test
    fun dismissingAFailedDelete_forgetsTheFailure() = runTest { // review of #8
        repository.deleteFailure = IllegalStateException("disk I/O error")
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(1), color = "#336699")), repository, photos)
        viewModel.delete()

        viewModel.dismissDeletion()

        assertThat(viewModel.deletion.value).isEqualTo(Deletion.NONE)
    }

    @Test
    fun delete_thatFails_keepsTheCard_saysSo_andCanBeTriedAgain() = runTest { // the delete mustn't crash, as a save (#49)
        repository.deleteFailure = IllegalStateException("disk I/O error")
        val viewModel = DetailViewModel(SavedStateHandle(route = Detail(cardId = cardId(1), color = "#336699")), repository, photos)

        viewModel.delete()
        assertThat(viewModel.deletion.value).isEqualTo(Deletion.FAILED)
        assertThat(repository.cards.value).hasSize(1)

        repository.deleteFailure = null
        viewModel.delete()
        assertThat(viewModel.deletion.value).isEqualTo(Deletion.DELETED)
        assertThat(repository.cards.value).isEmpty()
    }
}
