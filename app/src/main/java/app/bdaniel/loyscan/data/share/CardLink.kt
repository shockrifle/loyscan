package app.bdaniel.loyscan.data.share

import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.Store
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.util.Base64
import java.util.UUID

/**
 * A card's store as a shared link carries it (#25): its [id] (a catalogue slug, or a custom store's UUID), and what the
 * receiver needs to make it when it lacks it: its name, colour, the type a new typed card starts at, and its number rule,
 * so a typed card keeps its barcode. Never its logo. Field names and enum names are the link format: renaming one breaks
 * the links already sent (`wiki/decisions/2026-12-24-shared-card-link.md`).
 */
@Serializable
data class SharedStore(
    val id: String,
    val custom: Boolean,
    val name: String,
    val color: String,
    val format: BarcodeFormat,
    val rule: CardNumberRule? = null,
) {
    /** As the card form's route carries it to a phone that lacks the store (#349); [fromRoute] reads it back. */
    fun toRoute(): String = Json.encodeToString(serializer(), this)

    /** The custom store this phone makes of it, under [id] (not a catalogue store's slug), without a logo (#25). */
    fun toStore(id: String, updatedAt: Instant): Store = Store.EMPTY.copy(
        id = id,
        name = name,
        color = color,
        defaultBarcodeFormat = format,
        cardNumberRule = rule,
        isCustom = true,
        updatedAt = updatedAt,
    )

    companion object {
        fun fromRoute(argument: String): SharedStore = Json.decodeFromString(serializer(), argument)
    }
}

/**
 * One card as a shared link carries it (#25), version [v]: its store, label, number, scan format and type. Never its
 * note, photos, usage, id or timestamps.
 */
@Serializable
data class SharedCard(
    val v: Int,
    val store: SharedStore,
    val label: String? = null,
    val number: String,
    val scannedFormat: BarcodeFormat? = null,
    val barcodeFormat: BarcodeFormat,
)

/** What a shared link's fragment holds (#25). */
sealed interface LinkRead {
    data class Card(val card: SharedCard) : LinkRead

    /** A link from a LoyScan newer than this one: its [SharedCard.v] is above [CARD_LINK_VERSION]. */
    data object Newer : LinkRead

    /** Anything else: not base64url, not JSON, not a version-1 card, or a field breaking its rules or caps. */
    data object NotACard : LinkRead
}

const val CARD_LINK_VERSION = 1

/** The page a shared card links to; the card is its fragment, which a browser never sends to the server. */
const val CARD_LINK_PAGE = "https://bdaniel.app/loyscan/add"

/** The longest number a link carries: a version 40 QR code's numeric capacity, more than any scan can hold. */
const val MAX_NUMBER = 7_089

/** The longest label, in UTF-16 units, as a Wallet pass's (#22). */
const val MAX_LABEL = 500

/** The longest store name, in UTF-16 units, as a Wallet pass's organisation name (#22). */
const val MAX_STORE_NAME = 100

/**
 * The longest fragment read: room for a card with every field at its cap, the number nearly all control characters (six
 * characters each in JSON) and a catalogue-sized rule (`CardLinkTest.theLargestCardThatCanBeShared_readsBack`).
 */
const val MAX_FRAGMENT = 65_536

private const val MAX_CATALOGUE_ID = 64

/** The characters of base64url without padding: a scanned link's fragment holds these only. */
private val BASE64_URL = (('A'..'Z') + ('a'..'z') + ('0'..'9') + listOf('-', '_')).toSet()
private val CATALOGUE_ID = Regex("[a-z0-9][a-z0-9-]*")
private val COLOR = Regex("#[0-9A-Fa-f]{6}")

/** Writes a card as a shared link and reads one back (#25): `wiki/decisions/2026-12-24-shared-card-link.md`. */
object CardLink {
    /** Strict: an unknown key or enum name is not a version-1 card, so a new field or value needs version 2. */
    private val json = Json { explicitNulls = false }
    private val lenient = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Version(val v: Int)

