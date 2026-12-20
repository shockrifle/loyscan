package app.bdaniel.loyscan.widget

import app.bdaniel.loyscan.domain.LogoTreatment
import androidx.compose.ui.graphics.Color
import app.bdaniel.loyscan.domain.CardSort
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.cardFullName
import app.bdaniel.loyscan.domain.sortedBy
import app.bdaniel.loyscan.ui.contrastingTextColor
import app.bdaniel.loyscan.ui.toBrandColorOrNull

/**
 * One card as the home-screen widget shows it (#11): the brand [color] tile with the store's [initials] (#108) and the
 * card's own [label], if any, and the [cardId] a tap opens. Never the store's name on the tile, as on My cards (#183,
 * #181): [storeName] is for TalkBack ([description]). The store's [logo] (#181), and the card's front [photo] when the
 * card shows it on the widget (#185), are file names; `null` for none.
 */
data class WidgetTile(
    val cardId: String,
    val color: String,
    val initials: String,
    val storeName: String,
    val label: String?,
    val logo: String? = null,
    val photo: String? = null,
    /** How [logo] is drawn (#240). */
    val logoTreatment: LogoTreatment = LogoTreatment.AS_IS,
)

/** The widget's tiles, in the list's [sort] order (#7, [sortedBy]); see [CardWidgetTilesTest]. */
fun List<LoyaltyCard>.toWidgetTiles(sort: CardSort): List<WidgetTile> =
    sortedBy(sort).map { card ->
        WidgetTile(
            cardId = card.id,
            color = card.store.color,
            initials = card.store.initials,
            storeName = card.store.name,
            label = card.label,
            logo = card.store.logo,
            logoTreatment = card.store.logoTreatment,
            // Only with "Show photo on widget" on (#185), separate from My cards' switch.
            photo = card.frontPhotoPath?.takeIf { card.showPhotoOnWidget },
        )
    }

/** What TalkBack reads for the tile: "store, label", or the store alone, as the My cards tile (#181). */
fun WidgetTile.description(): String = cardFullName(storeName, label)

/** The tile's background: its brand colour, or a neutral grey when the brand colour is empty or malformed. */
fun WidgetTile.backgroundColor(): Color = color.toBrandColorOrNull() ?: WIDGET_TILE_FALLBACK

/** Black or white, whichever reads on [backgroundColor]. */
fun WidgetTile.textColor(): Color = backgroundColor().contrastingTextColor()

private val WIDGET_TILE_FALLBACK = Color(0xFF5A5A66)
