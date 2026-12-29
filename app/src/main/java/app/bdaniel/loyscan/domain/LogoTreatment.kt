package app.bdaniel.loyscan.domain

import kotlinx.serialization.Serializable

/**
 * How a store's logo is drawn on its brand colour (#240), when As is would blend into it. The names are in backup archives
 * (#19), so renaming one breaks them.
 */
@Serializable
enum class LogoStyle {
    /** The whole logo in [LogoTreatment.tint], its shape and inner detail kept by each pixel's brightness. */
    SINGLE_COLOUR,

    /** The parts of the logo in (about) the brand colour drawn in [LogoTreatment.tint], the other colours left alone. */
    RECOLOUR,
}

/**
 * How a store's logo is drawn (#240): its [style] in [tint] (`#RRGGBB`), `null` style being As is; [outline] is drawn
 * around it with any style. A new logo starts with the one the contrast check chooses, [AS_IS] unless it would blend in;
 * removing the logo resets it to [AS_IS].
 */
data class LogoTreatment(
    val style: LogoStyle? = null,
    val tint: String? = null,
    val outline: Boolean = false,
) {
    companion object {
        val AS_IS = LogoTreatment()
    }
}
