package app.bdaniel.loyscan.shortcuts

import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.cardId
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Which cards get a launcher shortcut (#23), in what order, and the text each shows. */
class CardShortcutsTest {

    @Test
    fun theRankedShortcuts_areTheUsedCards_mostUsesFirst_tiesByName() {
        // The issue's example: E, B, C, A, D with 5, 3, 3, 1 and 0 uses. B and C tie at 3 and go by name.
        val cards = listOf(
            card(1, "A", uses = 1),
            card(2, "C", uses = 3),
            card(3, "D", uses = 0),
            card(4, "E", uses = 5),
            card(5, "B", uses = 3),
        )

        assertThat(cards.toRankedShortcuts().map { it.shortLabel }).containsExactly("E", "B", "C", "A").inOrder()
    }

    @Test
    fun cardsNeverUsed_getNoShortcut() {
        assertThat(listOf(card(1, "D", uses = 0)).toRankedShortcuts()).isEmpty()
    }

    @Test
    fun aShortcut_carriesItsCardsId_brandColour_andStoreInitials() {
        val card = aLoyaltyCard(id = cardId(7), store = aStore(name = "Big Market", color = "#336699"), useCount = 1)

        val shortcut = card.toCardShortcut()

        assertThat(shortcut.cardId).isEqualTo(cardId(7))
        assertThat(shortcut.color).isEqualTo("#336699")
        assertThat(shortcut.initials).isEqualTo("BM")
    }

    @Test
    fun aLabelledCard_isShortlyItsLabel_andLongStoreThenLabel() {
        val shortcut = aLoyaltyCard(store = aStore(name = "Big Market"), label = "Family").toCardShortcut()

        assertThat(shortcut.shortLabel).isEqualTo("Family")
        assertThat(shortcut.longLabel).isEqualTo("Big Market, Family")
    }

    @Test
    fun anUnlabelledCard_isItsStoreName_shortAndLong() {
        val shortcut = aLoyaltyCard(store = aStore(name = "Big Market"), label = null).toCardShortcut()

        assertThat(shortcut.shortLabel).isEqualTo("Big Market")
        assertThat(shortcut.longLabel).isEqualTo("Big Market")
    }

    @Test
    fun aBlankLabel_countsAsNone() { // a shortcut can't have an empty label: Android refuses to build it
        val shortcut = aLoyaltyCard(store = aStore(name = "Big Market"), label = "  ").toCardShortcut()

        assertThat(shortcut.shortLabel).isEqualTo("Big Market")
        assertThat(shortcut.longLabel).isEqualTo("Big Market")
    }

    private fun card(n: Int, storeName: String, uses: Int) =
        aLoyaltyCard(id = cardId(n), store = aStore(id = "store-$n", name = storeName), useCount = uses)
}
