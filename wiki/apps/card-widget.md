# Home-screen widget

A Glance app-widget that shows the user's cards as tiles; tapping one opens that card's [[card-detail]]
screen, even from a dead process (#11, 2026-11-04). A tile shows the card's front photo when the card says so
([[card-photos]], #185), else its store's logo ([[store-logo]], #181), else the store's initials on the brand colour. One
runtime surface alongside the [[android-app]] activity. Why it is built this way: [[2026-11-04-home-screen-widget]].

This page: what a tile shows, how the widget follows the cards, what a tap does. The rest:

- [[widget-tile-layout]] — columns, tile shape, corners and spacing, resizing, and what was seen on devices
- [[widget-pictures]] — how logos and front photos are decoded, sized and kept within the memory budget
- [[widget-preview]] — the preview in the launcher's widget picker

Code paths are under `app/src/main/java/app/bdaniel/loyscan/` unless written in full.

## What it shows

- `widget/CardWidgetTiles.kt` — the pure logic: `List<LoyaltyCard>.toWidgetTiles(sort)` sorts with the list's
  `sortedBy(sort)` ([[card-list]], #7) and maps each card to a `WidgetTile`. Its `photo` is set only while the card's
  "Show photo on widget" is on (`LoyaltyCard.showPhotoOnWidget`, separate from My cards' `showPhotoOnList`). Its `label`
  is the card's own, `null` when it has none: a tile never shows the store name, the same rule as My cards (#183).
  `storeName` is only for TalkBack: `WidgetTile.description()` is "store, label", or the store alone.
  `backgroundColor()` and `textColor()` reuse `ui/BrandColor.kt`: `toTileColor()`, a neutral grey for an empty or
  malformed brand colour, which a launcher shortcut's icon shares ([[launcher-shortcuts]]), and `contrastingTextColor()`.
- `widget/CardWidgetContent.kt` — the Glance composable. **An initials tile** has the store's initials over the label, like
  the list's plain tile. **A logo tile** shows the logo whole inside an 8dp margin (`WIDGET_LOGO_MARGIN`), drawn the
  way the user chose for the store (#240). **A photo tile** shows the photo filling the tile (`ContentScale.Crop`, no
  margin). A picture that is missing or can't be decoded falls back: photo, logo, initials.
- **The label over a picture** is white at the tile's bottom edge, on a scrim behind the label alone: a fade from clear
  at the top of the label's box to the My cards scrim colour (`PHOTO_LABEL_SCRIM`, black at 60%) at the tile's edge.
  Glance has no gradient brush, so it is a drawable, `res/drawable/widget_label_scrim.xml`. The owner chose it on
  devices on 2026-11-24, over two that were tried: straight on the brand colour the label was hard to read over a
  logo, and a solid band with a fade above it, as on My cards, covered too much of the logo. Photo tiles use the same
  fade, not My cards' band (the owner's choice, 2026-11-26).
- **With no cards** (#103) it shows "No cards yet" (`R.string.no_cards_yet`, My cards' empty-state title), at most two
  lines, and a tap anywhere opens LoyScan. The owner chose both (2026-12-03): the short line without My cards' hint, so
  it fits the narrowest widget, and a tap that opens the app, where a card is added.
- **The app lock leaves the widget as it is**: it still shows the cards on the home screen ([[app-lock]],
  [[2026-12-04-app-lock]]).

`widget/glance/CardWidget.kt` (`CardWidget : GlanceAppWidget`) ties it together: `provideGlance` reads the cards and the
sort through a Hilt `@EntryPoint` (`CardWidgetEntryPoint`, the same trick as `hiltImageLoader()`, [[architecture]] →
Composition / DI). The first tiles and pictures are read before `provideContent`, so a tile never draws its initials before
its logo or photo arrives.

## Staying in step with the cards

A Glance widget renders a snapshot and stops following a `Flow` once its session ends, so something must redraw it when
the data changes. `widget/CardWidgetUpdater.kt` observes the rendered tiles (`toWidgetTiles`) and refreshes the widget
when they change, and only then: an edit a tile doesn't show (a note, a number) doesn't redraw it.

- `ensureObserving()` is idempotent and called from both `MainActivity.onCreate` (a widget placed before the app
  launched) and `CardWidgetReceiver.onUpdate` (one placed, or shown after a restart, while the app runs), so a widget
  added mid-session is followed too. Not from `LoyScanApplication`: Android 16 can start it for a backup, while
  the database is copied ([[2026-12-30-restricted-backup-mode-stays]], #319).
- The widget may open the database during a restore: the restored one waits beside it until LoyScan's next start
  ([[2027-01-01-restore-beside-the-database-in-use]], #367). The widget shows the restored cards once LoyScan is opened.
- It observes nothing, and reads nothing from the database or the preferences, while no widget is placed: the common
  case, and every test that boots the app.
- It runs only while the app process is alive. That is enough, since cards change only through the running app.
- A failure to read the cards or redraw is logged, not thrown: the widget is optional and must not crash the app.
- The Glance calls it needs are behind `CardWidgetRefresher` (impl `glance.GlanceCardWidgetRefresher`), so the logic is
  tested with a fake.

**Checked on an Android 15 phone** (#102): a widget placed while the app ran drew the current cards at once, and adding
and deleting a card added and removed its tile (2026-11-05); giving a card a label, clearing it, and switching the
list's sort each redrew the tiles (2026-11-12). None needed the app reopened. On an Android 16 emulator (#319, 2026-12-30),
opening LoyScan after its process was killed and adding a card added its tile.

## Opening a card — an intent extra, not a URI deep link

The navigation graph has no `navDeepLink`s: every external launch is an intent that `MainActivity` reads and turns into
navigation (shares, [[add-card]], #77; a shared card's web link too, [[share-card]], #25), and the widget follows that
pattern. A launcher shortcut's tap takes the same path, handed on by a trampoline activity ([[launcher-shortcuts]], #23).

- `openCardIntent(context, cardId, color)` (`MainActivity.kt`) builds an explicit `Intent` to `MainActivity`
  with the card id and its store colour as extras and `FLAG_ACTIVITY_SINGLE_TOP`. `openAppIntent(context)`, the empty
  widget's tap, is the same with no extras, so it brings LoyScan forward as it is.
- `Intent.openCard()` reads them back, returning `null` for an intent without a card or one reopened from recents
  (`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`). The colour may be empty; the [[card-detail]] route tolerates it.
- `MainActivity` sends each `openCard()` into an `openCards` `Channel`: on a cold start in `onCreate`
  (`savedInstanceState == null`, the **dead-process** case) and on a warm tap through `addOnNewIntentListener`. A tap still
  waiting behind the app lock when the activity is recreated comes back from its saved state ([[app-lock]], #364).
  `MainActivity` is the only activity in its task (shares run in `ShareActivity` tasks of their own, which the tap never
  reaches, #189), so `SINGLE_TOP` makes a warm tap reach the running instance rather than stack a second one.
- `AppNavigation` collects the channel and calls `NavController.openCard(cardId, color)` (`Navigation.kt`), which opens
  the card **over the list, in place of whatever was open above it** (`popUpTo<CardList>()`), so Back returns to the
  list (#213) and a half-filled form is dropped. A tap for the card already on top does nothing: no second entry, no
  reload, no use counted. Any other tap counts a use once the card has stayed open 2 s, as from the list (#292,
  [[card-usage]]); the card it replaces is closed, so a use it hadn't counted yet isn't counted.

Until #213 the card was pushed over whatever was open, which kept a form but could show the wrong card
([[2026-11-24-widget-tap-reused-the-open-card]]).

**Checked on an Android 15 phone** (#102, 2026-11-05, before #213): each tile opened its own card, and a warm tap opened
it in the same task (`dumpsys`: one task, no second LoyScan). Taps since #213 and #189 were walked on an Android 14 device
([[2026-11-25-launcher-stacked-on-a-share-task]]).

## Manifest

`widget/glance/CardWidgetReceiver.kt` is a non-exported `<receiver>` in `AndroidManifest.xml`; its provider is
`res/xml/card_widget_info.xml` (resizable, home-screen only). Glance 1.2.0 draws in a WorkManager worker; the app
declares WorkManager 2.12.0 itself, since Glance's 2.7.1 lost a constructor under R8 and a release widget never
loaded ([[2026-12-18-release-widget-input-merger]]).

## Tests

The layout's, the pictures' and the preview's tests are on their own pages. Here:

- `widget/CardWidgetTilesTest` — which tiles, in what order, with what label, logo, photo and colours. Robolectric,
  because the colour parse goes through `android.graphics.Color`.
- `widget/CardWidgetContentTest` — what each kind of tile shows and its TalkBack description, with Glance's JVM unit test
  (`runGlanceAppWidgetUnitTest`, [[tdd]]). Its API can't see a node's size or the grid's columns, and matches a click by
  component, not by the intent's extras, so that a tile opens **its own** card is a device check. Images, padding and
  corners are read from the Glance modifiers (`MappedNode.emittable`; the internal `CornerRadiusModifier` by reflection).
- `widget/CardWidgetUpdaterTest` — when the widget is refreshed and when it isn't. `WidgetFollowsCardsTest` — a screen, a
  share or the widget's own update starts the following; `LoyScanApplicationTest` — the process alone doesn't.
  `RoomLoyaltyCardRepositoryTest.getAllWithStore_emitsAgain_whenItsStoresLogoIsSetOrRemoved` shows the real card flow
  emits for a logo (the `@Transaction` query observes the stores table).
- `OpenCardIntentTest`, `WidgetOpenCardDirectionsTest` and `WidgetTapOpensCardTest` — the intent, the back stack (a new
  entry over another card, the same entry for the card on top), and a cold and a warm tap end to end.

The `app.bdaniel.loyscan.widget.glance` package runs only on a real home screen, so it is excluded from the coverage
gate, and the logic it drives stays in `widget` ([[2026-10-09-coverage-gate-kover]]).

## Not checked on a device

How "No cards yet" reads in light and dark mode, with dynamic colour, at 110dp and in Hungarian; TalkBack's reading of a
tile; a large font scale, where a small tile's two lines can be cut. The layout's and the pictures' own gaps are on their
pages.
