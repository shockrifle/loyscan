package com.bdaniel.loyscan.data.device

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException

/** The documents the user picks for a backup (#19), through the real content resolver, on file Uris. */
@RunWith(AndroidJUnit4::class)
class ContentResolverDocumentsTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val documents = ContentResolverDocuments(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun aWrittenDocument_readsBack() {
        val uri = Uri.fromFile(File(temporaryFolder.root, "backup.zip"))

        documents.openOutput(uri).use { it.write(byteArrayOf(1, 2, 3)) }

        assertThat(documents.openInput(uri).use { it.readBytes() }).isEqualTo(byteArrayOf(1, 2, 3))
    }

    @Test
    fun writingOverALongerDocument_leavesOnlyTheNewBytes() { // plan critic: "w" doesn't truncate on every provider
        val file = temporaryFolder.newFile("backup.zip").apply { writeBytes(ByteArray(100) { 9 }) }
        val uri = Uri.fromFile(file)

        documents.openOutput(uri).use { it.write(byteArrayOf(1, 2, 3)) }

        assertThat(file.readBytes()).isEqualTo(byteArrayOf(1, 2, 3))
    }

    @Test
    fun aMissingDocument_throwsOnOpen() {
        val uri = Uri.fromFile(File(temporaryFolder.root, "gone.zip"))

        assertThrows(FileNotFoundException::class.java) { documents.openInput(uri) }
    }
}
