package app.bdaniel.loyscan.shortcuts

import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.testing.FakeCardShortcutPublisher
import app.bdaniel.loyscan.testing.FakeLoyaltyCardRepository
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.cardId
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** The launcher shortcuts follow the cards (#23): what is published, when, and what is left alone. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardShortcutUpdaterTest {

    private val publisher = FakeCardShortcutPublisher()

    @Test
    fun theUsedCards_arePublished_mostUsedFirst_atMostThree() = runTest {
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 1), card(2, "C", 3), card(3, "D", 0), card(4, "E", 5), card(5, "B", 3)))

        observe(cards)

        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("E", "B", "C").inOrder()
    }

    @Test
    fun fewerArePublished_whenTheLauncherAllowsFewer() = runTest {
        publisher.maxCount = 2
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 3), card(2, "B", 2), card(3, "C", 1)))

        observe(cards)

        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("A", "B").inOrder()
    }

    @Test
    fun noUsedCard_publishesNoShortcut() = runTest {
        observe(FakeLoyaltyCardRepository(listOf(card(1, "D", 0))))

        assertThat(publisher.dynamic).isEmpty()
    }

    @Test
    fun aCountedUseThatReorders_publishesTheNewOrder() = runTest {
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2), card(2, "B", 1)))
        observe(cards)

        cards.cards.value = listOf(card(1, "A", 2), card(2, "B", 3))
        runCurrent()

        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("B", "A").inOrder()
    }

    @Test
    fun aDeletedCard_leavesTheShortcuts() = runTest {
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2), card(2, "B", 1)))
        observe(cards)

        cards.cards.value = listOf(card(2, "B", 1))
        runCurrent()

        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("B")
    }

    @Test
    fun aRenamedCard_orAStoreColourChange_isPublishedAgain() = runTest {
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2)))
        observe(cards)

        cards.cards.value = listOf(card(1, "A", 2).copy(label = "Family"))
        runCurrent()
        assertThat(publisher.dynamic.single().shortLabel).isEqualTo("Family")

        cards.cards.value = listOf(card(1, "A", 2, color = "#aa0000").copy(label = "Family"))
        runCurrent()
        assertThat(publisher.dynamic.single().color).isEqualTo("#aa0000")
    }

    @Test
    fun aResetUsage_dropsTheCard_andItsUndo_bringsItBack() = runTest {
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2), card(2, "B", 1)))
        observe(cards)

        cards.cards.value = listOf(card(1, "A", 0), card(2, "B", 1))
        runCurrent()
        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("B")

        cards.cards.value = listOf(card(1, "A", 2), card(2, "B", 1))
        runCurrent()
        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("A", "B").inOrder()
    }

    @Test
    fun cardsAddedByAnImport_publishTheNewTopThree() = runTest { // an import only adds cards
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 1)))
        observe(cards)

        cards.cards.value = listOf(card(1, "A", 1), card(2, "B", 9), card(3, "C", 5), card(4, "D", 3))
        runCurrent()

        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("B", "C", "D").inOrder()
    }

    @Test
    fun anEditTheShortcutsDontShow_publishesNothing() = runTest { // a note, a number
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2)))
        observe(cards)
        publisher.publishes.clear()

        cards.cards.value = listOf(card(1, "A", 2).copy(note = "Gold tier", number = "999"))
        runCurrent()

        assertThat(publisher.publishes).isEmpty()
    }

    @Test
    fun aUseThatLeavesTheTopThreeAsTheyWere_publishesNothing() = runTest {
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 9), card(2, "B", 8), card(3, "C", 7), card(4, "D", 1)))
        observe(cards)
        publisher.publishes.clear()

        cards.cards.value = listOf(card(1, "A", 10), card(2, "B", 8), card(3, "C", 7), card(4, "D", 2))
        runCurrent()

        assertThat(publisher.publishes).isEmpty()
    }

    @Test
    fun aPinnedCardOutsideTheTopThree_isUpdatedWhenEdited() = runTest {
        val pinned = card(4, "D", 0)
        publisher.pin(pinned.toCardShortcut())
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 3), pinned))
        observe(cards)

        cards.cards.value = listOf(card(1, "A", 3), pinned.copy(label = "Family"))
        runCurrent()

        assertThat(publisher.pinnedShortcuts.getValue(cardId(4)).shortcut.shortLabel).isEqualTo("Family")
        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("A")
    }

    @Test
    fun aPinnedCardDeleted_isDisabled() = runTest {
        val pinned = card(4, "D", 2)
        publisher.pin(pinned.toCardShortcut())
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 3), pinned))
        observe(cards)

        cards.cards.value = listOf(card(1, "A", 3))
        runCurrent()

        assertThat(publisher.pinnedShortcuts.getValue(cardId(4)).enabled).isFalse()
        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("A")
    }

    @Test
    fun aDisabledPinnedCardThatIsBack_isEnabled_andUpToDate() = runTest { // e.g. imported from a backup
        val pinned = card(4, "D", 2)
        publisher.pin(pinned.toCardShortcut())
        val cards = FakeLoyaltyCardRepository(listOf(pinned))
        observe(cards)
        cards.cards.value = emptyList()
        runCurrent()

        cards.cards.value = listOf(pinned.copy(label = "Family"))
        runCurrent()

        val back = publisher.pinnedShortcuts.getValue(cardId(4))
        assertThat(back.enabled).isTrue()
        assertThat(back.shortcut.shortLabel).isEqualTo("Family")
        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("Family")
    }

    @Test
    fun aRefusedPublish_isRetriedOnTheNextChange() = runTest { // Android's rate limit
        publisher.refusing = true
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2)))
        observe(cards)
        assertThat(publisher.dynamic).isEmpty()

        publisher.refusing = false
        cards.cards.value = listOf(card(1, "A", 2), card(2, "B", 0))
        runCurrent()

        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("A")
    }

    @Test
    fun aRefusedPublish_isRetriedOnTheNextStart_withNothingChanged() = runTest { // review of PR #345
        publisher.refusing = true
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2)))
        val updater = CardShortcutUpdater(cards, publisher, UnconfinedTestDispatcher(testScheduler))
        backgroundScope.launch { updater.observe() }.also { runCurrent() }.cancel()
        assertThat(publisher.dynamic).isEmpty()

        publisher.refusing = false
        backgroundScope.launch { updater.observe() }
        runCurrent()

        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("A")
    }

    @Test
    fun aPublisherThatThrows_isLogged_andTheCardsAreStillFollowed() = runTest {
        publisher.failure = IllegalStateException("boom")
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2)))
        observe(cards)

        publisher.failure = null
        cards.cards.value = listOf(card(1, "A", 2), card(2, "B", 1))
        runCurrent()

        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("A", "B").inOrder()
    }

    @Test
    fun aChangeMadeWhileNotObserving_isPublishedOnTheNextStart() = runTest { // the activity stopped, then started again
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2)))
        val updater = CardShortcutUpdater(cards, publisher, UnconfinedTestDispatcher(testScheduler))
        val first = backgroundScope.launch { updater.observe() }
        runCurrent()
        first.cancel()

        cards.cards.value = listOf(card(1, "A", 2), card(2, "B", 5))
        backgroundScope.launch { updater.observe() }
        runCurrent()

        assertThat(publisher.dynamic.map { it.shortLabel }).containsExactly("B", "A").inOrder()
    }

    @Test
    fun aSecondStartWithNothingChanged_publishesNothing() = runTest {
        val cards = FakeLoyaltyCardRepository(listOf(card(1, "A", 2)))
        val updater = CardShortcutUpdater(cards, publisher, UnconfinedTestDispatcher(testScheduler))
        backgroundScope.launch { updater.observe() }.also { runCurrent() }.cancel()
        publisher.publishes.clear()

        backgroundScope.launch { updater.observe() }
        runCurrent()

        assertThat(publisher.publishes).isEmpty()
    }

    private fun TestScope.observe(cards: FakeLoyaltyCardRepository) {
        val updater = CardShortcutUpdater(cards, publisher, UnconfinedTestDispatcher(testScheduler))
        backgroundScope.launch { updater.observe() }
        runCurrent()
    }

    private fun card(n: Int, storeName: String, uses: Int, color: String = "#336699"): LoyaltyCard =
        aLoyaltyCard(id = cardId(n), store = aStore(id = "store-$n", name = storeName, color = color), useCount = uses)
}
