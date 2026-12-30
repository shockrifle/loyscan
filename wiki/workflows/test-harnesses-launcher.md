# Test harnesses: the launcher and the widget

How a test of what the app puts on the home screen is set up: launcher shortcuts, the Glance widget, its preview and
the launcher icon, and the traps met there. The table that picks a harness by layer is in [[tdd]] → Which test for
which layer; this page is its detail. Paths are under `app/src/test/java/app/bdaniel/loyscan/`.

## Launcher shortcuts as Android keeps them (`shortcuts/`, #23)

- The real `ShortcutManagerCardShortcutPublisher` on Robolectric's `ShortcutManager`, read back through
  `ShortcutManagerCompat.getDynamicShortcuts` (id, rank, labels, intent) and, for the icon's type, the platform
  `ShortcutInfo`'s hidden `getIcon()` by reflection (`Icon.TYPE_ADAPTIVE_BITMAP`).
- A pinned shortcut is `requestPinShortcut`. Robolectric 4.17 doesn't model a pinned shortcut's state: a disabled one
  keeps `isEnabled` and has no message, and an update drops its pinned flag, so a disable or an enable is read from
  the calls `RecordingShortcutManager` saw (`@Config(shadows = …)`, [[test-doubles]]), and what a launcher shows is
  checked on a device ([[launcher-shortcuts]], #344). A shortcut's icon is a bitmap checked pixel by pixel (`@GraphicsMode(NATIVE)`).
- Robolectric stores the ranks as passed, ties and gaps included. Android renumbers the menu from 0 after each publish, and
  on a tie the shortcut whose rank just changed goes first. So a test of an update reads the ranks back and expects the
  exact ones, not only the order ([[2026-12-29-pinned-update-reordered-the-menu]]).
- Above it, `FakeCardShortcutPublisher` stands in for Android in `CardShortcutUpdaterTest`; end to end,
  `AppShortcutsTest` reads Robolectric's manager after a `waitUntil` that idles the main looper itself
  (`ShadowLooper.idleMainLooper()`), where the updater collects.

## What starts the widget's updater (#319)

- `WidgetFollowsCardsTest`: `@UninstallModules(WidgetModule::class)`, with `@BindValue` for a `FakeCardWidgetRefresher`
  ([[test-doubles]]) and for the `@WidgetScope` scope. The app never cancels that scope, so the test binds its own and cancels
  it; otherwise the updater goes on reading a closed test database.
- `LoyScanApplicationTest`: Robolectric's application is a plain `Application`, and the test creates `LoyScanApplication` itself
  after placing a widget, since Robolectric's own would have started before it. Hilt looks for its component on
  `getApplicationContext()`, so the base context returns the new application.
- A widget placed for Glance needs an id bound in the shadow `AppWidgetManager` (`addInstalledProvider`,
  `bindAppWidgetIdIfAllowed`) and a receiver Glance knows. Glance fills its list of receivers from the installed providers once
  per JVM: any earlier test that opened the app with none installed leaves it empty, so a test relying on that passes alone
  and fails in the suite. The test has a receiver of its own, which adds itself on a widget event: a removal
  (`ACTION_APPWIDGET_DELETED`), since an update draws the widget and reads the cards, and Android drops an update with no
  ids. The receiver is a top-level class, because Glance goes by the canonical name.

## Glance widget content (`widget/`)

`runGlanceAppWidgetUnitTest { setContext(context); provideComposable { … } }` (`glance-appwidget-testing`): the
composable is asserted on the JVM without inflating RemoteViews — `onNode(hasText(…))`,
`onAllNodes(hasClickAction())`. The widget's own logic (which tiles, in what order, their colour) is a pure function
tested separately; the `GlanceAppWidget`/receiver glue is excluded from coverage ([[card-widget]], #11). What a node
draws is read from its emittable: an image's bitmap and `contentScale` (`EmittableImage`), a background through
`BackgroundModifier.Color`'s public `ColorProvider.getColor(context)` (Glance's `FixedColorProvider` is restricted to
the library), a box's `contentAlignment`. The bitmaps the widget draws are decoded by a tested class on real PNGs
(`@GraphicsMode(NATIVE)`, #181).

Examples: `widget/CardWidgetContentTest`, `widget/CardWidgetTilesTest`, `widget/WidgetPicturesTest` (logos, and since
#185 photos cut to the tile's shape).

## Glance widget layout on a home screen: a tile's real size (#216)

- `WidgetRender(context) { CardWidgetContent(…) }.show(layoutWidth, realWidth)` (test source,
  `widget/WidgetRender.kt`): the RemoteViews Glance makes for the layout a launcher picks
  (`GlanceRemoteViews.compose`), inflated into a host view measured at the widget's real width, so a launcher that
  shows a layout made for another width is a test case. Tiles are found by what TalkBack reads for them
  (`RenderedWidget.tiles`, bounds in dp, ±1px). The RemoteViews are applied inside an `AppWidgetHostView`, as on a
  home screen: only under one does the platform set the grid's collection adapter
  (`SetRemoteCollectionItemListAdapterAction`; under a plain `FrameLayout` it logs "setRemoteAdapter can only be used
  for AppWidgets" and leaves it `null`), so the real `GridView` lays out item views from the platform's own
  `RemoteCollectionItemsAdapter` (#265).
- Android 12+ only, checked by `WidgetRender` (the suite's default SDK, no pin): before it the items come from a
  `RemoteViewsService`.
- `RenderedWidget.savePng` draws the widget into `app/build/outputs/widget-renders/` for a person to look at; the
  images aren't compared, and they show sizes, not the look: Robolectric doesn't clip a view to its rounded outline,
  so the corners are square, and a change to colours or text passes as long as the sizes hold.

## A static RemoteViews layout (the widget picker's preview, #155)

`RemoteViews(packageName, R.layout.…).apply(context, AppWidgetHostView(context))`, measured and laid out at the size a
launcher shows it, as a launcher inflates it, so a view RemoteViews doesn't allow fails. Views by id, bounds in dp
(±1px); what it draws read as pixels from the host drawn into a bitmap, and compared with the widget drawn by
`WidgetRender` (`RenderedWidget.pixelAt`).

## Drawables, launcher icon (`res/drawable`, `res/mipmap-anydpi`)

- Robolectric with `@GraphicsMode(NATIVE)`: the drawable is drawn into a `Bitmap` and its pixels are checked (every
  opaque pixel inside the adaptive icon's 66dp safe circle; along rows across the front card, bars alternating with
  the card, and the bars' span wider across the heart's lobes than near its point but not empty there, so a
  rectangular barcode fails). The `<adaptive-icon>` layers are read with `context.adaptiveLayers`
  (`testing/AdaptiveIcons.kt`, over `resources.getXml`) (#75). The debug build's own icon (`ic_launcher_dev`) is a
  separate resource, so these tests still read the plum icon release ships, and check that it is plum (#322).
- **A committed rendering** (Play's store icon, `play/store-icon.png`) is a golden file: the test renders the layers
  afresh, writes that rendering to `app/build/`, and fails when the committed PNG differs by more than 2 per channel
  on any pixel; regenerating is copying the fresh file over it. A golden file only catches drift, since it was made by
  the same code, so the test also checks pixels worked out by hand from the drawable's coordinates (the crop and the
  scale). The file is a declared input of the test task (`app/build.gradle.kts`), so replacing it reruns the tests.
