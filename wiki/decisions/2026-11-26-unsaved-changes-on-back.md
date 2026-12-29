# Back from a changed form asks first; the opening state is derived, not saved

**Status:** Active · **Date:** 2026-11-26 · **Issue:** #209 · **PR:** #245

## Context

The card form and the custom store form dropped an edit without a word on Back (#209). A form with changes now asks
"Save changes?" (editing) or "Discard this card?" / "Discard this store?" (adding), with **Discard** and the form's own
**Save** (or **Save anyway**), or **Discard** and **Keep editing** when it can't be saved. "Changed" means a value
differs from what the form opened with, so typing and then deleting is not a change, and that opening state has to
survive rotation and process death.

## Options considered

1. **Save a snapshot of the opening values** in the `SavedStateHandle` when the form first loads, and compare with it.
2. **Derive the opening values** from what the form already has: the route (a new card's store, scan or shared
   barcode; a new store's defaults) or the repository (the edited card or store). Amended 2026-12-20 (#22): a Wallet
   pass's name, colour and label come in the route too, so they are opening values ([[wallet-pass-import]]).
3. **Count any input that was touched** (the inputs are `null` until changed), without comparing values.

## Decision

Option 2. `CardFormState.hasChanges` compares the values as a save would store them with the opening ones: the store,
the number and its scanned format, the label and note (trimmed, as save trims them), the photos and the two "Show
photo on …" switches (they are saved with the card). `CustomStoreState.hasChanges` does the same for the name
(trimmed), colour and format (no format since #187, 2026-11-27: the form doesn't ask for it); an edited store's logo isn't part of it, since the logo screen saves on crop. *Amended
2026-11-30 (#188):* a logo held by the new-store form is a change, and Discard deletes it
(`CustomStoreViewModel.discard`), as the card form's Discard deletes its picked photos; so on that form a logo alone
makes Back ask first, a step the issue's "Back deletes the temporary logo" doesn't name ([[store-logo]]). *Amended
2026-12-20 (#22 slice 3):* the logo a Wallet pass gave, untouched, is the form's opening logo and no change, as the pass's
name and colour aren't; removing, replacing or cutting it is. Discard doesn't delete it: the form doesn't own it
([[2026-12-19-wallet-pass-import]] → Slice 3). Both are `false` until
the form has loaded and once saving (or deleting a store) has started: Back then leaves and the write still ends, as
before ([[2026-10-28-save-navigates-after-back]], #64, #65). The dialog's Save is the form's own; on the new-store form
it is Create, but reads "Save" as the issue names it.

Discard (`CardFormViewModel.discard`) deletes the photos picked in the form, except those a save was handed (#141); the
edited card's own photos stay. It is the real-close signal [[2026-11-03-card-photos-as-private-files]] said the
ViewModel lacked; `onCleared` still deletes nothing (#95).

## Why

Both ViewModels already keep each input in the `SavedStateHandle` as `null` until changed, and read the rest from the
route and the repository, so the opening values outlast process death with no new keys and nothing to keep in step.
A snapshot (option 1) would be one more piece of state to restore, and it would have to be taken at the right moment:
before the edited card loads there is nothing to snapshot. Option 3 fails "typed then reverted is no change".

Trimmed comparison and the switches were confirmed with the project owner when the plan was agreed (2026-11-26).

## Consequences

- A form restored after its save stored the card (#99, #141) compares an edit with the stored card, so Back leaves
  without asking when the edit is already saved; a restored add form still asks, and Discard keeps the photos that
  save was handed.
- The crop screen's own `BackHandler` still takes Back while it is open: the dispatcher asks the last callback added
  first, and the crop screen's is added after the form's whether it opens later or is composed with the form on a
  restore. (Corrected in review of PR #245: the first version also disabled the form's handler while cropping and
  said that guarded a restore; it guarded nothing, so it was removed.)
- Tests reach the dialog's window through Robolectric (`testing/SystemBack.kt`, [[tdd]]).
