# Card screen band

The top of the card screen ([[card-detail]]): one band in the store's brand colour from the top of the screen, the
status bar's area included, with Back in its start corner, Edit and Delete in its end one, and the store's logo or
initials centred between them. No top bar and no title. Why: [[2026-11-24-detail-header-band]] (#210); its slim form on a
phone in landscape: [[2026-12-03-landscape-card-band]] (#234).

**Entry points:** `StoreBand` (`STORE_HEADER_TAG`) in `app/src/main/java/app/bdaniel/loyscan/DetailScreen.kt`;
`StatusBarIcons` and `isPhoneInLandscape` in `app/src/main/java/app/bdaniel/loyscan/ui/ScreenEffects.kt`; `StoreInitials` in
`app/src/main/java/app/bdaniel/loyscan/ui/CardTileFace.kt`, shared with the tile.

## Behaviour

- **Layout.** The band keeps clear of the system bars as a top app bar does (`TopAppBarDefaults.windowInsets`). The
  buttons are in a 48dp row. The logo's box is `BAND_LOGO_HEIGHT` (128dp) tall, its top in line with the icons' top (12dp
  into the row), with 16dp of band below it and the same inset on both sides (`BAND_LOGO_SIDE_INSET`, the end corner's
  two buttons): the band is the status bar plus 156dp, about 180dp on a phone. Tests:
  `DetailScreenTest.underAShortStatusBar_theBand_holdsItsButtonsInTheTopCorners_andA128dpLogoCentredBetweenThem`,
  `underATallStatusBar_theBand_holdsItsButtonsInTheTopCorners_andA128dpLogoCentredBetweenThem`,
  `thereIsNoTopBarTitle_theStoresNameIsShownOnlyOnTheSheet`.
- **On a phone in landscape** (`isPhoneInLandscape()`) the band is only the 48dp row, the box `SLIM_BAND_LOGO_HEIGHT`
  (40dp) tall and centred in it. A short portrait window and a tablet keep the full band. What the sheet below gives up:
  [[card-detail]]. Tests: `DetailScreenTest.onAPhoneInLandscape_theBandIsOneSlimRow_withA40dpLogoCentredBetweenTheButtons`,
  `onAPhoneInLandscape_aStoreWithoutALogo_showsItsInitialsInTheSlimBand`, `aShortPortraitWindow_keepsTheFullBand`,
  `aTabletInLandscape_keepsTheFullBand_andTheTitleOnTwoLines`.
- **Logo or initials.** The store's logo when the user gave it one ([[store-logo]]), through `hiltImageLoader()`
  ([[coil-image-loading]]), `STORE_LOGO_TAG`, drawn the way the user chose for the store (`StoreLogoImage`, #240);
  Recolour and the Outline's colour follow the stored store's colour, which the band shows once the card has loaded. A
  store without a logo, or whose logo can't be loaded or whose file is missing (`CardPhotos.withoutMissing` in
  `DetailViewModel`), shows its initials as its tile draws them, never its name: the sheet has the name. Tests:
  `DetailScreenTest.aStoresLogo_isShownInTheBand_inPlaceOfItsInitials`,
  `aStoreWithoutALogo_showsItsInitialsInTheBand_notItsName`, `aLogoThatCantBeLoaded_showsTheStoresInitials`,
  `aLogoWhoseFileIsMissing_showsTheStoresInitials`, `aLogoInSingleColour_isDrawnInItsColour_inTheBand`,
  `aRecolouredLogo_isDrawnInItsColour_inTheBand`, `anOutlinedLogo_isDrawnInARing_inTheBand`.
- **TalkBack** reads the logo or initials as one heading with the store's name; the initials are kept out of it
  (`clearAndSetSemantics`, as the store picker's badge does), so it never spells them out. Before the card loads, and for
  a card that is gone without ever loading, the name is empty and there is no heading. Tests:
  `DetailScreenTest.talkBack_readsTheBand_asAHeadingWithTheStoresName_overItsInitials`,
  `talkBack_readsTheBand_asAHeadingWithTheStoresName_overItsLogo`, `beforeTheCardHasLoaded_theBandIsNoEmptyHeading`.
- **Colour.** The route's until the card has loaded, then the stored one ([[card-detail]],
  [[2025-12-12-brand-color-in-route]]), parsed with `toBrandColorOrNull()`: an empty or malformed colour falls back to
  `surfaceVariant` instead of crashing ([[empty-brand-color-crash]], resolved). Tests:
  `DetailScreenTest.anEmptyStoredColour_fallsBackToSurfaceVariant`, `aMalformedStoredColour_fallsBackToSurfaceVariant`
  (the stored colour), `emptyStoreColor_doesNotCrash`, `malformedStoreColor_doesNotCrash` (the route's),
  `beforeTheCardHasLoaded_theBand_isInTheRoutesColour`, `aStoresNewColour_isShownOnTheOpenCard_inTheBand`; end to end
  `AppNavigationTest.aCustomStoresNewColour_isShownOnItsOpenCard_onReturnFromThePicker`.
- **Initials and icons** are black or white, whichever contrasts more with the brand colour (`contrastingTextColor()`,
  the tile's rule, [[card-list]]). Tests: `DetailScreenTest.onADarkBrandColour_theBandsButtonsAreWhite`,
  `onALightBrandColour_theBandsButtonsAreBlack`.
- **Status bar icons** (#233) follow the same rule, in light and dark mode alike (`StatusBarIcons(dark)`, through
  `WindowCompat.getInsetsController`), and the colour the band shows. Scan mode draws them dark on its white, the photo
  viewer light on its black; closing either gives the card's back. Like full brightness it holds while the destination
  is resumed: the icons change once the enter transition has finished, and the window's own appearance (the theme's,
  from `enableEdgeToEdge()` in `MainActivity`) comes back as soon as the card is paused (Back, Edit, home), while the
  band is still sliding away. Tests: `DetailScreenTest.onALightBrandColour_theStatusBarIconsAreDark`,
  `onADarkBrandColour_theStatusBarIconsAreLight`, `aStoresNewColour_setsTheStatusBarIcons`,
  `scanMode_drawsDarkStatusBarIconsOnItsWhite_andClosingGivesTheCardsBack`,
  `thePhotoViewer_drawsLightStatusBarIconsOnItsBlack_andClosingGivesTheCardsBack`; `ScreenEffectsTest.statusBarIcons_…`;
  end to end `AppNavigationTest.inDarkMode_aLightCard_drawsDarkStatusBarIcons_andBackGivesTheAppsLightOnesBack`,
  `inLightMode_aDarkCard_drawsLightStatusBarIcons_andBackGivesTheAppsDarkOnesBack`.
