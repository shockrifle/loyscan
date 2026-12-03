package com.bdaniel.loyscan.data.device

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject

/** Documents the user picked in a system picker (#19: a backup archive). Blocking; a fake in tests. */
interface Documents {
    /** Opens [uri] to read. Throws an `IOException` (e.g. `FileNotFoundException`) when it can't. */
    fun openInput(uri: Uri): InputStream

    /** Opens [uri] to write it from the start: what it held before is gone. Throws an `IOException` when it can't. */
    fun openOutput(uri: Uri): OutputStream
}

/** [Documents] through the content resolver, which holds the grant the picker gave for the document. */
class ContentResolverDocuments @Inject constructor(@ApplicationContext private val context: Context) : Documents {

    override fun openInput(uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException("Can't open $uri")

    /** `"wt"`: plain `"w"` doesn't truncate on every provider, so a shorter backup would keep the old file's tail. */
    override fun openOutput(uri: Uri): OutputStream =
        context.contentResolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException("Can't open $uri")
}
