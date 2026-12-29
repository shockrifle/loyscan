package app.bdaniel.loyscan.data.mapper

import app.bdaniel.loyscan.data.local.db.entity.StoreEntity
import app.bdaniel.loyscan.domain.catalogue.CatalogueEntry
import java.time.Instant

/**
 * The row a catalogue store is stored as. The catalogue ships no logos, so the row has none; the sync doesn't write that
 * column on a store already stored, so a logo the user gave it stays (#151).
 */
fun CatalogueEntry.toStoreEntity(updatedAt: Instant) = StoreEntity(
    id = id,
    name = name,
    color = color,
    logo = null,
    aliases = aliases,
    countryCodes = countryCodes,
    defaultBarcodeFormat = defaultBarcodeFormat,
    cardNumberRule = cardNumberRule,
    frequentlyAdded = frequentlyAdded,
    isCustom = false,
    updatedAt = updatedAt,
)
