package app.bdaniel.loyscan.shortcuts

/**
 * Android's launcher shortcuts (#23), as LoyScan's card shortcuts use them: the seam [CardShortcutUpdater] is tested
 * through, with a fake; [ShortcutManagerCardShortcutPublisher] is the real one.
 */
interface CardShortcutPublisher {

    /** How many shortcuts the launcher allows the app. */
    fun maxCount(): Int

    /** The shortcuts the user pinned to the home screen, by card id, each `true` while enabled. */
    fun pinned(): Map<String, Boolean>

    /** Makes [shortcuts] the long-press menu's card shortcuts, in rank order; `false` when Android refused (rate limit). */
    fun setDynamic(shortcuts: List<CardShortcut>): Boolean

    /** Updates the text and icon of those of [shortcuts] Android has, not their order; `false` when it refused (rate limit). */
    fun update(shortcuts: List<CardShortcut>): Boolean

    /** Enables the pinned [shortcuts] again: their cards are back. */
    fun enable(shortcuts: List<CardShortcut>)

    /** Disables the pinned shortcuts [cardIds], saying their card is no longer available. */
    fun disable(cardIds: List<String>)
}
