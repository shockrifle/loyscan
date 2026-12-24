# Features

One page per non-trivial user-visible feature or flow. Lead with what the user experiences, then entry points
(path and symbol), behavior, what's not implemented, and known issues (links to tech-debt/hacks/bugs).

- [[card-list]] — "My Cards" grid, the start destination
- [[card-detail]] — single card view
- [[card-transition]] — list ↔ detail shared-element animation
- [[add-card]] — adding a card: store picker, scanner, form with live check, save (#6)
- [[edit-card]] — editing a card's label, number and store in the same form (#8)
- [[card-photos]] — photos of the physical card, front and back, kept in private storage (#10)
- [[edit-store]] — editing or deleting a custom store from the picker (#53)
- [[store-logo]] — the user's own logo for a store, shown on its cards; a catalogue store's logo screen from the picker (#151)
- [[app-lock]] — an optional lock: the phone's screen lock or biometrics on a fresh start and after time away (#20)
- [[settings]] — the Settings screen from the list's gear: backup and restore, and About (#19)
- [[backup-and-restore]] — export every card to one archive file, and import one without overwriting (#19)
- [[google-backup]] — an optional copy in the user's own Google account, made and restored by Android (#24)
- [[about]] — the About screen: name, version, and the note that LoyScan isn't affiliated with the retailers (#150)
- [[wallet-pass-import]] — opening an Apple Wallet pass (`.pkpass`) or a bundle of them (`.pkpasses`): its barcode goes to the store picker, its details to the forms (#22)
- [[share-card]] — "Share card" sends one card as a link; opening it in LoyScan opens the card form pre-filled (#25, slice 1)
- [[launcher-shortcuts]] — the three most-used cards in the launcher icon's long-press menu, each opening its card over My cards; pinned ones follow their card (#23)
- [[barcode-scanner]] — camera scanner (CameraX + zxing-cpp), permission flow, torch, hint
- [[store-catalogue]] — the shipped store list, synced into the database on every open
- [[seed-data]] — the former debug demo cards (removed, #55)
