# No bundled store logos, and a non-affiliation note before release

**Status:** Active · amends [[2026-10-13-curated-store-catalogue]] · **Date:** 2026-11-12 ·
**Issue:** [#109](https://github.com/shockrifle/loyscan/issues/109)

Catalogue stores keep showing their name on the brand colour. The app bundles no retailer logos, because Google
Play's intellectual-property policy asks for the owner's permission, and getting written permission from each
retailer is not practical. The store names and brand colours stay. Before the first release, the app and the Play
listing must say that LoyScan is not affiliated with the retailers.

The findings below are web research done on 2026-11-12, **not legal advice**. Quotes are short; follow the links
for the current text.

## Context
- Logos would make cards easier to recognise. The 2026-10-13 decision left them out because they are trademarks,
  and #109 asked whether bundling them is safe, especially with the repo going public (#107).
- The app already lets the user's own front card photo replace the tile (`CardItem` and
  `CARD_TILE_PHOTO_TAG` in `app/src/main/java/app/bdaniel/loyscan/CardListScreen.kt`, [[card-photos]]). That is a photo of the whole card, not a
  cropped logo. (Updated 2026-12-29: the tag is in `app/src/main/java/app/bdaniel/loyscan/ui/CardTileFace.kt` since
  `35175a4`, and the photo is the tile only when the card's switch is on, #184.)

## Findings

**Trademark law (EU, Hungary).** Article 14(1)(c) of the Trade Mark Directive
([2015/2436](https://eur-lex.europa.eu/eli/dir/2015/2436/oj)) and the same article of the EU Trade Mark
Regulation let a third party use a mark "for the purpose of identifying or referring to goods or services as those
of the proprietor". Article 14(2) allows this only "in accordance with honest practices". Hungary's Act XI of 1997
carries the same limitation ([SZTNH English text, 2026](https://www.sztnh.gov.hu/sw/static/file/Trademark_Act_XI_1997_EN_jan2026.pdf)).
The Court of Justice reads honest practices as: no impression of a commercial connection with the owner, no
discrediting the mark, no unfair advantage from its repute, and not presenting the product as a replica
(Gillette, C-228/03, [summary](https://cms.law/en/gbr/legal-updates/use-of-third-party-trade-marks-permissible-provided-use-is-honest)).
In Audi, C-334/22 (2024), it held that the exception did not cover replacement grilles made to resemble Audi's
original as closely as possible, branding included: that use went beyond referring to Audi's product
([summary](https://cms.law/en/gbr/legal-updates/pre-branded-spare-parts-cjeu-has-its-say-in-audi-trade-mark-case)).
Showing a retailer's logo on that retailer's own card is arguably referential. An app made of many retailers' logos
can still look endorsed, and no case on card-wallet apps was found. *(Inference: referential use is defensible but
untested here.)*

**Google Play.** The [Intellectual Property policy](https://support.google.com/googleplay/android-developer/answer/9888072?hl=en)
says: "Don't use another party's trademarks, such as logos or brand names without permission and/or in a way that
could confuse users". It covers "all content in your app and store listing", and a developer with written
permission is told to contact Play before submitting. The
[Impersonation policy](https://support.google.com/googleplay/android-developer/answer/9888374?hl=en) adds: "Don't
imply that your app is related to or authorized by someone that it isn't". It applies to icons, descriptions,
titles and in-app elements. A confusing use "may be suspended", and owners report apps through Google's trademark
complaint process. Neither page says whether a disclaimer is enough. The policy is stricter than the law: it asks
for permission for third-party marks, whatever the referential-use defence. Because of the "and/or", the permission requirement
covers brand names as much as logos.

**Public repo.** Icon collections publish brand logos with a per-icon source, a link to the brand's guidelines, a
separate legal disclaimer, and a takedown route
([Simple Icons contributing guide](https://cdn.jsdelivr.net/gh/simple-icons/simple-icons@16.23.0/CONTRIBUTING.md),
[theSVG legal page](https://thesvg.org/legal)). The file licence covers the drawing, not the mark. It can be done,
but #107 lists logos among the third-party material to keep out of the repo.

**Comparable apps.** Stocard shows retailer logos. In search listings its business pages describe partnerships with
thousands of retailers, for offers, advertising and analytics; the pages themselves could not be loaded on
2026-11-12. *(Inference: its logos come with commercial relationships we don't have.)* How free card wallets such
as Catima handle logos was not found.

**Asking retailers.** Only 4 of the 23 catalogue retailers offer a logo download, and only one of them states
terms: editorial use with credit. None publishes a brand-licensing contact a small app could use, apart from Shell's
access-controlled brand portal. Written permission would mean 23 separate requests through press addresses, renewed
whenever a catalogue store is added. Checked 2026-11-12; "none found" means not found in a reasonable search.

| Store | Press or brand page | Logo download | Stated terms |
|---|---|---|---|
| Auchan | [press releases](https://www.auchan.hu/sajtokozlemenyek) | not seen | none |
| Brendon | none found | no | — |
| Coop | none found | no | — |
| Decathlon | group logo page behind a login | login only | not visible |
| dm | [group newsroom](https://newsroom.dm.de/latest_media) (German) | press photos only | media use (snippet, unconfirmed) |
| Douglas | [group media library](https://douglas.group/en/newsroom/media-library) | yes (PNG) | editorial use only, with credit |
| IKEA | [Médiatár](https://www.ikea.com/hu/hu/newsroom/media-resources/mediatar-pub15bf5150/) | photos only | credit IKEA as source |
| KiK | [media archive](https://vallalat.kik.hu/vallalat/sajto-es-hirek/media-archivum) | yes (PNG) | none |
| Libri | none found (advertising kit only) | no | — |
| Lidl | [press room](https://vallalat.lidl.hu/sajtoszoba) | no | none |
| Líra | none found (site refused the fetch) | unknown | unknown |
| Möbelix | group [downloads page](https://www.xxxlgroup.com/downloads/) (contents not seen) | unclear | none found |
| MOL | [group media centre](https://molgroup.info/en/media-centre) | press photos only | none for logos |
| mömax | same group page as Möbelix | unclear | none found |
| Ofotért | none found | no | — |
| Penny | [press page](https://www.penny.hu/pennykucko/sajto) | yes (JPG, SVG) | none |
| Praktiker | none found | no | — |
| Rossmann | [HU press room](https://www.rossmann.hu/sajtoszoba); [group media library](https://unternehmen.rossmann.de/presse/mediathek.html) | wordmark JPG (group site) | copyright notice only |
| Shell | [brand portal](https://brandcentral.shell.com) | access on request | logo use needs approval |
| SuperShop | none found | no | — |
| Szerencsejáték | none found | no | — |
| Tesco | none found (site refused the fetch) | unknown | unknown |
| Unix Autó | none found (news feed only) | no | — |

## Options considered
- **Bundle logos as referential use**, with a disclaimer: legally arguable, but against Play's "without permission"
  rule in its clearest form (the brand's own artwork), and it puts third-party material in the public repo.
- **Bundle only with written permission**, per retailer: safe, but impractical for 23 retailers with no licensing
  contact.
- **Fetch logos at run time** (a URL in the catalogue): the same trademark and Play exposure, plus a network call
  and an outside dependency for an offline app.
- **A logo the user crops from their own card photo:** no third-party file in the app or repo, but new UI. Not
  done here; it is [#151](https://github.com/shockrifle/loyscan/issues/151), since taken up:
  [[2026-11-13-user-supplied-store-logos]].
- **No logos (chosen):** the name on the brand colour, and the user's own card photo as the tile.

## Decision
- **No bundled or fetched logos.** Catalogue stores keep `logo = null`
  (`app/src/main/java/app/bdaniel/loyscan/data/mapper/CatalogueMapper.kt`). Logos are not added on the strength of a
  press kit; a press kit's "editorial use" is not permission for an app.
- **Names and brand colours stay**, as referential use: they identify which retailer's card it is.
- **A non-affiliation note is required before the first release**, in the app
  ([#150](https://github.com/shockrifle/loyscan/issues/150); on the About screen since 2026-11-17, [[about]]) and in the Play
  listing ([#75](https://github.com/shockrifle/loyscan/issues/75)): LoyScan is not affiliated with or endorsed by the retailers whose cards it stores, and their names
  belong to their owners.
- The user chose this on 2026-11-12: bundling was ruled out, the press kits of all 23 stores were checked, and the
  disclaimer was made a requirement.

## Why
- Play's IP policy asks for permission for third-party marks, logos above all, and a suspended listing is the realistic risk, more than a court
  case. Permission is not practical to get (see the table).
- Keeping logos out also keeps the public repo free of third-party marks (#107).
- Names carry the same Play exposure as logos: the policy asks for permission for brand names too. They stay
  because the app can't identify a card without them. Using a name only to say whose card it is matches the
  referential-use conditions above, and the note plus a listing that doesn't present the app as any retailer's
  address Play's ban on implied affiliation. A name is also a much weaker use than a logo, which reproduces the
  brand. The user accepted this residual risk knowingly on 2026-11-12.

## Consequences
- Tiles stay the name on the brand colour unless the user adds a front photo ([[card-photos]]). A designed name
  badge is visual polish (#108), not a logo. (Updated 2026-12-29: since #183 a tile draws the store's initials, not its
  name; the user's own logo, #151, or a front photo switched on for My cards, #184, takes their place, [[card-list]].)
- Play screenshots must show no retailer logos, including on card photos (a #75 criterion since 2026-11-12).
- `Store.logo`, the Coil SVG loader and the `INTERNET` permission stay as they are. No shipped store uses them
  ([[coil-image-loading]]). Removing them is out of scope here. *Amended 2026-11-17:* `Store.logo` became the user's
  own logo file (#151, [[2026-11-13-user-supplied-store-logos]]), and the SVG decoder and the `INTERNET` permission
  were removed in [#157](https://github.com/shockrifle/loyscan/issues/157).
- Adding a catalogue store adds no logo ([[add-a-catalogue-store]]).
