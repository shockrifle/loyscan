# Features

One page per non-trivial user-visible feature or flow. Lead with what the user experiences, then entry points
(path and symbol), behavior, what's not implemented, and known issues (links to tech-debt/hacks/bugs).

- [[card-list]] — "My Cards" grid, the start destination
- [[card-detail]] — the card screen: barcode, number, scan mode, sharing, deleting
  - [[card-screen-band]] — its brand-colour band: layout, landscape form, logo or initials, contrast, status bar icons
- [[card-usage]] — when a card counts as used, the usage row, and Reset usage with Undo on the card and in My cards (#292)
- [[card-transition]] — list ↔ detail shared-element animation
- [[add-card]] — adding a card: how the steps connect, and "Add another" (#6)
  - [[store-picker]] — search, "Frequently added", "Suggested", badges, logo mode
  - [[new-store-form]] — "Other card": from the scan to a new store, with suggestions and the name hint (#188)
  - [[card-form]] — number, barcode type, live check, other stores offered, saving, state
- [[share-picture]] — Share → LoyScan: a shared picture's barcode starts a card; its task, steps and device check (#77)
- [[edit-card]] — editing a card's label, number and store in the same form (#8)
- [[card-photos]] — photos of the physical card, front and back, kept in private storage (#10)
- [[edit-store]] — editing or deleting a custom store from the picker (#53)
- [[store-logo]] — the user's own logo for a store, shown on its cards; a catalogue store's logo screen from the picker (#151)
  - [[logo-background-removal]] — Remove background and its Undo, on the logo screen and in the new-store form (#252)
- [[app-lock]] — an optional lock: the phone's screen lock or biometrics on a fresh start and after time away (#20)
- [[settings]] — the Settings screen from the list's gear: backup and restore, and About (#19)
- [[backup-and-restore]] — export every card to one archive file, and import one without overwriting (#19)
- [[google-backup]] — an optional copy in the user's own Google account, made and restored by Android (#24)
- [[about]] — the About screen: name, version, and the note that LoyScan isn't affiliated with the retailers (#150)
- [[wallet-pass-import]] — opening an Apple Wallet pass (`.pkpass`) or a bundle of them (`.pkpasses`): its barcode goes to the store picker, its details to the forms (#22)
- [[share-card]] — "Share card" sends one card as a link; opening it in LoyScan opens the card form pre-filled (#25)
- [[launcher-shortcuts]] — the three most-used cards in the launcher icon's long-press menu, each opening its card over My cards; pinned ones follow their card (#23)
- [[barcode-scanner]] — camera scanner (CameraX + zxing-cpp), permission flow, torch, hint
- [[store-catalogue]] — the shipped store list, synced into the database on every open
- [[seed-data]] — the former debug demo cards (removed, #55)
