package app.bdaniel.loyscan.data.repository

import app.bdaniel.loyscan.data.local.db.dao.CardUsageRow
import app.bdaniel.loyscan.data.local.db.dao.LoyaltyCardDao
import app.bdaniel.loyscan.data.mapper.toDomainModel
import app.bdaniel.loyscan.data.mapper.toEdit
import app.bdaniel.loyscan.data.mapper.toEntity
import app.bdaniel.loyscan.data.photos.CardPhotos
import app.bdaniel.loyscan.domain.CardUsage
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.Store
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomLoyaltyCardRepository @Inject constructor(
    private val loyaltyCardDao: LoyaltyCardDao,
    private val clock: Clock,
    private val photos: CardPhotos,
) : LoyaltyCardRepository {

    override fun getAllWithStore() = loyaltyCardDao.getAllWithStore().map { it.toDomainModel() }

    override fun getByIdWithStore(id: String) = loyaltyCardDao.getByIdWithStore(id).map { it?.toDomainModel() }

    override suspend fun recordUse(id: String) = loyaltyCardDao.recordUse(id, clock.instant())

    override suspend fun resetUsage(id: String): CardUsage? =
        loyaltyCardDao.resetUsage(id)?.let { CardUsage(it.useCount, it.lastUsedAt) }

    override suspend fun restoreUsage(id: String, usage: CardUsage) =
        loyaltyCardDao.setUsage(id, usage.useCount, usage.lastUsedAt)

    override suspend fun resetUsages(ids: Set<String>): Map<String, CardUsage> =
        loyaltyCardDao.resetUsages(ids).mapValues { (_, usage) -> CardUsage(usage.useCount, usage.lastUsedAt) }

    override suspend fun restoreUsages(usages: Map<String, CardUsage>) =
        loyaltyCardDao.setUsages(usages.mapValues { (_, usage) -> CardUsageRow(usage.useCount, usage.lastUsedAt) })

    override suspend fun add(card: LoyaltyCard, newStore: Store?) = loyaltyCardDao.insertWithStore(card.toEntity(), newStore?.toEntity())

    // A photo's file goes once its row no longer names it: a failed write leaves the card's photos as they were.
    override suspend fun update(card: LoyaltyCard, newStore: Store?) =
        photos.delete(loyaltyCardDao.updateReturningDroppedPhotos(card.toEdit(), newStore?.toEntity()))

    override suspend fun delete(id: String) = deleteAll(setOf(id))

    override suspend fun deleteAll(ids: Set<String>) = photos.delete(loyaltyCardDao.deleteReturningPhotos(ids))

    override fun countForStore(storeId: String): Flow<Int> = loyaltyCardDao.countForStore(storeId)
}
