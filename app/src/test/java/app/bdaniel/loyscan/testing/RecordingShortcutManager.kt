package app.bdaniel.loyscan.testing

import android.content.pm.ShortcutManager
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Resetter
import org.robolectric.shadows.ShadowShortcutManager

/**
 * Robolectric's `ShortcutManager` (#23), recording which pinned shortcuts were disabled, with what message, and enabled.
 * Robolectric 4.17 doesn't model either on the shortcut itself (checked 2026-12-20 in its bytecode): a disabled shortcut
 * keeps `isEnabled` and has no message, so a test reads the calls here. `@Config(shadows = [RecordingShortcutManager::class])`.
 */
@Implements(ShortcutManager::class)
class RecordingShortcutManager : ShadowShortcutManager() {

    @Implementation
    public override fun disableShortcuts(shortcutIds: List<String>, disabledMessage: CharSequence) {
        disabled += shortcutIds.map { it to disabledMessage.toString() }
        super.disableShortcuts(shortcutIds, disabledMessage)
    }

    @Implementation
    public override fun enableShortcuts(shortcutIds: List<String>) {
        enabled += shortcutIds
        super.enableShortcuts(shortcutIds)
    }

    companion object {
        /** Each disabled shortcut's id with its message, in order. */
        val disabled = mutableListOf<Pair<String, String>>()

        /** Each enabled shortcut's id, in order. */
        val enabled = mutableListOf<String>()

        @Resetter
        @JvmStatic
        fun resetRecording() {
            disabled.clear()
            enabled.clear()
            ShadowShortcutManager.reset()
        }
    }
}
