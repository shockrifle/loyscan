# LoyScan wiki

LoyScan is a single-module Android app (Kotlin, Jetpack Compose, Hilt, Room) for keeping loyalty cards.
The user scans or types a card for a store from a curated catalogue or one of their own; the app draws its barcode at the
till, from a grid of cards, a home-screen widget or a launcher shortcut. It has no account and no server: everything is in a
local database. This wiki is what the code doesn't tell you: why things are
the way they are, what's fragile, and how to work on it.

**Maintainers (human or LLM): read [[CLAUDE]] first** — it is the schema and the update checklist.

## Start here

- [[architecture]] — layers, DI, data flow, and a worked end-to-end example (the template for new features)
- [[design-system]] — the spacing scale, shapes and card shape every screen and the widget use (#108)
- [[glossary]] — vocabulary used in code and in this wiki
- [[faq]] — questions worth remembering
- [[android-app]] — the main runtime surface: entry points, manifest, build config
- [[card-widget]] — the home-screen Glance widget: cards as tiles, a tap opens the card (#11); its [[widget-tile-layout]], [[widget-pictures]] and [[widget-preview]]

## Features

- [[card-list]] — "My Cards" grid (start destination)
- [[card-detail]] — one card: barcode, number, scan mode, sharing, deleting; its top: [[card-screen-band]]
- [[card-usage]] — when a card counts as used, and resetting it, on the card and in My cards (#292)
- [[card-transition]] — shared-element animation between list and detail
- [[add-card]] — adding a card, step by step: [[store-picker]], [[barcode-scanner]], [[new-store-form]] ("Other card"), [[card-form]]
- [[share-picture]] — a picture shared to LoyScan starts a card with its barcode (#77)
- [[edit-card]] — editing a card's label, number and store; deleting is on [[card-detail]]
- [[card-photos]] — photos of the physical card, in private storage, deleted with the card
- [[edit-store]] — editing or deleting a custom store from the store picker
- [[store-logo]] — the user's own logo for a store, on every card of it (#151); cutting its background: [[logo-background-removal]] (#252)
- [[app-lock]] — an optional lock on LoyScan: the phone's screen lock or biometrics (#20)
- [[settings]] — the Settings screen from the list's gear: backup and restore, and About (#19)
- [[backup-and-restore]] — export every card to one archive file, and import one without overwriting (#19)
- [[google-backup]] — an optional copy in the user's own Google account, made and restored by Android (#24)
- [[about]] — the About screen from Settings: name, version, and the non-affiliation note (#150)
- [[wallet-pass-import]] — an Apple Wallet pass opened with or shared to LoyScan: its barcode goes to the store picker (#22)
- [[share-card]] — "Share card" sends one card as a link or QR code; opening it opens the card form pre-filled (#25)
- [[launcher-shortcuts]] — the three most-used cards in the launcher icon's long-press menu (#23)
- [[barcode-scanner]] — reads a card's barcode with the camera (offline, no Play Services)
- [[store-catalogue]] — curated store list, synced into the database on every open
- [[seed-data]] — the former debug demo cards (removed, #55)

## How-to

- Workflows: [[tdd]] (start here before writing code), [[test-doubles]], [[testing-seams]], [[test-harnesses-data]], [[test-harnesses-ui]], [[test-harnesses-launcher]], [[test-harnesses-repo]], [[build-and-run]], [[dependency-versions]], [[ci]], [[ci-runtime]], [[dependabot]], [[database-schema-changes]], [[add-a-catalogue-store]], [[add-a-string]], [[test-backup-on-a-device]], [[code-review]] (PRs, incl. `/next-task`), [[agent-skills]], [[release]], [[device-checks]], [[public-safe-sweep]]
- Runbooks: [[cli-build-jvm-target-mismatch]], [[gradlew-hangs-in-git-bash]], [[reset-local-database]], [[leaked-signing-secret]], [[move-cards-to-a-new-install]]
- Integrations: [[coil-image-loading]], [[zxing-core]], [[zxing-cpp]], [[androidsvg]], [[google-play]]
- Scripts: [[reviewer-model]] (which model a reviewer subagent really ran on) — see [[scripts/_index|scripts]]

## Knowledge registers

| Folder | What's in it |
|---|---|
| [[decisions/_index\|decisions]] | Why the codebase looks the way it does (69 pages) |
| [[bugs/_index\|bugs]] | Postmortems (13 pages) |
| [[tech-debt/_index\|tech-debt]] | Owed work, open vs resolved (7 pages) |
| [[hacks/_index\|hacks]] | Short-lived workarounds (3 pages) |
| [[workflows/_index\|workflows]] · [[runbooks/_index\|runbooks]] · [[integrations/_index\|integrations]] · [[features/_index\|features]] · [[apps/_index\|apps]] | Folder indexes |

Raw human-dropped material goes in `wiki/assets/` (read-only source; see [[assets/_index|assets]]).

Changelog of the wiki itself: [[_log]].
