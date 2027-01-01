package app.bdaniel.loyscan.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import app.bdaniel.loyscan.di.DatabaseModule
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * A database Android is restoring, kept beside the one in use until LoyScan's next start (#367). Android 16+ can run a
 * restore in the full app's process, where a placed widget opens the database at any moment: opened between two restored
 * files, or as they are replaced, it could cost the restored cards.
 *
 * The backup agent puts the files in [arriving] and calls [finish] after the last one. The process then ends: Android
 * ends it nearly always, the agent otherwise. [takeOver] puts the files in place, and must run before anything opens the
 * database. A restore that broke off is never finished, so its files are never opened.
 */
class RestoredDatabase(private val inUse: File, filesDir: File) {

    // Under filesDir, by its canonical path: Android silently drops a restored file whose path doesn't start with one the
    // rules files allow, and it compares them as text. An app's own /data/user/0/... is /data/data/... there.
    private val arriving = File(filesDir.canonicalFile, "restored_database.partial")
    private val finished = File(filesDir, "restored_database")

    /** What this restore brings of the database: each file's name and size. */
    private val expected = mutableMapOf<String, Long>()

    /** Where the restored file [name] of the database, [size] bytes long, goes, in place of its own folder. */
    fun fileFor(name: String, size: Long): File = synchronized(LOCK) {
        if (expected.isEmpty()) deleteUnfinished() // a broken restore's files aren't this one's
        expected[name] = size
        arriving.mkdirs()
        File(arriving, name)
    }

    /**
     * The restore has delivered everything: what it brought is the database from LoyScan's next start on. One that
     * brought no database leaves the one in use alone, and doesn't finish an earlier restore that broke off. Nor does one
     * with a file that isn't all there: Android goes on after a file it couldn't write, for want of space, and the
     * database and its write-ahead file are only good together. Returns whether a database waits for the next start.
     */
    fun finish(): Boolean = synchronized(LOCK) {
        if (expected.isEmpty()) return false
        val whole = inUse.name in expected && expected.all { (name, size) -> File(arriving, name).length() == size }
        expected.clear()
        if (!whole) {
            deleteUnfinished()
            return false
        }
        finished.deleteRecursively() // an earlier restore's, never opened
        move(arriving, finished)
        return true
    }

    /**
     * Puts a finished restore's database in place of the one in use, which nothing may have open. Cut off at any point,
     * it goes on where it stopped: the database itself moves first, and once it has, nothing in use is deleted again. A
     * failure is thrown, so LoyScan never starts with an empty database while the restored one waits.
     */
    fun takeOver(): Unit = synchronized(LOCK) {
        if (!finished.exists()) return
        val database = File(finished, inUse.name)
        if (database.exists()) {
            SQLiteDatabase.deleteDatabase(inUse) // with its write-ahead file, which would be applied to the restored one (#319)
            move(database, inUse)
        }
        finished.listFiles().orEmpty().forEach { move(it, File(inUse.parentFile, it.name)) }
        finished.deleteRecursively()
    }

    /** Deletes what a restore that broke off left. Not while one is running. */
    fun deleteUnfinished() {
        arriving.deleteRecursively()
    }

    private fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        Files.move(from.toPath(), to.toPath(), REPLACE_EXISTING)
    }

    companion object {
        /** The app and the backup agent can share a process, each with its own instance, on different threads. */
        private val LOCK = Any()

        fun of(context: Context) = RestoredDatabase(context.getDatabasePath(DatabaseModule.DATABASE_NAME), context.filesDir)
    }
}
