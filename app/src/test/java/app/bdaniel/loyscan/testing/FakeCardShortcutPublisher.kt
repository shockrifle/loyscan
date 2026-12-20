package app.bdaniel.loyscan.testing

import app.bdaniel.loyscan.shortcuts.CardShortcut
import app.bdaniel.loyscan.shortcuts.CardShortcutPublisher

/**
 * A fake of Android's launcher shortcuts (#23), with the edges the updater meets: a new dynamic set replaces the last and
 * updates a pinned shortcut of the same card, as Android does; a disabled shortcut leaves the dynamic set, and setting or
 * updating one throws until it is enabled, as Android's does; [refusing] makes a publish return `false`, as Android's rate
 * limit does, changing nothing; [failure] makes every call throw. [publishes] lists every call that changes something.
 */
class FakeCardShortcutPublisher(var maxCount: Int = 15) : CardShortcutPublisher {

    /** A shortcut pinned to the home screen: as last published, and whether it is enabled. */
    data class Pinned(val shortcut: CardShortcut, val enabled: Boolean = true)

    /** The long-press menu's card shortcuts, in rank order. */
    var dynamic: List<CardShortcut> = emptyList()
        private set

    /** The pinned shortcuts, by card id. */
    val pinnedShortcuts = mutableMapOf<String, Pinned>()

    /** Each call that changes something, by name ("setDynamic", "update", "enable", "disable"), in order. */
    val publishes = mutableListOf<String>()

    var refusing = false
    var failure: Exception? = null

    /** The user pins [shortcut] to the home screen. */
    fun pin(shortcut: CardShortcut) {
        pinnedShortcuts[shortcut.cardId] = Pinned(shortcut)
    }

    override fun maxCount(): Int = maxCount.also { failure?.let { throw it } }

    override fun pinned(): Map<String, Boolean> {
        failure?.let { throw it }
        return pinnedShortcuts.mapValues { it.value.enabled }
    }

    override fun setDynamic(shortcuts: List<CardShortcut>): Boolean {
        publishes += "setDynamic"
        failure?.let { throw it }
        if (refusing) return false
        shortcuts.forEach(::requireEnabled)
        dynamic = shortcuts
        shortcuts.forEach { shortcut -> pinnedShortcuts.computeIfPresent(shortcut.cardId) { _, p -> p.copy(shortcut = shortcut) } }
        return true
    }

    override fun update(shortcuts: List<CardShortcut>): Boolean {
        publishes += "update"
        failure?.let { throw it }
        if (refusing) return false
        shortcuts.forEach(::requireEnabled)
        val byId = shortcuts.associateBy { it.cardId }
        dynamic = dynamic.map { byId[it.cardId] ?: it }
        shortcuts.forEach { shortcut -> pinnedShortcuts.computeIfPresent(shortcut.cardId) { _, p -> p.copy(shortcut = shortcut) } }
        return true
    }

    override fun enable(shortcuts: List<CardShortcut>) {
        publishes += "enable"
        failure?.let { throw it }
        shortcuts.forEach { shortcut -> pinnedShortcuts.computeIfPresent(shortcut.cardId) { _, p -> p.copy(enabled = true) } }
    }

    override fun disable(cardIds: List<String>) {
        publishes += "disable"
        failure?.let { throw it }
        dynamic = dynamic.filterNot { it.cardId in cardIds }
        cardIds.forEach { id -> pinnedShortcuts.computeIfPresent(id) { _, p -> p.copy(enabled = false) } }
    }

    private fun requireEnabled(shortcut: CardShortcut) =
        require(pinnedShortcuts[shortcut.cardId]?.enabled != false) { "Shortcut ${shortcut.cardId} is disabled" }
}
