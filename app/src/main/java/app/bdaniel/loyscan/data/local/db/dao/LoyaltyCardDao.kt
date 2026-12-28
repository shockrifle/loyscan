package app.bdaniel.loyscan.data.local.db.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import app.bdaniel.loyscan.data.local.db.entity.LoyaltyCardEntity
import app.bdaniel.loyscan.data.local.db.entity.StoreEntity
import app.bdaniel.loyscan.domain.BarcodeFormat
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** A card with its store. Room loads [store] with a second query, so no store column is aliased by hand. */
data class LoyaltyCardWithStore(
    @Embedded
    val loyaltyCard: LoyaltyCardEntity,
    @Relation(parentColumn = "storeId", entityColumn = "id")
    val store: StoreEntity
)

/** The columns an edit of a card writes (#8, the note #9, the photos #10 and whether the list #184 and the widget #185 show one); the rest of the row stays as stored. */
data class LoyaltyCardEdit(
    val id: String,
    val storeId: String,
    val label: String?,
    val number: String,
    val scannedFormat: BarcodeFormat?,
    val barcodeFormat: BarcodeFormat,
    val note: String?,
    val frontPhotoPath: String?,
    val backPhotoPath: String?,
    val showPhotoOnList: Boolean,
    val showPhotoOnWidget: Boolean,
    val updatedAt: Instant,
)

/** A card's usage columns, as stored (#292). */
data class CardUsageRow(val useCount: Int, val lastUsedAt: Instant?)

/** A card's id and usage columns, as stored (#292). */
data class CardUsageIdRow(val id: String, val useCount: Int, val lastUsedAt: Instant?)

/** A card's photo names, as stored (#10). */
data class CardPhotoNames(val frontPhotoPath: String?, val backPhotoPath: String?) {
    val names: List<String> get() = listOfNotNull(frontPhotoPath, backPhotoPath)
}

@Dao
interface LoyaltyCardDao {
    @Insert
    suspend fun insert(loyaltyCard: LoyaltyCardEntity)

    /** Saves [store] unless a store has its id already: that one stays as it is (#349). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertStoreIfMissing(store: StoreEntity)

    /** Saves a new card, and [newStore] before it if it is given and missing, both or neither (#349). */
    @Transaction
    suspend fun insertWithStore(loyaltyCard: LoyaltyCardEntity, newStore: StoreEntity?) {
        newStore?.let { insertStoreIfMissing(it) }
        insert(loyaltyCard)
    }

    @Update(entity = LoyaltyCardEntity::class)
    suspend fun update(edit: LoyaltyCardEdit)

    /**
     * Saves [edit] and returns the names of the photos it replaced or removed, whose files can go (#10). Saves
     * [newStore] before it if it is given and missing, both or neither (#349).
     */
    @Transaction
    suspend fun updateReturningDroppedPhotos(edit: LoyaltyCardEdit, newStore: StoreEntity? = null): List<String> {
        newStore?.let { insertStoreIfMissing(it) }
        val before = photosOf(setOf(edit.id))
        update(edit)
        val kept = setOfNotNull(edit.frontPhotoPath, edit.backPhotoPath)
        return before.flatMap { it.names }.filterNot { it in kept }
    }

    @Query("SELECT frontPhotoPath, backPhotoPath FROM loyalty_cards WHERE id IN (:ids)")
    suspend fun photosOf(ids: Set<String>): List<CardPhotoNames>

    // One bound variable per id: SQLite on API 29 allows 999, far more cards than a phone holds.
    @Query("DELETE FROM loyalty_cards WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: Set<String>)

    /** Deletes these cards and returns their photo names, whose files can go (#10). */
    @Transaction
    suspend fun deleteReturningPhotos(ids: Set<String>): List<String> {
        val photos = photosOf(ids)
        deleteByIds(ids)
        return photos.flatMap { it.names }
    }

    @Query("SELECT COUNT(*) FROM loyalty_cards WHERE storeId = :storeId")
    fun countForStore(storeId: String): Flow<Int>

    // Usage isn't an edit of the card, so updatedAt stays as it is.
    @Query("UPDATE loyalty_cards SET useCount = useCount + 1, lastUsedAt = :at WHERE id = :id")
    suspend fun recordUse(id: String, at: Instant)

    @Query("SELECT useCount, lastUsedAt FROM loyalty_cards WHERE id = :id")
    suspend fun usageOf(id: String): CardUsageRow?

    /** Writes a card's usage as given (#292: Undo of a reset). Like [recordUse], it leaves `updatedAt` alone. */
    @Query("UPDATE loyalty_cards SET useCount = :useCount, lastUsedAt = :lastUsedAt WHERE id = :id")
    suspend fun setUsage(id: String, useCount: Int, lastUsedAt: Instant?)

    /** Sets the card's usage to never used and returns what it was; `null` for an unknown id (#292). */
    @Transaction
    suspend fun resetUsage(id: String): CardUsageRow? {
        val before = usageOf(id) ?: return null
        setUsage(id, useCount = 0, lastUsedAt = null)
        return before
    }

    @Query("SELECT id, useCount, lastUsedAt FROM loyalty_cards WHERE id IN (:ids)")
    suspend fun usagesOf(ids: Set<String>): List<CardUsageIdRow>

    // One statement: SQLite writes every row or, if one fails, none.
    @Query("UPDATE loyalty_cards SET useCount = 0, lastUsedAt = NULL WHERE id IN (:ids)")
    suspend fun clearUsages(ids: Set<String>)

    /**
     * Sets these cards' usage to never used in one write (#292: Reset usage on My cards) and returns each one's usage
     * before, by id. Unknown ids are skipped. Like [recordUse], it leaves `updatedAt` alone.
     */
    @Transaction
    suspend fun resetUsages(ids: Set<String>): Map<String, CardUsageRow> {
        val before = usagesOf(ids).associate { it.id to CardUsageRow(it.useCount, it.lastUsedAt) }
        clearUsages(ids)
        return before
    }

    /** Writes each card's usage as given, all or none (#292: Undo of a reset on My cards). Unknown ids are skipped. */
    @Transaction
    suspend fun setUsages(usages: Map<String, CardUsageRow>) {
        usages.forEach { (id, usage) -> setUsage(id, usage.useCount, usage.lastUsedAt) }
    }

    /** Every card's row, once: what a backup reads (#19). */
    @Query("SELECT * FROM loyalty_cards")
    suspend fun all(): List<LoyaltyCardEntity>

    @Transaction
    @Query("SELECT * FROM loyalty_cards")
    fun getAllWithStore(): Flow<List<LoyaltyCardWithStore>>

    // Nullable on purpose: with a non-null type, Room throws when no row matches instead of emitting null.
    @Transaction
    @Query("SELECT * FROM loyalty_cards WHERE id = :id")
    fun getByIdWithStore(id: String): Flow<LoyaltyCardWithStore?>
}
