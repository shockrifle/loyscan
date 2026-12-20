package app.bdaniel.loyscan.shortcuts

import app.bdaniel.loyscan.data.repository.LoyaltyCardRepository
import app.bdaniel.loyscan.di.ComputationDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the launcher shortcuts in step with the cards (#23): the most-used cards' shortcuts in the long-press menu, and
 * the ones the user pinned to the home screen up to date, disabled once their card is deleted and enabled again if it
 * comes back. [observe] runs while a LoyScan activity is started, where every change to the cards is made; what was
 * last published is remembered across runs, so a change made between them is published on the next start, and nothing
 * is published twice. A refused publish (Android's rate limit) is tried again on the next change, or the next start. A failure is logged,
 * not thrown: the shortcuts are an extra, and must not crash the app.
 */
@Singleton
class CardShortcutUpdater @Inject constructor(
    private val cards: LoyaltyCardRepository,
    private val publisher: CardShortcutPublisher,
    @ComputationDispatcher private val dispatcher: CoroutineDispatcher,
) {
    /** Every card's shortcut, by id, and the used ones best first: all a sync reads, so an equal one needs none. */
    private data class Shortcuts(val ranked: List<CardShortcut>, val byId: Map<String, CardShortcut>)

    private val mutex = Mutex()

    /** The long-press menu's shortcuts as last set; `null` before the first. */
    private var lastDynamic: List<CardShortcut>? = null

    /** Each pinned shortcut as last published. */
    private val lastPinned = mutableMapOf<String, CardShortcut>()

    /** Follows the cards until cancelled. */
    suspend fun observe() {
        cards.getAllWithStore()
            .map { cards -> Shortcuts(cards.toRankedShortcuts(), cards.associate { it.id to it.toCardShortcut() }) }
            .distinctUntilChanged()
            .catch { Timber.e(it, "Launcher shortcuts stopped following the cards") }
            .collect { shortcuts -> withContext(dispatcher) { mutex.withLock { sync(shortcuts) } } }
    }

    private fun sync(shortcuts: Shortcuts) {
        try {
            val pinned = publisher.pinned()
            // A card back (e.g. imported) has its pinned shortcut enabled first: Android refuses to change a disabled one.
            val back = pinned.filter { (id, enabled) -> !enabled && id in shortcuts.byId }.keys
            if (back.isNotEmpty()) {
                publisher.enable(back.map(shortcuts.byId::getValue))
                back.forEach(lastPinned::remove)
            }

            val dynamic = shortcuts.ranked.take(minOf(MAX_CARD_SHORTCUTS, publisher.maxCount()))
            if (dynamic != lastDynamic && publisher.setDynamic(dynamic)) {
                lastDynamic = dynamic
                // Android updates a pinned shortcut of the same card with it.
                dynamic.filter { it.cardId in pinned }.forEach { lastPinned[it.cardId] = it }
            }

            val stale = pinned.keys.mapNotNull { id -> shortcuts.byId[id]?.takeIf { it != lastPinned[id] } }
            if (stale.isNotEmpty() && publisher.update(stale)) stale.forEach { lastPinned[it.cardId] = it }

            val gone = pinned.filter { (id, enabled) -> enabled && id !in shortcuts.byId }.keys.toList()
            if (gone.isNotEmpty()) {
                publisher.disable(gone)
                gone.forEach(lastPinned::remove)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Couldn't publish the launcher shortcuts")
        }
    }
}
