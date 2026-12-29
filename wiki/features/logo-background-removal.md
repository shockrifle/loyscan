# Logo background removal

**Remove background** cuts a plain background (a white box) away from a store's logo ([[store-logo]]) and keeps the result
as a new logo file, with one step of Undo. It is offered on the store logo screen and in the new-store form's logo slot,
in the same panel. Why a new file, a slider and this cut: [[2026-12-07-remove-logo-background]]. Issue
[#252](https://github.com/shockrifle/loyscan/issues/252).

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`): the panel `ui/BackgroundRemovalScreen.kt`; the cut
`backgroundCut` in `ui/LogoBackground.kt`; `BackgroundCuts.kt` (`logoCuts`, `cutPictures`), shared by both screens'
ViewModels, `StoreLogoViewModel` and `CustomStoreViewModel` (`openRemoveBackground`, `onCutTolerance`,
`cancelRemoveBackground`, `applyRemoveBackground`, `undoRemoveBackground`); `CardPhotos.readLogo` / `storeLogo`
([[card-photos]]). The cut runs on the `@ComputationDispatcher` (`di/DispatchersModule.kt`).

## Behaviour

- **On the logo screen** it is enabled whenever the store has a logo: a logo already on transparency is cut from its own
  edge colour, so a single-colour one is cut to nothing, and that can be applied (Undo brings it back); a logo that
  can't be read, or is all clear, opens the panel with no preview and Apply disabled. It opens a full-screen panel over
  the screen, like the crop: "Remove background", a square preview of the cut on the brand colour (drawn As is, each
  pixel sharp), "Move the slider until only the logo is left.", a **Tolerance** slider (CIE76 ΔE 0–40, starting at 10;
  TalkBack reads "Tolerance" and the value as a number) that re-cuts the preview as it moves, **Cancel** (or Back),
  which writes nothing, and **Apply**. The preview takes the room the controls leave, so Apply is always on screen. The
  panel and its tolerance are in the `SavedStateHandle` (`cutTolerance`), so they survive process death. **Apply** (a
  progress bar in the panel, its controls waiting; one step that isn't cancelled) keeps a copy of the logo
  (`CardPhotos.stagePhoto`), stores the cut as a new logo file (`storeLogo`) and sets it, drawn as the contrast check
  (#240) chooses for it, without an Outline, as a new logo; the repository deletes the original. A failure closes the
  panel, says "The picture couldn't be used. Try again." on the screen, leaves the logo as it was and deletes what it
  wrote; a new try reopens the panel at 10. **Undo remove background** then sets the copy back, drawn as the logo was
  (the keys `undoLogo`, `undoCut`, `undoStyle`, `undoTint`, `undoOutline`, so it survives process death), while the
  store's logo is still that cut and the copy is there; style, colour and Outline taps don't end it. A new crop, Remove
  logo, or leaving the screen (its Back arrow, or system Back while a copy is kept, `keepsUndoCopy`, also once Undo
  isn't offered, the store gone; review of PR #301) ends it and deletes the copy; a second Apply keeps only the latest
  step. `onCleared` deletes nothing (#95): an Apply finishing after the screen is gone deletes its copy, and a process
  killed with one kept leaves it to the photo orphan sweep ([[card-photos]]).
- **The cut** (`backgroundCut`): the background colour is the most common one among the opaque pixels along the edge of
  the box around the logo's non-clear pixels (even without a majority); the pixels within the tolerance of it, connected
  to the edge through such pixels or clear ones, turn clear, so a white letter inside the logo stays and the clear bars
  of a logo framed zoomed out are passed through; the ring of pixels next to that region, within tolerance + 10, keep
  part of their opacity, rising linearly, their colour un-mixed from the background's, so no pale fringe shows on a dark
  tile.
- **On the new-store form** (#188, [[store-logo]] → The new-store form's slot) it is offered while a logo is held (its
  file there), whatever the logo, and opens the same panel on the form's current colour (`cutTolerance` in the form's
  saved state). **Apply** holds the cut instead (drawn as the contrast check chooses, as any held logo) and keeps the
  held file itself as the original (`undoLogo`; no copy, as the form owns the file); **Undo remove background** holds it
  again and deletes the cut. Undo is offered while that original's file is there and Create neither runs nor has been
  handed the logo; a Create that fails brings it back. The original is deleted when Create saves the store with the cut,
  on Discard, Use <store>, Remove logo (with the cut), a new crop once it is held (a failed crop keeps Undo), and by a
  second Apply (one step back only). With the panel open or an Apply running, Create and the logo buttons wait; Back
  closes the panel and writes nothing. A failed Apply closes the panel, says "The picture couldn't be used. Try again.",
  keeps the held logo and deletes what it wrote; an Apply finishing once the form is gone deletes the cut, which nothing
  names (the original stays named in the saved state for a restored form, else the orphan sweep takes it). A form
  restored while its Create ran offers no Undo and deletes nothing.
- **Language:** "Háttér eltávolítása", "Tűrés", "Alkalmaz", "Háttér visszaállítása" on a Hungarian phone.

## Tests

`ui/LogoBackgroundTest` runs the cut on literal pictures, ΔE and the ramp worked out by hand. `StoreLogoViewModelTest`,
`CustomStoreViewModelTest` and their screen tests cover the panel, Apply and Undo; the files are in `FileCardPhotosTest`
(`readLogo_…`, `storeLogo_…`). The cases that guard the rules above:

- Nothing left of a logo already on transparency: `LogoBackgroundTest.aSingleColourLogoOnTransparency_isCutToNothing`,
  `StoreLogoViewModelTest.aLogoAlreadyOnTransparency_isCutToNothing_andThatCanBeApplied`.
- Which files stay: `StoreLogoViewModelTest.applying_replacesTheOriginal_withACopyKeptForUndo`,
  `anApplyFinishingAfterTheScreenIsLeft_deletesTheCopy`, `clearingTheViewModel_deletesNothing`,
  `StoreLogoScreenTest.afterApply_systemBackOnceTheStoreIsGone_stillDeletesTheCopyKeptForUndo`;
  `CustomStoreViewModelTest.anApplyFinishingAfterADiscard_orAfterTheFormIsCleared_deletesTheCut`,
  `create_withACut_savesTheStoreWithIt_andDeletesTheOriginal`,
  `aFormRestoredWhileItsCreateRan_offersNoUndo_andDeletesNothing`.
