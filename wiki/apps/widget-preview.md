# Widget picker preview

What the launcher's widget picker shows for the [[card-widget]] (#155, 2026-12-20): the widget at its default 2×2 size, one
column of two made-up cards' initials tiles, the second cut at the bottom as the widget's own grid would cut it. It is
drawn by hand, so **a change to the widget's tile face (text sizes, padding, corners) must be copied into the preview by
hand**. The choices: [[2026-12-20-widget-picker-preview]].

## From Android 12: a layout

`app/src/main/res/layout/widget_preview.xml`, the provider's `previewLayout`: a plain RemoteViews layout the launcher inflates
without running the app, so it can't reuse the Glance composables.

- Each tile copies `widget_tile.xml`'s sizer, so it takes the shape a widget tile takes at its width
  ([[widget-tile-layout]]).
- The tiles' column has a -1000dp bottom margin, so it runs past the preview's bottom: within the preview's height a
  `LinearLayout` squashed the second tile to what was left (48dp at 180dp).
- The background, `@color/widget_preview_background`, copies Glance 1.2.0's default widget background
  (`glance_colorWidgetBackground`, private to Glance, so it can't be referenced): a colour each for light and night, and
  from Android 12 `system_accent2_50` / `system_accent2_800`. A Glance upgrade may change the original.
- The made-up cards' initials are untranslated strings; their labels are translated.

## Before Android 12: a picture

`app/src/main/res/drawable/widget_preview_image.xml`, the provider's `previewImage`: a vector of the same picture at
180 × 180dp, with square corners, as the widget has there, and no text, which a vector can't draw. Its tiles' places are
written out for the 180dp layout; the colours are the same resources.

## Tests

`widget/WidgetPreviewTest` applies the layout as RemoteViews in an `AppWidgetHostView`, as a launcher does, so a view
RemoteViews doesn't allow fails. It holds to the real widget only the tiles' size and place at the same width and the
drawn background, light and dark (for the picture, its background before Android 12). It also checks that no text in it,
in English or Hungarian, holds a catalogue store's name, alias or initials (the repo is public).
`CardWidgetInfoTest.theWidget_offersThePickerAPreviewLayout` and `theWidget_offersThePickerAPreviewImage_beforeAndroid12`
read the provider's attributes.

**Not checked on a device:** how a launcher's picker scales and crops the preview
([#347](https://github.com/shockrifle/loyscan/issues/347)).
