package app.bdaniel.loyscan.shortcuts

import android.content.Context
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.bdaniel.loyscan.R
import app.bdaniel.loyscan.cardShortcutIntent
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import javax.inject.Inject

/** [CardShortcutPublisher] over Android's `ShortcutManager`, through `ShortcutManagerCompat` (#23). */
class ShortcutManagerCardShortcutPublisher @Inject constructor(
    @ApplicationContext private val context: Context,
) : CardShortcutPublisher {

    override fun maxCount(): Int = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)

    override fun pinned(): Map<String, Boolean> =
        ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            .associate { it.id to it.isEnabled }

    override fun setDynamic(shortcuts: List<CardShortcut>): Boolean =
        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts.toInfos())

    override fun update(shortcuts: List<CardShortcut>): Boolean =
        ShortcutManagerCompat.updateShortcuts(context, shortcuts.toInfos())

    override fun enable(shortcuts: List<CardShortcut>) = ShortcutManagerCompat.enableShortcuts(context, shortcuts.toInfos())

    override fun disable(cardIds: List<String>) =
        ShortcutManagerCompat.disableShortcuts(context, cardIds, context.getString(R.string.card_gone))

    /** The shortcuts as Android takes them, ranked in their order; one that can't be built is left out, not the rest. */
    private fun List<CardShortcut>.toInfos(): List<ShortcutInfoCompat> {
        val density = context.resources.displayMetrics.density
        return mapIndexedNotNull { rank, shortcut ->
            try {
                ShortcutInfoCompat.Builder(context, shortcut.cardId)
                    .setShortLabel(shortcut.shortLabel)
                    .setLongLabel(shortcut.longLabel)
                    .setIcon(IconCompat.createWithAdaptiveBitmap(cardShortcutBitmap(shortcut, density)))
                    .setIntent(cardShortcutIntent(context, shortcut.cardId, shortcut.color))
                    .setRank(rank)
                    .build()
            } catch (e: IllegalArgumentException) {
                Timber.e(e, "Couldn't make a launcher shortcut")
                null
            }
        }
    }
}
