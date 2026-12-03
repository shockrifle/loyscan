package com.bdaniel.loyscan.data.backup

import java.io.InputStream
import java.io.OutputStream

/**
 * The user's own backup of their cards (#19): one archive file they keep where they like, and import on this or another
 * phone. The format and the import rules: `wiki/decisions/2026-12-03-card-backup-archive.md`. ViewModels depend on this;
 * tests swap in a fake.
 */
interface Backup {

    /** Writes every card, every custom store and the catalogue stores the archive needs (#19) to [to] as one archive. */
    suspend fun export(to: OutputStream)

    /**
     * Adds the cards of the archive read from [from] (#19). Never overwrites: a card or store already on the phone stays as
     * it is. All or nothing: a file it refuses, a failure or a cancel adds no row, and the files it copied in are deleted
     * (after a failure as it commits, the photo sweep deletes them later).
     */
    suspend fun import(from: InputStream): ImportResult
}

/** What an [Backup.import] did. */
sealed interface ImportResult {
    /** [added] cards are new; [alreadyHere] were on the phone already and were skipped. */
    data class Imported(val added: Int, val alreadyHere: Int) : ImportResult

    /** The archive was written by a newer LoyScan, in a format this one can't read. Nothing was imported. */
    data object NewerVersion : ImportResult

    /** The file isn't a LoyScan archive, or is a damaged one. Nothing was imported. */
    data object NotAnArchive : ImportResult
}
