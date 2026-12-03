package com.bdaniel.loyscan.testing

import android.net.Uri
import com.bdaniel.loyscan.data.device.Documents
import kotlinx.coroutines.CompletableDeferred
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Documents the user picked, in memory: [contents] per Uri, set when a written document is closed. */
class FakeDocuments : Documents {

    val contents = mutableMapOf<Uri, ByteArray>()

    /** Completes for a Uri once a document written to it is closed. */
    val closed = mutableMapOf<Uri, CompletableDeferred<Unit>>()

    /** When set, opening a document throws it, as a provider that refuses does. */
    var failure: IOException? = null

    override fun openInput(uri: Uri): InputStream {
        failure?.let { throw it }
        return contents[uri]?.inputStream() ?: throw FileNotFoundException(uri.toString())
    }

    override fun openOutput(uri: Uri): OutputStream {
        failure?.let { throw it }
        val done = closed.getOrPut(uri) { CompletableDeferred() }
        return object : ByteArrayOutputStream() {
            override fun close() {
                contents[uri] = toByteArray()
                done.complete(Unit)
            }
        }
    }
}
