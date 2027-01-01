# Architecture

LoyScan is one Gradle module (`:app`) with a simple **unidirectional, Flow-based layering**:
Room (SQLite) → DAO → Repository (maps to domain) → `@HiltViewModel` (`stateIn`) → Compose screen
(`collectAsState`). Navigation is type-safe Navigation Compose with serializable route objects and
per-screen **Directions** objects. Hilt is the only DI mechanism; KSP runs both the Hilt and Room
annotation processors. Everything runs inside one `SharedTransitionLayout` so screens can share elements.

All paths below are under `app/src/main/java/app/bdaniel/loyscan/` unless written in full.

## Layers

| Layer | Package / files | Responsibility | Rules |
|---|---|---|---|
| **Persistence** | `data/local/db/` — `AppDatabase`, `entity/*Entity`, `dao/*Dao` | Room tables, queries returning `Flow` | Entities never leave `data/`. A card's store is loaded with `@Relation` (see `LoyaltyCardWithStore`). `Converters` maps lists, rules and `Instant`s to columns. |
| **Mapping** | `data/mapper/LoyaltyCardMapper.kt` | `LoyaltyCardWithStore.toDomainModel()`, `StoreEntity.toDomainModel()`; `LoyaltyCard.toEntity()` | Extension functions: DB → domain for reads, domain → entity for writes. |
| **Repository** | `data/repository/` — `LoyaltyCardRepository`, `StoreRepository` and `UserPreferencesRepository` (interfaces) + `RoomLoyaltyCardRepository` / `RoomStoreRepository` / `DataStoreUserPreferencesRepository` (`@Singleton` impls; preferences: [[2026-10-28-datastore-for-user-preferences]]) | Exposes `Flow<domain>` | ViewModels depend on the **interface**, so tests pass a fake (see Testing seams). Reads return domain models. |
| **Domain** | `domain/` — `LoyaltyCard`, `Store`, `BarcodeFormat`; `domain/cardnumber/` — card-number rule engine ([[2026-10-09-card-number-rule-engine]]) | Plain data classes with an `EMPTY` sentinel; pure-Kotlin logic. Barcode content and display number are derived on read (`LoyaltyCard`), never stored ([[2026-10-12-data-model-v2]]); the barcode format is stored per card since #187 ([[2026-11-20-barcode-type-per-card]]) | No Android/Room imports — unit-tested on the JVM. |
| **Presentation state** | root package — one `*ViewModel` per screen, e.g. `CardListViewModel`, `DetailViewModel` (`ScannerViewModel` holds UI state only, no repository) | `@HiltViewModel`; turn repository Flows into `StateFlow` via `stateIn(viewModelScope, WhileSubscribed(5_000), initial)` | Route args read with `savedStateHandle.toRoute<Route>()`. A text field's text is a `MutableState` in the ViewModel, written through to the saved state ([[2026-12-19-text-field-state-in-the-viewmodel]]). |
| **UI** | root package — one `*Screen` per destination, e.g. `CardListScreen`, `DetailScreen`; `ui/` — theme and the shared design values ([[design-system]]: `Spacing`, shapes, `CardShape`), icons, `hiltImageLoader()`; `ui/barcode/` — ZXing encoding and barcode drawing ([[zxing-core]]); `ui/scanner/` — camera, permission and zxing-cpp decoding for `ScannerScreen` ([[zxing-cpp]]) | Composables; the two that share the card's element, `CardListScreen` and `DetailScreen`, are extensions on `SharedTransitionScope` | Screens receive a `*Directions` object, never a `NavController`. Texts come from string resources (`stringResource`, `pluralStringResource`), English by default and Hungarian in `values-hu` ([[add-a-string]], #72), on every screen; `StringResourcesTest` checks each default string has a Hungarian one. |
| **Navigation** | `Navigation.kt`, `MainActivity.kt` (`AppNavigation`) | `@Serializable` routes + `NavController.*Directions(entry)` factories | See [[2025-12-09-type-safe-navigation-directions]]. |
| **DI** | `di/*Module.kt`, one module per concern (all in `SingletonComponent` but the app lock's `AuthenticatorModule`, in `ActivityComponent`); the widget's logos and photos in `widget/glance/WidgetPicturesModule.kt` | `@Module @InstallIn(SingletonComponent)` providers; `@Binds` repository interface → Room / DataStore impl | Implementations use `@Inject constructor`. |

A backup archive (#19) is read and written by `Backup` (`data/backup/`, `RoomBackup`): it reads every row in one
transaction (`StoreDao.all`, `LoyaltyCardDao.all`) and imports in one through `AppDatabase.withTransaction`, with the
photo files through `CardPhotos` ([[2026-12-03-card-backup-archive]]).

Android's own backup (#24) runs `LoyScanBackupAgent` (`data/backup/`), mostly without the app's `Application` (Android 16+ can
start it too), so the agent uses no Hilt, Room or DataStore: it reads the database and the settings file itself
([[google-backup]]). A database it restores waits beside the one in use until `DatabaseModule` next opens the database
(`RestoredDatabase`, #367). For the same reason nothing that opens the database starts in `LoyScanApplication`
([[2026-12-30-restricted-backup-mode-stays]]).

Beside the app's own screens: `lock/` is the app lock's gate around the whole navigation ([[app-lock]]), `shortcuts/` the
launcher shortcuts ([[launcher-shortcuts]]), and `widget/` the home-screen widget ([[card-widget]]).

### Rules for writes

- A new write goes on the repository interface in domain terms, with a domain → entity mapper (`LoyaltyCard.toEntity()`,
  `Store.toEntity()`). A write that must land with another is one `@Transaction` DAO method: saving a card with the new
  store it is for (`LoyaltyCardDao.insertWithStore`, #349).
- An edit writes only the columns it changes, through Room's partial `@Update(entity = …)` with `LoyaltyCardEdit`, so usage
  and creation time are never overwritten from a stale copy ([[edit-card]]). Usage has writes of its own, which leave
  `updatedAt` alone: a use isn't an edit (#292).
- A write that drops a photo or logo deletes its file after the row's transaction. The DAO's `…Returning…` methods return
  the names to delete ([[card-photos]], [[2026-11-03-card-photos-as-private-files]], [[2026-11-13-user-supplied-store-logos]]).
- Editing or deleting a custom store has `AND isCustom = 1` in its SQL, so a catalogue row is never touched; the store's
  cards go by `ON DELETE CASCADE` ([[edit-store]]).
- Time comes from an injected `java.time.Clock` (`di/ClockModule.kt`), so tests pass `Clock.fixed(…)`. The clock is UTC;
  what a screen says in calendar days (the card's "last today", #292) uses the phone's `ZoneId`, provided beside it.

`StoreDao.getById` has no production caller. It stays as the single-row query example below, and tests read a store
back with it.

### Composition / DI

- `LoyScanApplication` is `@HiltAndroidApp` (`app/src/main/java/app/bdaniel/loyscan/LoyScanApplication.kt`); `MainActivity` is `@AndroidEntryPoint`.
- `DatabaseModule` provides the singleton `AppDatabase` (file `loyscan.db`) and unscoped DAO providers
  (`di/DatabaseModule.kt`). Two `RoomDatabase.Callback`s run on every open through the raw database:
  `CatalogueDatabaseCallback` writes the catalogue rows ([[store-catalogue]]), and `CardPhotoSweepCallback` deletes old
  photo files no card names ([[card-photos]]). `DatabaseModuleTest` checks a new database holds only the catalogue. The
  builder gets `AppDatabase.MIGRATIONS` (Room adds the `@Database` `autoMigrations` itself) and no destructive fallback;
  schemas from v2 on are frozen ([[2026-11-05-room-schema-frozen-from-v2]], [[database-schema-changes]]).
- `PreferencesModule` provides the singleton preferences `DataStore` (file `datastore/user_preferences.preferences_pb`,
  pinned by `PreferencesModuleTest`) behind `UserPreferencesRepository` ([[2026-10-28-datastore-for-user-preferences]]).
- `CardPhotosModule` provides `FileCardPhotos` over `files/card_photos/`, bound as `CardPhotos` ([[card-photos]]).
- `ImageLoaderModule` provides a singleton Coil `ImageLoader`. Composables can't `@Inject`, so it is reached
  through a Hilt `@EntryPoint` wrapped in the `hiltImageLoader()` composable (`app/src/main/java/app/bdaniel/loyscan/ui/ImageLoader.kt`).
  See [[2025-12-12-singleton-image-loader]] and [[coil-image-loading]].
- ViewModels are obtained with `hiltViewModel()` as a default parameter of each screen.
- `DispatchersModule` provides `Dispatchers.Default` as the `@ComputationDispatcher` `CoroutineDispatcher`, for work
  that keeps the CPU busy (cutting a logo's background, #252; drawing the launcher shortcuts' icons, #23): a test passes its
  test dispatcher, so the work runs at once.

### Testing seams

Everything a JVM test can't run or control (Android's pickers and prompts, the camera, time, dispatchers) is a parameter or an
injected interface with a fake: [[testing-seams]].

### Build tooling

Version catalog `gradle/libs.versions.toml`; KSP (not kapt) for Hilt + Room ([[2025-12-08-ksp-instead-of-kapt]]);
Room schemas exported to `app/schemas/` (`app/build.gradle.kts`, `ksp { room.schemaLocation }`); Java/JVM target 21; minSdk 29,
targetSdk 36, compileSdk 37. Kover gates line coverage ([[2026-10-09-coverage-gate-kover]]). See [[android-app]] and
[[build-and-run]].

## Worked example: tap a card → see its details

This traces one feature through every layer. **Use it as the template for new features.** Each layer starts with
its test: write it, watch it fail, then write the code ([[tdd]], [[2026-10-12-tdd-and-coverage]]). The tests named
here exist; read them next to the code.

1. **Data at rest.** Rows live in `stores` and `loyalty_cards` (FK `storeId` → `stores.id`, `ON DELETE CASCADE`,
   indexed; string ids): `LoyaltyCardEntity` in
   `app/src/main/java/app/bdaniel/loyscan/data/local/db/entity/LoyaltyCardEntity.kt`. Lists, rules and timestamps go
   through `data/local/db/Converters.kt` ([[2026-10-12-data-model-v2]]). Catalogue stores are written from
   `app/src/main/assets/catalogue/stores.json` on every open ([[store-catalogue]]); cards come only from the
   add-card flow ([[add-card]]).
   *Test first:* `CatalogueDatabaseCallbackTest`: the rows land and read back as expected.
2. **DAO query.** *Test first:* `LoyaltyCardDaoTest` inserts a store and a card with every field set to a
   non-default value, then expects the same row back with its store (`getByIdWithStore_storesEveryCardField`);
   `StoreDaoTest.getById_storesEveryField` does the same for a store. A missing id emits `null`
   (`…_unknownId_emitsNull`).
   Then the code: `LoyaltyCardDao.getAllWithStore()` / `getByIdWithStore(id)` select cards inside `@Transaction`,
   and Room fills `@Relation val store: StoreEntity` with a second query
   (`LoyaltyCardWithStore`, `getAllWithStore` and `getByIdWithStore` in
   `app/src/main/java/app/bdaniel/loyscan/data/local/db/dao/LoyaltyCardDao.kt`). They return `Flow`, so the UI updates when either table changes.
   The single-card query returns `Flow<…?>`: with a non-null type Room throws for a missing row
   ([[2026-10-09-missing-card-throws-from-room]]).
3. **Mapping.** *Test first:* `LoyaltyCardMapperTest.toDomainModel_copiesEveryField`.
   Then `LoyaltyCardWithStore.toDomainModel()` builds `LoyaltyCard(…, store = Store(…))`
   (`app/src/main/java/app/bdaniel/loyscan/data/mapper/LoyaltyCardMapper.kt`). The derived fields (`barcodeContent`, `displayNumber`) are
   computed by `LoyaltyCard` itself, from the stored `barcodeFormat` among others; test: `domain/LoyaltyCardTest`.
4. **Repository.** *Test first:* `RoomLoyaltyCardRepositoryTest`: a real in-memory database in, domain cards out.
   Then `RoomLoyaltyCardRepository.getAllWithStore()` = `dao.getAllWithStore().map { it.toDomainModel() }`
   (`app/src/main/java/app/bdaniel/loyscan/data/repository/RoomLoyaltyCardRepository.kt`), behind the `LoyaltyCardRepository` interface. Change
   `FakeLoyaltyCardRepository` in the same step, so it keeps the interface's contract.
5. **List ViewModel.** *Test first:* `CardListViewModelTest`: built with the fake repositories and a `SavedStateHandle`,
   Turbine on `cards`. It checks the initial empty list, then each update, the stored sort and the search.
   Then `CardListViewModel.cards` = the repository flow combined with the sort preference and the query, sorted then
   searched, `.stateIn(viewModelScope, WhileSubscribed(5_000), null)` (`null`: not loaded yet; [[card-list]]).
6. **List UI.** *Test first:* `CardListScreenTest`: a fake-backed ViewModel and a recording `CardListDirections`. It
   checks one tile per card, and that a click calls `toCard(id, color)`.
   Then `CardListScreen` collects `cards` and renders a 2-column `LazyVerticalGrid` of `CardItem`s, keyed by card id. Each `CardItem`'s
   colored box is a shared element keyed `cardTransitionKey(card.id)` (`"card/<id>"`). A click calls
   `directions.toCard(card.id, card.store.color)` ([[card-list]]).
7. **Navigation.** *Test first:* `AppNavigationTest`, the one end-to-end test for this flow: real Hilt and
   navigation over `InMemoryDatabaseModule`, list → detail → back.
   Then `NavController.cardListDirections(entry).toCard` → `navigate(Detail(id, color))`
   (`cardListDirections` and `Detail` in `app/src/main/java/app/bdaniel/loyscan/Navigation.kt`).
   `AppNavigation` maps `composable<Detail>` to `DetailScreen`, pulling `cardId` and `color` out of the route and
   passing them as plain parameters (`app/src/main/java/app/bdaniel/loyscan/MainActivity.kt`).
8. **Detail ViewModel.** *Test first:* `DetailViewModelTest` with `SavedStateHandle(route = Detail(…))`. It
   checks `EMPTY` first, then the routed card. A missing card stays `EMPTY`, and a deleted card keeps the last
   value; either way `gone` is true (#67).
   Then `DetailViewModel` reads `savedStateHandle.toRoute<Detail>().cardId`, then
   `repository.getByIdWithStore(cardId).filterNotNull().stateIn(…, initialValue = LoyaltyCard.EMPTY)`, with
   a photo whose file is missing left off on the way (`CardPhotos.withoutMissing`, [[card-photos]]) (`DetailViewModel.card`).
   `DetailViewModel.gone` maps the same query's `null` to "no card has this id", except during the screen's own delete.
9. **Detail UI.** *Test first:* `DetailScreenTest`: it shows the label and the display number (formatted by the
   store's rule), the back arrow calls `toBack`, an empty or malformed route color doesn't crash, and a tile
   grows into the screen before the card has loaded.
   Then `DetailScreen` paints its band ([[2026-11-24-detail-header-band]]) with the **route** color until the card has loaded (frame 1
   on), then with the loaded card's store color (#226), and fills text/logo from the **ViewModel** card
   (available once Room emits). (Corrected 2026-11-25: this said the route color was used throughout.) The whole `Scaffold` is the matching shared
   element, keyed from the **route** `cardId` (`cardTransitionKey(cardId)` in `DetailScreen`, #16). Back → `directions.toBack()` → `navigateUp()`.
   A card that is `gone` shows a line saying so in place of the sheet, under the band with Back only (#67).
   See [[card-detail]], [[card-transition]].

### Checklist for a new screen/feature (derived from the example)

Each step is red → green → refactor: the test is written and seen failing before the code.

1. Entity + DAO method returning `Flow` (single-row queries: `Flow<T?>`), and bump the DB version with a migration
   ([[database-schema-changes]]). Test: DAO test on an in-memory database, including the no-row case, and the
   migration's test.
2. Mapper to a domain model in `domain/` (test: plain JUnit, every field). Then a repository interface method
   returning `Flow<Domain>`, implemented by the Room-backed class (test: repository over an in-memory database).
   New repositories need an interface, an impl, a `@Binds` in `di/RepositoryModule.kt` and a fake in
   `app/src/test/…/testing/`.
3. `@HiltViewModel` exposing `StateFlow` via `stateIn(viewModelScope, WhileSubscribed(5_000), <EMPTY/initial>)`.
   If an action guards on `state.value` (e.g. ignores an edit the state forbids), the guard must refuse while the
   state hasn't loaded: `Eagerly` and `WhileSubscribed` both start at the initial value, and a Room upstream emits
   later. Start such a state `Eagerly` too, or it goes stale once the screen stops observing it
   (`CardFormViewModel.onNumberChange`, #50).
   Test: constructed with fakes, Turbine on the state, `MainDispatcherRule`.
4. `@Serializable` route + `*Directions` data class + `NavController.*Directions(entry)` factory in `Navigation.kt`;
   register `composable<Route>` in `AppNavigation`. Test: extend or add an `AppNavigationTest`-style flow, one per
   user journey. A popped screen still runs its effects and takes taps while it animates out, so a direction called
   from a `LaunchedEffect` on ViewModel state (e.g. "saved → open it"), or a second tap on a Back arrow, can fire
   after Back; a tap or a late camera frame can also arrive before the next screen covers this one. So every direction
   navigates only while its own back-stack entry is current (`whileCurrent(entry)` in `Navigation.kt`; the factory
   takes the composable's entry, `cardFormDirections(it)`). The write must not be cancelled with `viewModelScope`
   ([[2026-10-28-save-navigates-after-back]]).
5. Screen composable `XScreen(directions, viewModel = hiltViewModel())`; only one that shares an element is an extension on
   `SharedTransitionScope` and takes the `animatedVisibilityScope`. With `Scaffold(containerColor = Color.Transparent)` (the app background comes from `MainActivity`,
   [[card-transition]]). Test: `createComposeRule()`, a fake-backed ViewModel, recording directions.
6. Anything the first frame needs (e.g. colors for a transition) goes in the route, not just the ViewModel.
7. Images: always pass `imageLoader = hiltImageLoader()` to `AsyncImage`.
8. The gate (root `CLAUDE.md`) passes; raise `minBound` if coverage rose
   ([[2026-10-09-coverage-gate-kover]]).
9. Update this wiki per [[CLAUDE]].
