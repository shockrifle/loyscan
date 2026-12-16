package com.bdaniel.loyscan.data.backup

/** Whether everything fits in the backup to the user's Google account (#24). */
fun interface CloudBackupSpace {

    /** How many of the cards' photos a backup made now would leave out. */
    suspend fun photosLeftOut(): Int
}