    /**
     * The link for [card], or `null` when the card can't be shared: a field over its cap. Only a link that reads back as
     * the card is given, so a link LoyScan writes is never one it refuses.
     */
    fun of(card: LoyaltyCard): String? {
        val shared = SharedCard(
            v = CARD_LINK_VERSION,
            store = SharedStore(
                id = card.store.id,
                custom = card.store.isCustom,
                name = card.store.name,
                color = card.store.color,
                format = card.store.defaultBarcodeFormat,
                rule = card.store.cardNumberRule,
            ),
            label = card.label,
            number = card.number,
            scannedFormat = card.scannedFormat,
            barcodeFormat = card.barcodeFormat,
        )
        val fragment = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.encodeToString(SharedCard.serializer(), shared).toByteArray(Charsets.UTF_8))
        return "$CARD_LINK_PAGE#$fragment".takeIf { read(fragment) == LinkRead.Card(shared) }
    }

    /**
     * The fragment of a card link scanned as [text] (#25 slice 2): the text is exactly the link as LoyScan writes it, the
     * page, `#` and base64url, nothing before or after. An empty fragment is kept, so it says it isn't a card. Any other
     * text, the page without `#` included, is `null`: an ordinary code, for the store picker.
     */
    fun fragmentIn(text: String): String? =
        text.removePrefix("$CARD_LINK_PAGE#").takeIf { it.length < text.length && it.all { c -> c in BASE64_URL } }

    /** Reads a link's [fragment] (the text after `#`). */
    fun read(fragment: String): LinkRead {
        if (fragment.length > MAX_FRAGMENT) return LinkRead.NotACard
        val text = try {
            val bytes = Base64.getUrlDecoder().decode(fragment)
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: IllegalArgumentException) {
            return LinkRead.NotACard
        } catch (_: CharacterCodingException) {
            return LinkRead.NotACard
        }
        // The version first and leniently, so a newer link is told apart from a damaged one (as a backup archive).
        val version = try {
            lenient.decodeFromString(Version.serializer(), text).v
        } catch (_: IllegalArgumentException) {
            return LinkRead.NotACard
        }
        if (version > CARD_LINK_VERSION) return LinkRead.Newer
        if (version < CARD_LINK_VERSION) return LinkRead.NotACard
        val card = try {
            json.decodeFromString(SharedCard.serializer(), text)
        } catch (_: IllegalArgumentException) {
            // A SerializationException, or a rule's own check failing as it is made.
            return LinkRead.NotACard
        }
        return if (card.isValid()) LinkRead.Card(card) else LinkRead.NotACard
    }

    private fun SharedCard.isValid(): Boolean =
        store.isValid() &&
            number.isNotBlank() && number.length <= MAX_NUMBER &&
            (label == null || label.length <= MAX_LABEL) &&
            (scannedFormat == null || scannedFormat == barcodeFormat)

    /**
     * A custom store's id is a UUID in its usual lower-case text, as LoyScan makes them, so a link can't plant a store
     * under a catalogue slug the catalogue would later take over; a catalogue id is a short slug.
     */
    private fun SharedStore.isValid(): Boolean =
        (if (custom) isUuid(id) else id.length <= MAX_CATALOGUE_ID && CATALOGUE_ID.matches(id)) &&
            name.isNotBlank() && name.length <= MAX_STORE_NAME &&
            COLOR.matches(color) &&
            // A rule is input from anyone here, not the catalogue's: one padding a number to a billion characters would
            // build a gigabyte for the barcode (#25 review). Its other parts are bounded by the fragment's cap.
            (rule == null || rule.padLength <= MAX_NUMBER)

    private fun isUuid(id: String): Boolean =
        try {
            UUID.fromString(id).toString() == id
        } catch (_: IllegalArgumentException) {
            false
        }
}
