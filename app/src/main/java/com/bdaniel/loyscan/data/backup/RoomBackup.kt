package com.bdaniel.loyscan.data.backup

import androidx.room.withTransaction
import com.bdaniel.loyscan.data.local.db.AppDatabase
import com.bdaniel.loyscan.data.local.db.entity.LoyaltyCardEntity
import com.bdaniel.loyscan.data.local.db.entity.StoreEntity
import com.bdaniel.loyscan.data.photos.CardPhotos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [Backup] of the Room database and the photo files (#19), in the [ArchiveManifest] format. The import rules (skip what
 * is already here, a custom store for a catalogue store this app lacks) are in
 * `wiki/decisions/2026-12-03-card-backup-archive.md`.
 */
@Singleton
class RoomBackup @Inject constructor(
    private val db: AppDatabase,
    private val photos: CardPhotos,
) : Backup {

    /**
     * Reads every row in one transaction, then writes the manifest and the files it names. A photo or logo whose file is
     * missing (#87) is left out, its name with it. Catalogue stores are written only when they carry the user's logo or
     * have a card: the other phone has the rest of the catalogue already.
     */
    override suspend fun export(to: OutputStream) = withContext(Dispatchers.IO) {
        val (stores, cards) = db.withTransaction { db.storeDao().all() to db.loyaltyCardDao().all() }
        val named = (cards.flatMap { listOf(it.frontPhotoPath, it.backPhotoPath) } + stores.map { it.logo })
            .filterNotNull().toSet()
        val present = named.filterTo(mutableSetOf()) { photos.exists(it) }
        fun kept(name: String?) = name?.takeIf { it in present }
        val withCards = cards.mapTo(mutableSetOf()) { it.storeId }
        val manifest = ArchiveManifest(
            formatVersion = ARCHIVE_FORMAT_VERSION,
            stores = stores.filter { it.isCustom || it.logo != null || it.id in withCards }.map { it.toArchived(kept(it.logo)) },
            cards = cards.map { it.toArchived(kept(it.frontPhotoPath), kept(it.backPhotoPath)) },
        )
        val zip = ZipOutputStream(to)
        zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
        zip.write(WRITER.encodeToString(ArchiveManifest.serializer(), manifest).toByteArray())
        zip.closeEntry()
        for (name in present) {
            zip.putNextEntry(ZipEntry(PHOTOS_FOLDER + name))
            photos.exportFile(name, zip)
            zip.closeEntry()
        }
        zip.finish()
        zip.flush()
    }

    /**
     * Copies the archive's files in as it reads it, then checks the manifest and writes every row in one transaction. Any
     * file nothing ends up naming (a skipped card's photo, a logo not applied) is deleted after; on a refusal, a failure
     * or a cancel, every file copied is.
     */
    override suspend fun import(from: InputStream): ImportResult = withContext(Dispatchers.IO) {
        val copied = mutableMapOf<String, String>() // archive name -> the copy's name
        var kept = emptySet<String>()
        try {
            val read = read(from, copied) ?: return@withContext ImportResult.NotAnArchive
            val version = try {
                LENIENT.decodeFromString(ArchiveVersion.serializer(), read.manifest).formatVersion
            } catch (e: IllegalArgumentException) { // a SerializationException, or not JSON at all
                return@withContext ImportResult.NotAnArchive
            }
            if (version > ARCHIVE_FORMAT_VERSION) return@withContext ImportResult.NewerVersion
            if (version < 1 || read.foreignEntries) return@withContext ImportResult.NotAnArchive
            val manifest = parse(read.manifest)?.takeIf { it.isWhole(copied.keys) } ?: return@withContext ImportResult.NotAnArchive
            ensureActive()
            // Kept inside the transaction: a cancel as it commits throws on its return, with the rows already in.
            db.withTransaction { write(manifest, copied).also { (_, named) -> kept = named } }.first
        } catch (e: ZipException) {
            ImportResult.NotAnArchive
        } finally {
            withContext(NonCancellable) { photos.delete(copied.values - kept) }
        }
    }

    private class Read(val manifest: String, val foreignEntries: Boolean)

    /** Reads every entry: the manifest as text, each photo copied in. `null` when there is no manifest (not a zip, too). */
    private suspend fun read(from: InputStream, copied: MutableMap<String, String>): Read? {
        var manifest: String? = null
        var foreign = false
        val zip = ZipInputStream(from)
        while (true) {
            val entry = zip.nextEntry ?: break
            val photo = entry.name.removePrefix(PHOTOS_FOLDER).takeIf { entry.name.startsWith(PHOTOS_FOLDER) }
            when {
                entry.isDirectory -> Unit
                entry.name == MANIFEST_ENTRY -> manifest = zip.readBytes().decodeToString()
                // A bare file name only: nothing in an archive can name a file outside the photos' directory.
                photo != null && photo.isNotEmpty() && photo == File(photo).name && photo != ".." && photo !in copied ->
                    copied[photo] = photos.importFile(zip)
                else -> foreign = true
            }
        }
        return manifest?.let { Read(it, foreign) }
    }

    private fun parse(text: String): ArchiveManifest? = try {
        STRICT.decodeFromString(ArchiveManifest.serializer(), text)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) { // bad JSON, an unknown enum name, an invalid card-number rule or instant
        Timber.w(e, "Not a backup manifest")
        null
    }

    /** Every card's store is in the archive, every file it names is, and no id is there twice. */
    private fun ArchiveManifest.isWhole(files: Set<String>): Boolean {
        val storeIds = stores.map { it.id }
        val named = stores.mapNotNull { it.logo } + cards.flatMap { listOfNotNull(it.frontPhoto, it.backPhoto) }
        return storeIds.size == storeIds.toSet().size &&
            cards.map { it.id }.let { it.size == it.toSet().size } &&
            cards.all { it.storeId in storeIds } &&
            named.all { it in files }
    }

    /**
     * Adds what isn't here, in the open transaction: custom stores and cards by id, a logo where the store has none, and a
     * custom store for a catalogue store this app lacks, made only when one of its cards is added. Returns the result and
     * the copied files the rows now name.
     */
    private suspend fun write(manifest: ArchiveManifest, copied: Map<String, String>): Pair<ImportResult, Set<String>> {
        val storeDao = db.storeDao()
        val cardDao = db.loyaltyCardDao()
        val storesHere = storeDao.all().mapTo(mutableSetOf()) { it.id }
        val cardsHere = cardDao.all().mapTo(mutableSetOf()) { it.id }
        val named = mutableSetOf<String>()
        val localStore = mutableMapOf<String, String>() // archived store id -> the store its cards go to
        val unknown = mutableMapOf<String, ArchivedStore>()

        for (store in manifest.stores) {
            val logo = store.logo?.let(copied::getValue)
            when {
                store.id in storesHere -> {
                    if (logo != null && storeDao.setLogoWhereNone(store.id, logo, store.logoStyle, store.logoTint, store.logoOutline.takeIf { it }) > 0) {
                        named += logo
                    }
                    localStore[store.id] = store.id
                }
                store.custom -> {
                    storeDao.insert(store.toEntity(store.id, logo))
                    logo?.let(named::add)
                    localStore[store.id] = store.id
                }
                else -> unknown[store.id] = store
            }
        }

        var added = 0
        var alreadyHere = 0
        for (card in manifest.cards) {
            if (card.id in cardsHere) {
                alreadyHere++
                continue
            }
            val storeId = localStore.getOrPut(card.storeId) {
                val store = unknown.getValue(card.storeId)
                val logo = store.logo?.let(copied::getValue)
                UUID.randomUUID().toString().also { id ->
                    storeDao.insert(store.toEntity(id, logo).copy(isCustom = true, frequentlyAdded = false))
                    logo?.let(named::add)
                }
            }
            val front = card.frontPhoto?.let(copied::getValue)
            val back = card.backPhoto?.let(copied::getValue)
            cardDao.insert(card.toEntity(storeId, front, back))
            named += listOfNotNull(front, back)
            added++
        }
        return ImportResult.Imported(added, alreadyHere) to named
    }

    private companion object {
        val WRITER = Json { prettyPrint = true; encodeDefaults = true }
        val STRICT = Json
        val LENIENT = Json { ignoreUnknownKeys = true }
    }
}

