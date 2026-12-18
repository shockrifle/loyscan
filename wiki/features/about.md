# About

The About screen shows the app's name, its version, and a note that LoyScan is not affiliated with or endorsed by the
retailers whose cards it stores, and that their names and marks belong to their owners. The app shows retailers' names
and brand colours to say whose card a card is, so the note is required before the first release
([[2026-11-12-no-bundled-store-logos]]). Issue [#150](https://github.com/shockrifle/loyscan/issues/150). The Play
listing's own note is #75.

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `SettingsScreen.kt`: the "About" row on [[settings]], → `SettingsDirections.toAbout` → `navigate(About)` while Settings is
  current (`settingsDirections` in `app/src/main/java/app/bdaniel/loyscan/Navigation.kt`). Until #19 (2026-12-03) it was
  an Info (i) button in the card list's top bar.
- `AboutScreen.kt`: the screen; route `About`, `AboutDirections.toBack` → `navigateUp()` while About is current
  (`About` and `aboutDirections` in `app/src/main/java/app/bdaniel/loyscan/Navigation.kt`); registered in `AppNavigation`
  (`app/src/main/java/app/bdaniel/loyscan/MainActivity.kt`).

## Behavior

- A Back arrow and the title "About", then "LoyScan" (`app_name`, not translated), "Version <versionName>"
  (`BuildConfig.VERSION_NAME`: `loyscan.versionName` in `gradle.properties`, [[2026-11-17-release-versioning]]; `X.Y.Z-debug` in the
  debug build, [[2026-12-18-debug-installs-beside-release]]), and the note. The version is a parameter defaulting to
  the build's, so a screen test passes its own.
- The page scrolls, so at a large font scale on a short phone the whole note can still be read.
- Static: no ViewModel, no state. Like every screen except the card, it stays portrait on a phone
  ([[2026-10-28-portrait-on-phones]]).
- Texts are string resources in English and Hungarian (`about`, `about_version`, `about_not_affiliated`;
  [[add-a-string]]). Hungarian note: "A LoyScan nem áll kapcsolatban az általa tárolt kártyák kereskedőivel, és azok nem
  támogatják az alkalmazást. A nevük és a védjegyeik a tulajdonosaikat illetik." The owner chose this wording on
  2026-11-17.
- **The entry is a row on [[settings]].** On 2026-11-17 the owner put it beside the then no-op Settings gear on
  [[card-list]], keeping the gear for a settings screen later; when #19 built that screen (2026-12-03), the owner moved
  About into it.

## Tests

- `AboutScreenTest`: the name, version and note are shown; Back calls `toBack`; nothing clips at 2× font on a 320dp
  screen; at 2× font on a 240dp-tall screen the note scrolls fully into view; in Hungarian every text is translated.
- `SettingsScreenTest.about_opensAbout`; `CardListScreenTest.theTopBar_hasNoAboutButton_aboutIsInSettings`.
- `SettingsDirectionsTest`: About opens over Settings and Back returns to it; a second tap on the row opens one About
  screen (#69).
- End to end: `AppNavigationTest.about_opensFromSettings_saysLoyScanIsNotAffiliated_andBackReturnsToSettings_thenTheList`.
