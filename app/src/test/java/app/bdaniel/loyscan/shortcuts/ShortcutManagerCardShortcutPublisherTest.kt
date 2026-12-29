package app.bdaniel.loyscan.shortcuts

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.ACTION_OPEN_CARD
import app.bdaniel.loyscan.OpenCard
import app.bdaniel.loyscan.openCard
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import app.bdaniel.loyscan.testing.RecordingShortcutManager
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Launcher shortcuts as Android keeps them (#23), through Robolectric's `ShortcutManager`: what the publisher hands it
 * is read back through `ShortcutManagerCompat` and the platform's `ShortcutInfo`. Robolectric doesn't mark a pinned
 * shortcut disabled, so a disable or an enable is read from the calls [RecordingShortcutManager] saw.
 */
@RunWith(AndroidJUnit4::class)
@Config(shadows = [RecordingShortcutManager::class])
class ShortcutManagerCardShortcutPublisherTest {

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val manager get() = context.getSystemService(ShortcutManager::class.java)
    private val publisher = ShortcutManagerCardShortcutPublisher(context)

    @Before
    fun clearTheRecordedCalls() = RecordingShortcutManager.resetRecording()

    @Test
    fun theDynamicShortcuts_areTheCards_inRankOrder_withTheirText() {
        val published = publisher.setDynamic(listOf(shortcut("e", "Family", "Big Market, Family"), shortcut("b", "Corner")))

        assertThat(published).isTrue()
        val shortcuts = ShortcutManagerCompat.getDynamicShortcuts(context).sortedBy { it.rank }
        assertThat(shortcuts.map { it.id }).containsExactly("e", "b").inOrder()
        assertThat(shortcuts.map { it.rank }).containsExactly(0, 1).inOrder()
        assertThat(shortcuts[0].shortLabel.toString()).isEqualTo("Family")
        assertThat(shortcuts[0].longLabel.toString()).isEqualTo("Big Market, Family")
    }

    @Test
    fun aShortcutAndroidRefusesToBuild_isLeftOut_notTheOthers() { // an empty label: a store with no name and no label
        publisher.setDynamic(listOf(shortcut("e"), shortcut("x", short = ""), shortcut("b")))

        assertThat(ShortcutManagerCompat.getDynamicShortcuts(context).map { it.id }).containsExactly("e", "b")
    }

    @Test
    fun aNewSet_replacesTheLastOne() {
        publisher.setDynamic(listOf(shortcut("e"), shortcut("b")))

        publisher.setDynamic(listOf(shortcut("c")))

        assertThat(ShortcutManagerCompat.getDynamicShortcuts(context).map { it.id }).containsExactly("c")
    }

    @Test
    fun aShortcutsTap_opensItsCard_throughItsOwnAction() {
        publisher.setDynamic(listOf(shortcut("e", color = "#112233")))

        val intent = ShortcutManagerCompat.getDynamicShortcuts(context).single().intent

        assertThat(intent.action).isEqualTo(ACTION_OPEN_CARD)
        assertThat(intent.component?.className).isEqualTo(OpenCardShortcutActivity::class.java.name)
        assertThat(intent.openCard()).isEqualTo(OpenCard("e", "#112233"))
    }

    @Test
    fun aShortcutsIcon_isAnAdaptiveBitmap() {
        publisher.setDynamic(listOf(shortcut("e")))

        assertThat(manager.dynamicShortcuts.single().icon()?.type).isEqualTo(Icon.TYPE_ADAPTIVE_BITMAP)
    }

    @Test
    fun theLaunchersLimit_isAndroids() {
        shadowOf(manager).setMaxShortcutCountPerActivity(2)

        assertThat(publisher.maxCount()).isEqualTo(2)
    }

    @Test
    fun aPinnedShortcut_isListedAsEnabled() {
        pin(shortcut("p"))

        assertThat(publisher.pinned()).containsExactly("p", true)
    }

    @Test
    fun aPinnedShortcutDisabled_saysItsCardIsNoLongerAvailable() {
        pin(shortcut("p"))

        publisher.disable(listOf("p"))

        assertThat(RecordingShortcutManager.disabled).containsExactly("p" to "This card is no longer available.")
    }

    @Test
    fun aPinnedShortcutEnabled_reachesAndroid() {
        pin(shortcut("p"))
        publisher.disable(listOf("p"))

        publisher.enable(listOf(shortcut("p")))

        assertThat(RecordingShortcutManager.enabled).containsExactly("p")
    }

    @Test
    fun anUpdate_changesAShortcutsText() {
        publisher.setDynamic(listOf(shortcut("p", "Old")))

        val updated = publisher.update(listOf(shortcut("p", "New", "Big Market, New")))

        assertThat(updated).isTrue()
        val shortcut = ShortcutManagerCompat.getDynamicShortcuts(context).single()
        assertThat(shortcut.shortLabel.toString()).isEqualTo("New")
        assertThat(shortcut.longLabel.toString()).isEqualTo("Big Market, New")
    }

    @Test
    fun anUpdateOfSomeMenuShortcuts_keepsTheMenusOrder() { // #344: a pinned one took the place it had in the update's list
        publisher.setDynamic(listOf(shortcut("e"), shortcut("b"), shortcut("c", "Old")))

        publisher.update(listOf(shortcut("c", "New"), shortcut("e")))

        val shortcuts = ShortcutManagerCompat.getDynamicShortcuts(context)
        assertThat(shortcuts.associate { it.id to it.rank }).containsExactly("e", 0, "b", 1, "c", 2)
        assertThat(shortcuts.single { it.id == "c" }.shortLabel.toString()).isEqualTo("New")
    }

    /** Pins [shortcut] as a user would, dragging it to the home screen. */
    private fun pin(shortcut: CardShortcut) {
        val info = ShortcutInfoCompat.Builder(context, shortcut.cardId).setShortLabel(shortcut.shortLabel)
            .setIntent(app.bdaniel.loyscan.cardShortcutIntent(context, shortcut.cardId, shortcut.color)).build()
        ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }

    private fun shortcut(id: String, short: String = "Big Market", long: String = short, color: String = "#336699") =
        CardShortcut(cardId = id, color = color, initials = "BM", shortLabel = short, longLabel = long)

    /** The platform keeps a shortcut's icon behind a hidden getter; Robolectric's framework has it. */
    private fun ShortcutInfo.icon(): Icon? = ShortcutInfo::class.java.getMethod("getIcon").invoke(this) as Icon?
}
