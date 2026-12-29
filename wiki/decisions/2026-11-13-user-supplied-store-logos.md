# User-supplied store logos, kept with the card photos

**Status:** Active · amends [[2026-11-12-no-bundled-store-logos]] · **Date:** 2026-11-13 ·
**Issue:** [#151](https://github.com/shockrifle/loyscan/issues/151)

The app still ships no logos, but the user can give any store, catalogue or custom, a logo of their own. It is a
file in the card photos' private directory, named by the store's existing `logo` column, and every card of the store
shows it. The catalogue sync never touches that column.

## Context
- [[2026-11-12-no-bundled-store-logos]] ruled out bundled or fetched logos and named a logo the user makes from
  their own pictures as the way to have logos at all (#151).
- `stores.logo` (`StoreEntity`, `Store`) already existed as a URL column for the removed demo stores, and was always
  `null` (`CatalogueMapper` writes `null`; custom stores are created without one). The tile and the detail header
  already drew it when it was set ([[coil-image-loading]]).
- `CatalogueDatabaseCallback` rewrote every column of a catalogue row that differed from the shipped entry, `logo`
  included, so a user's logo on a catalogue store would have been wiped on the next open.

## Options considered
- **A new table or column for the user's logo:** a Room schema change and a migration, though the schemas are frozen
  from v2 ([[2026-11-05-room-schema-frozen-from-v2]]), for a value the existing, always-empty column can hold.
- **A separate `files/store_logos/` directory:** a second file store, image-loader mapper and orphan sweep, and
  its own backup reasoning.
- **The existing `logo` column, holding a file name in `files/card_photos/` (chosen).**

## Decision
- `Store.logo` is the name of the user's logo file in the card photos' directory, never a URL; `null` is the name on
  the brand colour. No schema change.
- The catalogue sync leaves `logo` alone: it is not compared and not written on an update; a new catalogue row is
  inserted with `null` (`CatalogueDatabaseCallback`, `USER_COLUMN`).
- A logo is stored through `CardPhotos`: staged like a photo, then `cropLogo` encodes it (`encodeStoreLogo`): a PNG
  that keeps transparency, at most `MAX_LOGO_SIDE` (512 px) on its long side, upright, without metadata. Its crop may
  reach past the picture, which is left transparent there; a card photo's crop may not.
- `StoreRepository.setLogo(storeId, logo)` sets or removes it on any store and deletes the file it replaces; a store
  that is gone gets nothing, and the new file is deleted. Deleting a custom store deletes its logo.
- The orphan sweep keeps a file a store names as its logo ([[card-photos]] → Orphans).
- **The logo screen** ([[store-logo]]): a square crop frame that can zoom out until the picture fits it whole, so a
  wide wordmark is kept (the user's choice on 2026-11-13, over a crop that only zooms in, where "Use whole image" would
  have been the only way). "Find a logo online" opens a Google Images search for "<name> logo" in the browser; the app
  stores no URL. The user chose Google as the default on 2026-11-13; a setting to pick the engine is not implemented.
- **A card's front photo as the source:** the logo screen offers the front photos of the store's cards; the chosen one
  is copied to a staged file (`CardPhotos.stagePhoto`) and framed in the same square crop, so the card keeps its photo
  (`cropLogo` deletes its source). Only the front photo, as the issue asks: it is the side that carries the brand.
- **A custom store's form:** its edit form has a logo slot, the store's tile preview (the form's name and colour as
  typed, with the logo) and **Change logo**, which opens the same logo screen for the store. The new-store form has no
  slot, the owner's choice on 2026-11-13: a store has no id before Create, which goes straight to the scanner, so a
  slot there would need its own copy of the sources and the crop holding a logo for a store not yet saved; the logo is
  set afterwards through Edit. *Amended 2026-11-20:* the new-store form gets a slot, holding the logo as a temporary
  file until Create ([[2026-11-20-other-card-scan-first]], [#188](https://github.com/shockrifle/loyscan/issues/188)).
  Built 2026-11-30: the file is a cropped logo in the photos' directory named in the form's saved state, deleted on
  Discard, a replacing crop, Remove or Use <store>, else swept ([[store-logo]]).
- **A picture shared to the app:** a second share target, "Set as store logo" (an `activity-alias` of the one
  activity), the owner's choice on 2026-11-16 over asking after every share or offering it only when a picture has no
  barcode: the add-card share (#77) stays one tap, and a picture with a barcode can still become a logo. The picture
  is copied in before the store is asked for, so the share's read grant can't lapse meanwhile; the store is any store
  in the picker's logo mode. A copy abandoned on the way is left to the photo orphan sweep rather than tracked.

## Why
- Reusing the photos' directory gives a logo the same private storage, backup handling ([[2026-11-05-no-cloud-backup-in-v1]]:
  no cloud backup, device-to-device transfer carries it), image-loader mapping (`CardPhoto`) and orphan sweep as a
  card photo, with no new code for any of them. *(Inference from the code; the issue asked that backup handle a logo
  "as it handles card photos".)*
- PNG, not JPEG: a logo is drawn on the brand colour, and a JPEG would put a transparent logo on a white box. 512 px
  is more than a tile or the detail header draws it at.
- The user chose PNG with transparency on 2026-11-13.
- Square, because a logo is mostly a mark or a badge, drawn fitted in a card-shaped tile; zooming out covers the wide
  ones. A browser search keeps the app out of fetching or linking third-party marks
  ([[2026-11-12-no-bundled-store-logos]]).

## Consequences
- The name in `logo` is a file name like a photo's, so `CardPhotos.exists` and the loader's `CardPhotoMapper` work for
  it unchanged. The tile and the detail header show it as a `CardPhoto`; one that can't be loaded or whose file is
  missing falls back to the initials or the name ([[card-list]], [[card-detail]]). (Updated 2026-12-29: to the initials
  on every surface since #183 and #210; a store without a logo shows them too, not its name.)
- (Updated 2026-12-29: cloud backup can be turned on since #24, and logos then go with it: [[2026-12-16-opt-in-google-backup]].)
- The Coil SVG decoder and the `INTERNET` permission no longer serve any store field ([[coil-image-loading]]). *Amended
  2026-11-17:* both were removed in [#157](https://github.com/shockrifle/loyscan/issues/157).
