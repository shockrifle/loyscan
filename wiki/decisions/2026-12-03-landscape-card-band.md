# The card screen's band is one slim row on a phone in landscape

**Status:** Active · **Date:** 2026-12-03 · **Issue:** #234

## Context

The card screen's band ([[2026-11-24-detail-header-band]]) is the status bar plus 156dp. A phone turned to landscape
is 360–412dp tall, and its status bar and navigation bar take about 48dp of that, so the band took about half of
what was left. The sheet's label, store name, barcode and number need about 136dp plus the barcode's height, which
didn't fit below it: the barcode and the number needed a scroll.

## Options considered

- **a) A slim row**: the band is only the buttons' 48dp row, the logo or initials about 40dp tall centred between
  them, like a top app bar with the logo in its title slot. Saves 108dp.
- **b) A medium band**: today's layout with a 72dp logo, about 100dp. The logo stays easier to recognise, but the
  number still scrolls on a 360dp-tall phone.
- **c) A side rail**: the band becomes a brand-colour column at the start, buttons and logo stacked, and the sheet
  gets the full height. A second layout for the whole screen.

## Decision

a), chosen by the owner while planning #234 (2026-12-03). `StoreBand` in `app/src/main/java/com/bdaniel/loyscan/DetailScreen.kt`
takes `slim = isPhoneInLandscape()` (`ui/ScreenEffects.kt`): a screen under 600dp at its smallest width, in landscape
orientation. Then the band is the status bar plus the 48dp row, and the logo or initials are `SLIM_BAND_LOGO_HEIGHT`
(40dp) tall, centred in the row between the same insets as in portrait.

The sheet below gives up height too: the label and the store's name share one line (each cut short with "…", never
wrapped, so the line stays one line; a short one leaves the other the rest of the line, `OneLine`), and the barcode's surface is 16dp below them instead of 24dp. With a 1D barcode
(120dp high) the number then ends above the navigation bar on a 360dp-tall phone.

A QR, Data Matrix or Aztec code would still push the number off a short phone at its 160dp (#212), so in landscape it
takes what the sheet's height leaves (`landscapeCodeMaxSize`), never more than 160dp and never less than 96dp
(`LANDSCAPE_MATRIX_CODE_MIN_WIDTH`), the owner's choice while planning. A PDF417 at the surface's full width would be
150dp or more tall, so the same size caps its height (found in review of #288). The sheet's 16dp padding below the
number isn't counted: counting it would cost the code 16dp for a margin, and the number is still wholly on screen. Below 96dp the code would be about 15 mm, and
the number scrolls instead; double-tap still opens scan mode with the code as large as the screen allows.

## Why

- At a till the barcode and the number are what matter; in landscape a large logo costs them their place on screen.
  The logo stays recognisable at 40dp, and the user has the screen's width to spare.
- Orientation, not the window's height: a portrait phone in split screen or with a large display size is short too,
  and it keeps the portrait layout, as the issue asks ("Portrait is unchanged"). A tablet (600dp or wider) keeps it
  too: its landscape is tall enough.
- b) still left the number off screen on a short phone; c) would be a second layout to keep up for a small gain over a).

## Consequences

- Only 160dp has been tried at a till (#212). A smaller QR code in landscape (about 128dp on a 360dp-tall phone, down
  to 96dp) and a long QR code with small modules are device and till checks.
- At twice the font size the number can scroll in landscape: the code stops at 96dp, and the one-line title is cut.
- Portrait and tablets are unchanged; `aShortPortraitWindow_keepsTheFullBand` and
  `aTabletInLandscape_keepsTheFullBand_andTheTitleOnTwoLines` pin a short portrait window and a tablet in landscape.
- The shared-element transition ([[card-transition]]) is unaffected: the `Scaffold` is still the shared element.
