package com.bdaniel.loyscan.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember

/** Opens the system picker to save a backup (#19) under [pick]'s suggested name. A fake in tests. */
@Stable
fun interface ExportPicker {
    fun pick(suggestedName: String)
}

/** Opens the system picker to choose a backup to import (#19). A fake in tests. */
@Stable
fun interface ImportPicker {
    fun pick()
}

private const val ZIP = "application/zip"

/**
 * Some providers type a zip as Windows does, or not at all, so a backup saved elsewhere is still offered; whether it is
 * one is the import's to say.
 */
private val IMPORT_TYPES = arrayOf(ZIP, "application/x-zip-compressed", "application/octet-stream")

/**
 * The system's "save as" picker for a zip. The app gets a grant for the one document picked, so it needs no storage
 * permission. [onPicked] gets `null` when the user cancels.
 */
@Composable
fun rememberExportPicker(onPicked: (Uri?) -> Unit): ExportPicker {
    val launcher = rememberLauncherForActivityResult(CreateDocument(ZIP), onPicked)
    return remember(launcher) { ExportPicker { launcher.launch(it) } }
}

/** The system's document picker for a backup to import, as [rememberExportPicker]. */
@Composable
fun rememberImportPicker(onPicked: (Uri?) -> Unit): ImportPicker {
    val launcher = rememberLauncherForActivityResult(OpenDocument(), onPicked)
    return remember(launcher) { ImportPicker { launcher.launch(IMPORT_TYPES) } }
}
