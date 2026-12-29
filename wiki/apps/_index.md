# Apps

One page per top-level runtime surface or entry point (app module, widget, Wear OS module, backend, …). Covers
entry points, manifest/config facts, build types, and links to its features.

- [[android-app]] — the `:app` module: the Compose app in `MainActivity`, and `ShareActivity`, its subclass that shares open in
- [[card-widget]] — the home-screen Glance widget: cards as tiles, what a tile shows, how it follows the cards, what a tap does (#11)
  - [[widget-tile-layout]] — columns, tile shape, corners and spacing, resizing, what was seen on devices
  - [[widget-pictures]] — how logos and photos are decoded, sized and kept within the memory budget
  - [[widget-preview]] — the widget picker's preview, drawn by hand, and what must be copied into it
