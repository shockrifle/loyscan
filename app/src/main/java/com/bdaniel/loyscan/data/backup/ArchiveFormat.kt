package com.bdaniel.loyscan.data.backup

import com.bdaniel.loyscan.domain.BarcodeFormat
import com.bdaniel.loyscan.domain.LogoStyle
import com.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant

/**
 * The card-snapshot format of a backup archive (#19), version [ARCHIVE_FORMAT_VERSION]: a zip holding [MANIFEST_ENTRY]
 * (this manifest as JSON) and one [PHOTOS_FOLDER] entry per photo or logo file it names. Every stored field of a card and
 * a store is written; values derived on read (a card's barcode content and display number) and the app's preferences are
 * not. Field names and enum names are the file format: renaming one breaks the archives already written.
 * `wiki/decisions/2026-12-03-card-backup-archive.md`.
 */
@Serializable
data class ArchiveManifest(
    val formatVersion: Int,
    val stores: List<ArchivedStore>,
    val cards: List<ArchivedCard>,
)

/**
 * A store as archived. A custom store ([custom]) is imported as it is; a catalogue store is found by its slug [id] and
 * only its user's logo is applied, unless this app's catalogue lacks it: then its cards get a custom store made from it.
 * [logo] is a file name in [PHOTOS_FOLDER].
 */
@Serializable
data class ArchivedStore(
    val id: String,
    val custom: Boolean,
    val name: String,
    val color: String,
    val aliases: List<String> = emptyList(),
    val countryCodes: List<String> = emptyList(),
    val defaultBarcodeFormat: BarcodeFormat,
    val cardNumberRule: CardNumberRule? = null,
    val frequentlyAdded: Boolean = false,
    @Serializable(with = InstantText::class) val updatedAt: Instant,
    val logo: String? = null,
    val logoStyle: LogoStyle? = null,
    val logoTint: String? = null,
    val logoOutline: Boolean = false,
)

/** A card as archived: every stored column. Photos are file names in [PHOTOS_FOLDER]. */
@Serializable
data class ArchivedCard(
    val id: String,
    val storeId: String,
    val label: String? = null,
    val number: String,
    val scannedFormat: BarcodeFormat? = null,
    val barcodeFormat: BarcodeFormat,
    @Serializable(with = InstantText::class) val createdAt: Instant,
    @Serializable(with = InstantText::class) val lastUsedAt: Instant? = null,
    val useCount: Int = 0,
    val note: String? = null,
    val frontPhoto: String? = null,
    val backPhoto: String? = null,
    val showPhotoOnList: Boolean = false,
    val showPhotoOnWidget: Boolean = false,
    @Serializable(with = InstantText::class) val updatedAt: Instant,
)

/** Only the version, read first and leniently, so a newer archive is told apart from a damaged one. */
@Serializable
internal data class ArchiveVersion(val formatVersion: Int)

const val ARCHIVE_FORMAT_VERSION = 1
const val MANIFEST_ENTRY = "cards.json"
const val PHOTOS_FOLDER = "photos/"

/** An instant as ISO-8601 text, e.g. `2026-01-02T03:04:05Z`: readable in the file, and exact to the millisecond stored. */
internal object InstantText : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
}
