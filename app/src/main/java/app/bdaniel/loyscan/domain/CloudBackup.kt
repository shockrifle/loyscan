package app.bdaniel.loyscan.domain

/**
 * Whether LoyScan's data goes into Android's backup to the user's Google account (#24). [TURNED_OFF] is told apart from
 * [NEVER_ON]: only a user who had it on has a copy there to overwrite.
 */
enum class CloudBackup { NEVER_ON, ON, TURNED_OFF }
