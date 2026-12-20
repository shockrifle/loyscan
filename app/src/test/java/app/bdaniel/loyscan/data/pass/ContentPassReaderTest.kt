package app.bdaniel.loyscan.data.pass

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import app.bdaniel.loyscan.testing.aPassFile
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import kotlin.time.Duration.Companion.seconds

/**
 * Opening a Wallet pass behind a `content://` URI (#22), with the provider replaced. Robolectric for [Uri]. The read runs
 * on the test scheduler, so its timeout is in virtual time.
 */
@RunWith(AndroidJUnit4::class)
class ContentPassReaderTest {

    private val uri = Uri.parse("content://downloads/my_downloads/7")

    private fun TestScope.reader(open: suspend (Uri) -> InputStream?) =
        ContentPassReader(open, languages = { emptyList() }, ioContext = StandardTestDispatcher(testScheduler))

    @Test
    fun aReadablePass_isFound_andItsStreamClosed() = runTest {
        val opened = mutableListOf<Uri>()
        var closed = false
        val stream = object : ByteArrayInputStream(aPassFile()) {
            override fun close() {
                closed = true
            }
        }

        val scan = reader { opened += it; stream }.read(uri)

        assertThat(scan).isEqualTo(PassScan.Found(ScannedBarcode("123", BarcodeFormat.CODE_128)))
        assertThat(opened).containsExactly(uri)
        assertThat(closed).isTrue()
    }

    @Test
    fun theLanguagesPassedIn_pickThePassesTranslation() = runTest { // #22 slice 2
        val file = passWithTranslations()

        val scan = ContentPassReader({ ByteArrayInputStream(file) }, languages = { listOf("hu-HU") },
            ioContext = StandardTestDispatcher(testScheduler)).read(uri)

        assertThat((scan as PassScan.Found).details.label).isEqualTo("Kártya")
    }

    @Test
    @Config(qualifiers = "hu-rHU")
    fun theAppsReader_readsInThePhonesLanguages() = runBlocking { // the injected constructor, as Hilt builds it
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(passWithTranslations()))

        val scan = ContentPassReader(context).read(uri)

        assertThat((scan as PassScan.Found).details.label).isEqualTo("Kártya")
    }

    private fun passWithTranslations() = aPassFile(
        """{"barcode":{"format":"PKBarcodeFormatQR","message":"1"},"description":"DESC"}""",
        after = listOf(
            "en.lproj/pass.strings" to """"DESC" = "Card";""".toByteArray(),
            "hu.lproj/pass.strings" to """"DESC" = "Kártya";""".toByteArray(),
        ),
    )

    @Test
    fun aFileThatIsNotAPass_isNotAPass() = runTest {
        val scan = reader { ByteArrayInputStream("hello".toByteArray()) }.read(uri)

        assertThat(scan).isEqualTo(PassScan.NotAPass)
    }

    @Test
    fun aProviderWithNoStream_isUnreadable() = runTest {
        assertThat(reader { null }.read(uri)).isEqualTo(PassScan.Unreadable)
    }

    @Test
    fun aMissingFile_isUnreadable() = runTest {
        assertThat(reader { throw FileNotFoundException("gone") }.read(uri)).isEqualTo(PassScan.Unreadable)
    }

    @Test
    fun aGrantThatIsGone_isUnreadable() = runTest { // the provider throws a SecurityException
        assertThat(reader { throw SecurityException("no grant") }.read(uri)).isEqualTo(PassScan.Unreadable)
    }

    @Test
    fun aReadFailingMidway_isUnreadable_notNotAPass() = runTest {
        val file = aPassFile()
        val failing = object : InputStream() {
            var position = 0
            override fun read(): Int = if (position < file.size / 2) file[position++].toInt() and 0xFF
            else throw IOException("Network dropped")
        }

        assertThat(reader { failing }.read(uri)).isEqualTo(PassScan.Unreadable)
    }

    @Test
    fun aPassThatDoesNotOpenIn30Seconds_isTimedOut() = runTest { // as a shared picture (#81): a file on a slow network
        val download = CompletableDeferred<Unit>()

        val scan = reader { download.await(); ByteArrayInputStream(aPassFile()) }.read(uri)

        assertThat(scan).isEqualTo(PassScan.TimedOut)
        assertThat(currentTime).isEqualTo(30.seconds.inWholeMilliseconds)
    }

    @Test
    fun leavingWhileThePassIsOpened_cancelsTheRead() = runTest { // not swallowed as Unreadable
        val download = CompletableDeferred<Unit>()
        var scan: PassScan? = null
        val job = launch { scan = reader { download.await(); ByteArrayInputStream(aPassFile()) }.read(uri) }
        runCurrent()

        job.cancel()
        job.join()
        download.complete(Unit)
        runCurrent()

        assertThat(scan).isNull()
        assertThat(job.isCancelled).isTrue()
    }
}
