# Device checks before a release

What only a phone, a tablet or a real launcher can show, run as one pass before each release ([[release]], "Each
release", step 1). A change that needs such a check adds an entry here in its own PR, and its issue closes without
waiting for it. Why a list and not a ticket per check: [[2027-01-01-follow-up-filing-bar]].

## What goes here

- **An emulator can show it** → check it in the PR and record the result on the feature's page. No entry.
- **It needs a device** (a manufacturer's launcher, the camera, Google's transfer service, a cloud account) → an entry.
- **It needs a real card or a till** → a `needs-field-check` issue ([[CLAUDE]], "GitHub Issues vs this wiki"): it waits
  for a shop, not for a release.

An entry says what to do, what should be seen, on which Android version or hardware if it matters, and where the result is
recorded.

## Running the pass

Use the minified release or `smoke` build. For each entry:

- **Passes** → record the date, Android version and result on the page it names. Delete the entry if the check answered a
  question once and for all; keep it if a later change could break it.
- **Fails** → a bug, filed if it meets the filing bar ([[CLAUDE]]), and it blocks the release if it meets it.
- **Can't be run** (no such device) → tell the owner, who decides whether the release goes without it.

## Checks

- **Phone-to-phone transfer** (#104): set up a new phone from one with cards, through Android's own transfer. The cards, their
  photos and the list's sort order arrive. Android 12+, and 10 or 11 if there is one. Record on
  [[2026-11-05-no-cloud-backup-in-v1]]; the simulated transfer passed ([[test-backup-on-a-device]]).
- **The widget picker's preview** (#347): open the launcher's widget picker, in light and dark mode. Android 12+ shows
  two made-up tiles in one column, the second cut at the bottom; Android 10 or 11 shows a picture of two square tiles.
  Neither is a blank placeholder. Record on [[card-widget]].
- **An abandoned cloud picture stops downloading** (#80): on a slow network, pick a cloud photo in the scanner and wait for
  the message that it can't be opened; then pick one and leave the scanner. Both times the download stops (data
  usage, or `adb logcat` from the media provider). Record on [[zxing-cpp]].
