# The smoke test's share stopped at Android's resolver

**Fixed in:** #325 · **Date:** 2026-12-18 · **Area:** [[add-card]], [[store-logo]], [[2026-11-05-r8-smoke-test-on-a-device]]

## Symptom
On an Android 15 phone, `MinifiedAppSmokeTest.aSharedPictureOfABarcode_isReadIntoTheCardForm` failed every time:
after the test's `ACTION_SEND` share, the wait for "Other card" timed out with `On screen: (empty)`. The other smoke
tests passed in the same run. It failed the same way on `master` before and after the app ID moved (#323, #324), so
that change didn't cause it.

## Root cause
The test's share named only the package (`setPackage`), not the activity. Since #151 the app has two `SEND image/*`
targets: `ShareActivity` and the `.ShareAsStoreLogo` alias. A share that matches two activities opens Android's
`ResolverActivity`: "Share", listing "LoyScan" and "LoyScan – Set as store logo", with Just once / Always. The failure
screenshot showed it in front of the card list, and logcat showed `android/com.android.internal.app.ResolverActivity`.

The failure message hid it: it listed only the texts of the app's own package (`By.pkg(packageName)`), and the
resolver belongs to `android`, so the screen read as empty. The last recorded pass (2026-11-12, [[build-and-run]]) was
four days before #151 added the alias, and no device run since had included this test.

The app itself was right: the system share sheet names the target the user picks, and `forwardToATaskOfItsOwn` names
`ShareActivity` (`ShareIntentTest`).

## Fix
- The test's share names its component, `ComponentName(packageName, "app.bdaniel.loyscan.ShareActivity")`, as the
  share sheet sends it once "LoyScan" is picked. The package is the smoke app's ID (with `.smoke`); the class keeps
  the namespace's name, and R8 keeps the names of manifest activities.
- A failed wait now names the package in front. Run with the old share line, the message read
  `Not on screen: BySelector [TEXT='\QOther card\E']. In front: android. On screen:` (empty).
- After the fix all three smoke tests passed on the same phone (ASUS Zenfone 10, Android 15, in English).

Not covered: the share to the "Set as store logo" alias, and the resolver itself, are still not driven on a device;
the alias's flow has its JVM tests ([[store-logo]]).

## Lessons
- A share to the app from a test or from the app's own code names the activity, not only the package, once the app
  has more than one share target: with two matches Android asks the user first.
- A failure message that filters what it lists by package hides a system dialog in front; name the package in front.
- A change that adds a share target or any intent filter is a reason to run the device smoke test.
