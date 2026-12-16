package com.bdaniel.loyscan.data.backup

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import timber.log.Timber
import java.io.File

/** What a backup to the user's Google account carries (#24): [files] in the order they go, and the photos that don't fit. */
data class CloudBackupPlan(val files: List<File>, val photosLeftOut: Int)

/**
 * Chooses the files of a backup to the user's Google account (#24). Android uploads nothing at all from an app over its
 * quota, so the cards come first: the [database] and the [preferences] always go, then the stores' logos, then the cards'
 * photos, the most recently used card's first, each while it still fits.
 *
 * It reads the database with plain SQLite, not Room: the backup agent runs it, and opening the app's database syncs the
 * catalogue and sweeps photos. Only files a row names go, so an abandoned pick stays out.
 */
class CloudBackupFiles(
    private val database: File,
    private val preferences: File,
    private val photoDirectory: File,
) {

    fun plan(quota: Long = GOOGLE_BACKUP_QUOTA): CloudBackupPlan {
        val files = (DATABASE_SUFFIXES.map { File(database.path + it) } + preferences).filterTo(mutableListOf()) { it.isFile }
        var left = quota - RESERVE - files.sumOf(::archivedSize)
        fun addIfItFits(file: File): Boolean = (archivedSize(file) <= left).also { fits ->
            if (fits) {
                files += file
                left -= archivedSize(file)
            }
        }

        val (logos, photos) = pictureNames()
        logos.mapNotNull(::picture).forEach(::addIfItFits)
        val photosLeftOut = photos.mapNotNull(::picture).count { !addIfItFits(it) }
        return CloudBackupPlan(files, photosLeftOut)
    }

    /** The stores' logos and the cards' photos, by name, in the order they go. None if the database can't be read. */
    private fun pictureNames(): Pair<List<String>, List<String>> {
        if (!database.isFile) return Pair(emptyList(), emptyList())
        return try {
            // The default error handler deletes a database it finds corrupt: this one leaves the user's file alone.
            SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY) { }.use { db ->
                Pair(db.names(LOGOS), db.names(PHOTOS))
            }
        } catch (e: SQLiteException) {
            Timber.w(e, "Couldn't read the photos' names; backing up without them")
            Pair(emptyList(), emptyList())
        }
    }

    private fun SQLiteDatabase.names(query: String): List<String> = rawQuery(query, null).use { row ->
        buildSet {
            while (row.moveToNext()) for (column in 0 until row.columnCount) row.getString(column)?.let(::add)
        }.toList()
    }

    /** The picture [name]'s file; `null` if it is missing, or if [name] isn't a plain file name. */
    private fun picture(name: String): File? = File(photoDirectory, name).takeIf { it.name == name && it.isFile }

    /** What [file] takes in the backup's tar archive: its content in whole blocks, and up to three header blocks. */
    private fun archivedSize(file: File): Long = (file.length() + TAR_BLOCK - 1) / TAR_BLOCK * TAR_BLOCK + 3 * TAR_BLOCK

    companion object {
        /** Android's limit for one app's backup: https://developer.android.com/identity/data/autobackup */
        const val GOOGLE_BACKUP_QUOTA = 25L * 1024 * 1024

        /** Left free for what Android adds to the archive itself, such as the app's manifest. */
        private const val RESERVE = 256L * 1024
        private const val TAR_BLOCK = 512L

        /** The database and what SQLite hasn't written into it yet; its `-shm` is only an index SQLite rebuilds. */
        private val DATABASE_SUFFIXES = listOf("", "-wal", "-journal")

        private const val LOGOS = "SELECT logo FROM stores WHERE logo IS NOT NULL ORDER BY id"

        // NULLs sort last in a descending order: a card never used comes after every used one.
        private const val PHOTOS = "SELECT frontPhotoPath, backPhotoPath FROM loyalty_cards ORDER BY lastUsedAt DESC, createdAt DESC, id"
    }
}
