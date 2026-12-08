# Play App content: nothing collected, 13 and over, Tools

**Status:** Active · **Date:** 2026-12-08 · **Commits:** see #75

## Context

Before the first upload, Play Console asks the App content questions: the Data safety form, ads, app access, target
audience, the app's category and the content rating questionnaire. #75 asked for the Data safety form "to match" the
privacy policy, and for the content rating and target audience, without saying what they are. The answers are written
in `play/app-content.md` and checked by `AppContentTest` ([[google-play]] → App content).

## Options considered

Offered to the owner when the slice was refined, on 2026-12-08:

- **Data safety.** (a) No user data collected and none shared. (b) Declare card photos as collected (kept on the
  phone, not shared), the cautious reading.
- **Target audience and category.** (a) 18 and over, Tools. (b) 13 and over, Tools. (c) 18 and over, Shopping. An
  audience including children under 13 brings Play's Families policy, and was not offered.

## Decision

- Data safety: **nothing collected, nothing shared** (a).
- Target audience: **13 and over** (Play's 13–15, 16–17 and 18+ groups), not appealing to children; category **Tools**
  (b).
- The rest follows from the app: no ads and no advertising ID, no login, no user interaction, no shared location, no
  digital purchases, a content rating with every content question answered "no", and no government, financial, health
  or news features.

## Why

- **Nothing collected:** Play counts data as collected only when it is sent off the phone, and LoyScan has no
  `INTERNET` permission; the export, the logo search, the camera app and a transfer to a new phone don't go through
  LoyScan. Declaring photos as collected isn't required and would tell users their photos leave the phone, which they
  don't. The reasoning in full: [[google-play]] → App content.
- **13 and over rather than 18 and over, and Tools rather than Shopping:** not recorded; the owner picked them from
  the options above. *(Inferred: a loyalty-card wallet is useful to teenagers too, and Tools describes what the app
  does rather than what users do with it; neither stated.)*

## Consequences

- If LoyScan ever sends data (the `INTERNET` permission, an ads or analytics library, the advertising ID, a location
  permission or Play Billing), `AppPermissionsTest` fails, and the policy, `play/app-content.md` and the Play Console
  answers change in the same PR.
- An answer that cites a privacy policy bullet fails `AppContentTest` when that bullet is reworded or removed.
- 13 and over still means Play asks whether the app could appeal to children: the answer is no.
