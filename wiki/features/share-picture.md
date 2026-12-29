# Share a picture to LoyScan

LoyScan is in the system share sheet for one image (`ACTION_SEND`, `image/*`; not `SEND_MULTIPLE`): it reads the picture's
barcode and starts [[add-card]] with it, so a screenshot of a store app's card becomes a card without the camera (#77). An
Apple Wallet pass takes the same steps, read as a pass ([[wallet-pass-import]], #22). A second share-sheet entry, "Set as
store logo", sets a store's logo instead ([[store-logo]], #151).

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`): `Intent.sharedPicture()`, `ShareActivity`, the
`sharedPictures` channel and `forwardToATaskOfItsOwn` in `MainActivity.kt`; `SharedPictureScreen.kt` (its layout,
`SharedFileScreen`, and frame, `SharedFileScaffold`, are shared with a Wallet pass), `SharedPictureViewModel.kt`; route
`SharedPicture(uri)`, `openSharedPicture` and `sharedPictureDirections` in `Navigation.kt`.

## Tasks

- A share starts `ShareActivity` (the same app as `MainActivity`), in a task of its own whatever flags its sender sets
  (`documentLaunchMode="always"`) and with no task affinity, so it doesn't replace what LoyScan has open, and the launcher
  and the widget never reach it ([[2026-11-25-launcher-stacked-on-a-share-task]], #189). One that still reaches an open
  activity through `onNewIntent` is passed on to a new task ([[2026-11-03-share-in-standard-launch-mode]], #83). Back from a
  share's task returns to the sharing app ([[2026-11-03-share-into-the-sharing-apps-task]] → Device check).
- The task is in Recents only while its flow is unfinished ([[2026-12-28-share-task-listed-while-unfinished]], #85),
  and never once it is closed, on the app lock's screen too (#354).
- With two share targets, a share sent to the app by the app or a test must name the activity, or Android asks which of the
  two first ([[2026-12-18-smoke-share-hit-the-resolver]], #325).

## Steps

- Only a `content://` URI is taken (a `file://` one could name the app's own files), and only the picture granted with the
  share is read, with the scanner's `PictureReader` ([[barcode-scanner]] → Scan from image): not copied, stored or sent.
- `SharedPicture(uri)` opens over the card list, in place of anything open above it, and says "Reading the picture…". Its
  barcode replaces it with the [[store-picker]] holding the scan, so Back from the picker returns to the list. The QR code
  of a shared card's link opens that card instead ([[share-card]]).
- No barcode, a picture that can't be opened, or one that takes longer than 30 s to open (#81: it asks to share it again
  with a better connection; there is no retry on the screen), says so with "Enter the number by hand", which opens the
  picker with `manualEntry = true`. Back returns to the list.
- From that picker, which lists the stores whose rule reads the barcode under "Suggested", a store opens its [[card-form]]
  directly, with the scan or empty, and "Other card" the [[new-store-form]].
- **Rotation and process death:** the scan lives in the picker's route, and what the read found is kept in the
  `SharedPicture` entry's `SavedStateHandle`, so the picture isn't read again (a read still running at process death is).
  The activity opens the flow only on a fresh `onCreate`, and ignores a share reopened from Recents, so a recreated
  activity doesn't start the flow again. A share still waiting behind the app lock hasn't been opened yet: it is kept in
  the activity's saved state and opens after the unlock ([[app-lock]], #364).

## Device check

Android 15, 2026-11-03, #84, with card pictures generated with ZXing core (a mock store app layout, not a screenshot of a
store's own app). An EAN-13 card shared from Google Photos opened the picker with Auchan under "Suggested", then the form
with the number and "Scanned · EAN-13"; saving opened the card. The same from the screenshot preview. A QR picture shared
from the screenshot preview opened the form with "Scanned · QR code" (no "Suggested": no rule reads its number). A picture
without a barcode, shared from the ASUS Gallery, said "No barcode was found in that picture…" with "Enter the number by
hand".

## Tests

`ShareIntentTest` (the manifest's filters, which intents are a shared picture, a share passed on to a new task, one without
a grant dropped), `SharedPictureViewModelTest`, `SharedPictureScreenTest`, `AddCardDirectionsTest`, and `ShareToLoyScanTest`,
end to end with `FakePictureReaderModule`: share → picker → form, back to the list, no barcode → by hand, a share through
`onNewIntent` keeps a half-filled form and starts a LoyScan of its own, recreating the activity, and when the share's task
is in Recents.
