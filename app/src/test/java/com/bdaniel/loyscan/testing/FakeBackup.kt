package com.bdaniel.loyscan.testing

import com.bdaniel.loyscan.data.backup.Backup
import com.bdaniel.loyscan.data.backup.ImportResult
import kotlinx.coroutines.CompletableDeferred
import java.io.InputStream
import java.io.OutputStream

/** A [Backup] that writes [archive] on export and answers an import with [importResult]. */
class FakeBackup : Backup {

    /** What an export writes. */
    var archive: ByteArray = "ARCHIVE".toByteArray()

    /** What an import returns. */
    var importResult: ImportResult = ImportResult.Imported(added = 0, alreadyHere = 0)

    /** When set, an export or import throws it, as a failed write or a broken database does. */
    var failure: Exception? = null

    /** When set, an export or import suspends until it completes, as one in progress does. */
    var gate: CompletableDeferred<Unit>? = null

    /** The bytes each import read, in order. */
    val imported = mutableListOf<ByteArray>()

    var exports = 0
        private set

    override suspend fun export(to: OutputStream) {
        exports++
        gate?.await()
        failure?.let { throw it }
        to.write(archive)
    }

    override suspend fun import(from: InputStream): ImportResult {
        gate?.await()
        failure?.let { throw it }
        imported += from.readBytes()
        return importResult
    }
}