private fun StoreEntity.toArchived(logo: String?) = ArchivedStore(
    id = id,
    custom = isCustom,
    name = name,
    color = color,
    aliases = aliases,
    countryCodes = countryCodes,
    defaultBarcodeFormat = defaultBarcodeFormat,
    cardNumberRule = cardNumberRule,
    frequentlyAdded = frequentlyAdded,
    updatedAt = updatedAt,
    logo = logo,
    logoStyle = logoStyle.takeIf { logo != null },
    logoTint = logoTint.takeIf { logo != null },
    logoOutline = logo != null && logoOutline == true,
)

private fun ArchivedStore.toEntity(id: String, logo: String?) = StoreEntity(
    id = id,
    name = name,
    color = color,
    logo = logo,
    aliases = aliases,
    countryCodes = countryCodes,
    defaultBarcodeFormat = defaultBarcodeFormat,
    cardNumberRule = cardNumberRule,
    frequentlyAdded = frequentlyAdded,
    isCustom = custom,
    updatedAt = updatedAt,
    // As the store DAO writes a treatment: null throughout is As is, and no logo is drawn As is.
    logoStyle = logoStyle.takeIf { logo != null },
    logoTint = logoTint.takeIf { logo != null },
    logoOutline = (logo != null && logoOutline).takeIf { it },
)

private fun LoyaltyCardEntity.toArchived(front: String?, back: String?) = ArchivedCard(
    id = id,
    storeId = storeId,
    label = label,
    number = number,
    scannedFormat = scannedFormat,
    barcodeFormat = barcodeFormat,
    createdAt = createdAt,
    lastUsedAt = lastUsedAt,
    useCount = useCount,
    note = note,
    frontPhoto = front,
    backPhoto = back,
    showPhotoOnList = showPhotoOnList,
    showPhotoOnWidget = showPhotoOnWidget,
    updatedAt = updatedAt,
)

private fun ArchivedCard.toEntity(storeId: String, front: String?, back: String?) = LoyaltyCardEntity(
    id = id,
    storeId = storeId,
    label = label,
    number = number,
    scannedFormat = scannedFormat,
    barcodeFormat = barcodeFormat,
    createdAt = createdAt,
    lastUsedAt = lastUsedAt,
    useCount = useCount,
    note = note,
    frontPhotoPath = front,
    backPhotoPath = back,
    showPhotoOnList = showPhotoOnList,
    showPhotoOnWidget = showPhotoOnWidget,
    updatedAt = updatedAt,
)
