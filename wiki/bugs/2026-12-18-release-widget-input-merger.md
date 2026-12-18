# The release widget never loaded: R8 removed WorkManager's input merger constructor

**Fixed in:** #331 · **Date:** 2026-12-18 · **Area:** [[card-widget]], [[2026-11-05-r8-smoke-test-on-a-device]]

## Symptom
On the first release (R8-minified) install on a phone, the home-screen widget kept Glance's loading spinner and never
drew a tile, while the app listed the cards. `dumpsys appwidget` showed the widget bound to `CardWidgetReceiver`
with no views ever sent. Debug builds were fine. Until #322 only debug builds had been installed on a phone, and the
smoke test never touches the widget, so the minified widget had never run.

## Root cause
Glance draws a widget in a WorkManager worker. Before WorkManager runs any worker it makes the request's input merger
from its class name with the no-argument constructor. Glance 1.2.0 pulls in `androidx.work:work-runtime` 2.7.1,
whose consumer rule `-keep class * extends androidx.work.InputMerger` keeps the class but names no members. In R8's
full mode (the default since AGP 8) that keeps no constructor, so R8 removed `OverwritingInputMerger.<init>()`
(the release build's `usage.txt` listed it). Every worker failed before it started:

```
E WM-InputMerger: java.lang.InstantiationException: java.lang.Class<androidx.work.OverwritingInputMerger> has no zero argument constructor
E WM-WorkerWrapper: Could not create Input Merger androidx.work.OverwritingInputMerger
```

WorkManager logs this and carries on, so the app didn't crash; the widget just never got content.

## Fix
- The app declares `androidx.work:work-runtime` 2.12.0 directly (`work` in `gradle/libs.versions.toml`), which
  overrides Glance's 2.7.1. Its rules keep the constructor:
  `-keepclassmembers class * extends androidx.work.InputMerger { void <init>(); }`.
- `MinifiedAppSmokeTest.workManagersDefaultInputMerger_isMadeByName` makes the default input merger by name, in the smoke app's
  class loader, as WorkManager does. Before the fix it failed on a phone with
  `NoSuchMethodException: androidx.work.OverwritingInputMerger.<init> []`.

Not covered: the smoke test doesn't place a widget, so Glance's own rendering under R8 is checked only by putting the
widget on a home screen by hand.

## Lessons
- A library's consumer rules can be older than R8's full mode: `-keep class X` without a member list keeps no
  constructor there. A reflective `newInstance()` in a transitive dependency breaks silently.
- A transitive dependency pinned old by another library (here by Glance) is worth declaring directly when its rules
  matter; Dependabot then keeps it current.
- A surface the smoke test doesn't drive (the widget) is unchecked under R8 until someone uses it on a release build.
