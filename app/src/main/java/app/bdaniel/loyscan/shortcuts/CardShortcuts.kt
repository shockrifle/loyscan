package app.bdaniel.loyscan.shortcuts

import app.bdaniel.loyscan.domain.CardSort
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.cardFullName
import app.bdaniel.loyscan.domain.sortedBy

/**
 * One card as a launcher shortcut shows it (#23): [shortLabel] in the long-press menu, [longLabel] where the launcher has
 * room, and an icon drawn from the store's brand [color] and [initials]. A tap opens [cardId].
 */
data class CardShortcut(
    val cardId: String,
    val color: String,
    val initials: String,
    val shortLabel: String,
    val longLabel: String,
)

/** The most card shortcuts published (#23), fewer when the launcher allows fewer. */
const val MAX_CARD_SHORTCUTS = 3

/** The card as a shortcut: its own label, else its store's name; long, "store, label" as the widget reads a tile. */
fun LoyaltyCard.toCardShortcut(): CardShortcut {
    // Android refuses a shortcut with an empty label, so a blank one counts as none.
    val label = label?.takeIf { it.isNotBlank() }
    return CardShortcut(
        cardId = id,
        color = store.color,
        initials = store.initials,
        shortLabel = label ?: store.name,
        longLabel = cardFullName(store.name, label),
    )
}

/**
 * The cards that earn a shortcut, best first (#23): those used at least once, most uses first, ties by name as My
 * cards' Most used sort breaks them. All of them: the caller takes as many as the launcher allows.
 */
fun List<LoyaltyCard>.toRankedShortcuts(): List<CardShortcut> =
    filter { it.useCount > 0 }.sortedBy(CardSort.MOST_USED).map { it.toCardShortcut() }
