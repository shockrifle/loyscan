# Updating a pinned shortcut reordered the long-press menu

**Fixed in:** #344 · **Date:** 2026-12-29 · **Area:** [[launcher-shortcuts]]

## Symptom
Found by #344's device check (Android 16 emulator, Pixel Launcher). With the menu Lidl Plus, Decathlon, Auchan, the
first and the last were pinned to the home screen from it and LoyScan was opened again: the menu then showed Auchan
above Decathlon, which had more uses. It stayed so until the menu's cards changed or LoyScan's process restarted. Every
shortcut still opened its own card.

## Root cause
The first sync after a pin sends the newly pinned cards to `CardShortcutPublisher.update()`
(`CardShortcutUpdater.sync`), here two of the menu's three. `ShortcutManagerCardShortcutPublisher` built an update's
shortcuts as it builds the menu's, with each one's place **in that list** as its rank. Android keeps one shortcut per id,
pinned and in the menu at once, so the update overwrote the menu's ranks: Auchan went from 2 to 1, level with Decathlon.
Android then renumbers the menu from 0, and on a tie the shortcut whose rank just changed goes first
(`ShortcutPackage.adjustRanks`, Android 16 source), which left Auchan at 1 and Decathlon at 2.

`FakeCardShortcutPublisher` keeps the menu's order on an update, as the interface promises, so the updater's tests
couldn't see it; the publisher's own update test had one shortcut, whose rank is 0 either way.

## Fix
`update()` reads the ranks Android has and passes each shortcut its own. Leaving the rank out isn't possible:
`ShortcutInfoCompat` always sets one. Test:
`ShortcutManagerCardShortcutPublisherTest.anUpdateOfSomeMenuShortcuts_keepsTheMenusOrder`. The same steps on the emulator
with the fixed build kept ranks 0, 1, 2 and the menu's order.

## Lessons
- A fake that keeps the interface's promise hides a real class that breaks it: test the promise on the real one too, with
  more than one item when order matters.
- To repeat this on a device, pin a card that hasn't been pinned since the process started, then reopen LoyScan without
  killing it: a card already published as pinned sends no update, and after a restart the whole menu is set again.
