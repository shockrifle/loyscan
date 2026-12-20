# Design system

The shared values the screens and the widget are built from (#108): a spacing scale, the theme's shapes, and one
shape for the card. Why they look like this: [[2026-11-12-design-tokens-and-card-shape]]. Code:
`app/src/main/java/app/bdaniel/loyscan/ui/theme/Spacing.kt` and `Shapes.kt`, pinned by `ui/theme/ThemeTest`.

## Spacing

`Spacing` is a plain object, so the Glance widget reads the same values as the app.

| Step | dp | Use it for |
|---|---|---|
| `xs` | 4 | Space inside a group: a caption under the thing it explains |
| `s` | 8 | Space between closely related items: the label and the store name, small padding inside a tile |
| `m` | 12 | Gaps between tiles and thumbnails, between a row's items |
| `l` | 16 | Screen side padding, padding inside a sheet or card, gaps between form fields |
| `xl` | 24 | Space between groups on a screen (label and store / barcode and number / note and photos) |
| `xxl` | 32 | Padding around an empty-state message |

A size that is no step of the scale (a 3dp selection border, the room left for the Add button, the card screen band's 128dp logo)
is a named constant next to its screen (`val UPPER_CASE = 3.dp`), not a `.dp` literal. `testing/DesignValuesTest`
fails on a non-zero `.dp` literal or a `RoundedCornerShape` outside `ui/theme/` ([[tdd]]).

## Shapes

`LoyScanTheme` passes `LoyScanShapes`: Material 3's default values (`extraSmall` 4, `small` 8, `medium` 12, `large`
16, `extraLarge` 28 dp), set explicitly. Surfaces that aren't the card, such as the barcode's white box, use
`MaterialTheme.shapes`.

## The card's shape

`CardShape` is `RoundedCornerShape(6%)`: an ID-1 card has 3.18 mm corners on a 53.98 mm short side
(`CARD_CORNER_FRACTION`). Every depiction of the physical card in the app uses it with the card's ratio (`CARD_ASPECT_RATIO`,
`ui/CardPhoto.kt`), so the card looks the same at every size. The widget's tiles keep the ratio but take their
corners from the widget's background (#182, below).

## A colour that blends into the screen

A store colour drawn as a shape on the screen's surface gets a 1dp outline in the theme's `outline` colour when its WCAG
contrast with `colorScheme.surface` is under 1.5:1 (`Color.blendsInto` in `app/src/main/java/app/bdaniel/loyscan/ui/BrandColor.kt`,
`Modifier.blendingEdge` and `BLENDING_EDGE_WIDTH` in `app/src/main/java/app/bdaniel/loyscan/ui/BlendingEdge.kt`, #340): white on a light
theme, black on a dark one. On Material 3's default themes none of the eight hues falls under it (the lowest, purple on
the dark surface, is 1.98:1; `BrandColorTest.onTheDefaultThemes_onlyWhiteOnLightAndBlackOnDark_blend`), so they look as
before; with dynamic colour the check runs on the phone's own surface. `outline` rather than `outlineVariant`, which is
itself about 1.6:1 on the light surface and could vanish on a dynamic scheme (owner's choice, 2026-12-20). Chosen over
outlining every colour and over no edge. Where: the My cards tile and the logo preview (`CardTileFace`), the store
picker's badge (`StoreBadge`), the card form's store dot (`StoreDot`), the Remove background preview, and the colour
swatches (`ColourSwatch`, ahead of `alwaysOutlined`'s `outlineVariant` ring). Not over a tile's photo, which covers the
colour (`CardListScreenTest.aWhiteStoresTile_showingItsPhoto_hasNoOutline`, review of #340). Not the card screen's band,
which spans the top of the screen, nor the widget's tiles: the owner's choice when scoping #340. The widget's background
(`GlanceTheme.colors.widgetBackground`) is the theme's surface too, so a white tile on a light widget blends in; a known
gap (found in review). Tests, pixels at `xxhdpi` so 1dp is
3px: `CardListScreenTest.onALightTheme_aWhiteTileIsOutlined_aBlueOneIsNot`, `onADarkTheme_aBlackTileIsOutlined_aWhiteOneIsNot`,
`StorePickerScreenTest.onALightTheme_aWhiteBadgeIsOutlined`, `onADarkTheme_aBlackBadgeIsOutlined`, `onALightTheme_aBlueBadgeIsNotOutlined`,
`CustomStoreScreenTest.onALightTheme_theWhiteSwatchIsOutlined_theRedOneIsNot`, `onADarkTheme_theBlackSwatchIsOutlined_theWhiteOneIsNot`,
`onALightTheme_aWhiteStoresLogoPreviewIsOutlined`, `onALightTheme_theRemoveBackgroundPreview_onWhite_isOutlined`,
`CardFormScreenTest.onALightTheme_aWhiteStoresDotIsOutlined`, `BrandColorTest.aColour_blendsIntoASurface_underOneAndAHalfToOne`.

## Card cut-outs

The scanner's viewfinder and the crop frame are a card cut-out (`ui/CardCutOut.kt`): `scrimAround` dims a node's
area with `CUT_OUT_SCRIM` (black at 60%) except a `CardShape` hole where `cardCutOut` lays out the cut-out, which gets a
2dp white outline (`CUT_OUT_OUTLINE`). The two nodes record their place in the root in a shared `CardCutOutState`, so
the hole follows the layout. Robolectric doesn't run draw code, so the scrim and the outline are checked by hand; the
cut-out's size and place are tested through its node ([[barcode-scanner]]).

## The widget

The widget reads `Spacing` too, since it can't read the app's theme. Its edge and the gap between its tiles are both
`xs` (4dp, `WIDGET_SPACING`), on purpose tighter than the `m` gap between the list's tiles: a widget is small, and the
tiles nest in its rounded background (#182). Glance has no grid spacing, so half of it pads the grid and half each tile.
Its tiles have the card ratio. Their corners are not `CardShape`'s: from Android 12 the widget rounds its background
with `WIDGET_CORNER_RADIUS` (12dp, `Shapes.kt`) and the tiles with that less the 4dp edge (8dp), so they nest
concentrically; before Android 12 the widget and its tiles are square (`widget/WidgetLayout.kt`, [[card-widget]]).
The platform's widget radius isn't used: it is 28dp on some devices, too round for small tiles, and launchers draw
their own radius anyway.

## Type and buttons

Typography and button heights are Material 3's defaults. A screen's main action is a full-width button at the end of the
screen (on a form, the last item of the scroll, not pinned); secondary actions are `TextButton`s.

## Checking a layout

There is no screenshot testing. Every screen has a test at font scale 2 on a 320dp-wide screen
(`assertTextFitsAndDoesNotOverlap`, [[tdd]]), and geometry the design names is asserted through nodes' bounds: the list
grid's insets and gaps, the barcode surface's group gap, the viewfinder's and crop frame's ratio, the widget's columns
and tile size. Colours, the scrim and corner rounding (the widget's concentric corners too) are checked by hand (light and dark, a 360×640 and a large phone,
font scale 2), since Robolectric doesn't draw.
