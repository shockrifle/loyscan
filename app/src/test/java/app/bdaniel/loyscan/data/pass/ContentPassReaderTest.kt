package app.bdaniel.loyscan.data.pass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.photos.FileCardPhotos
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import app.bdaniel.loyscan.testing.aBundle
import app.bdaniel.loyscan.testing.aPassFile
import app.bdaniel.loyscan.testing.aPassOf
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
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

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val uri = Uri.parse("content://downloads/my_downloads/7")

    /** The logos [storeLogo] was handed, in order, as text: a test's logo bytes are made-up text. */
    private val logosTried = mutableListOf<String>()

    private fun TestScope.reader(
        storeLogo: suspend (ByteArray) -> String = { throw IOException("Not a picture") },
        open: suspend (Uri) -> InputStream?,
    ) = ContentPassReader(
        open,
        languages = { emptyList() },
        storeLogo = { logosTried += it.decodeToString(); storeLogo(it) },
        ioContext = StandardTestDispatcher(testScheduler),
    )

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
            storeLogo = { error("no logo") }, ioContext = StandardTestDispatcher(testScheduler)).read(uri)

        assertThat((scan as PassScan.Found).details.label).isEqualTo("Kártya")
    }

    @Test
    @Config(qualifiers = "hu-rHU")
    fun theAppsReader_readsInThePhonesLanguages() = runBlocking { // the injected constructor, as Hilt builds it
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(passWithTranslations()))

        val scan = ContentPassReader(context, FileCardPhotos(temporaryFolder.root, context.contentResolver)).read(uri)

        assertThat((scan as PassScan.Found).details.label).isEqualTo("Kártya")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theAppsReader_storesThePassesLogo_asASquareLogo() = runBlocking { // #22 slice 3, as Hilt builds it
        val context = ApplicationProvider.getApplicationContext<Context>()
        val logo = ByteArrayOutputStream().also { bytes ->
            Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
                .compress(Bitmap.CompressFormat.PNG, 100, bytes)
        }.toByteArray()
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(aPassFile(after = listOf("logo.png" to logo))))
        val photos = FileCardPhotos(temporaryFolder.root, context.contentResolver)

        val scan = ContentPassReader(context, photos).read(uri)

        val stored = BitmapFactory.decodeFile(photos.file((scan as PassScan.Found).details.logo!!).path)
        assertThat(stored.width to stored.height).isEqualTo(40 to 40)
        assertThat(stored.getPixel(20, 20)).isEqualTo(Color.RED)
    }

    @Test
    fun theFirstLogoThatStores_isTheDetailsLogo() = runTest { // #22 slice 3: @3x, @2x, then the plain one
        val file = aPassFile(after = listOf("logo.png" to "1x".toByteArray(), "logo@3x.png" to "3x".toByteArray(), "logo@2x.png" to "2x".toByteArray()))

        val scan = reader(storeLogo = { if (it.decodeToString() == "3x") throw IOException("Not a picture") else "stored-${it.decodeToString()}" }) {
            ByteArrayInputStream(file)
        }.read(uri)

        assertThat(scan).isEqualTo(PassScan.Found(ScannedBarcode("123", BarcodeFormat.CODE_128), PassDetails(logo = "stored-2x")))
        assertThat(logosTried).containsExactly("3x", "2x").inOrder()
    }

    @Test
    fun aPassWhoseLogosDontStore_hasNoLogo_andIsStillRead() = runTest { // #22 slice 3
        val file = aPassFile(after = listOf("logo@2x.png" to "2x".toByteArray(), "logo.png" to "1x".toByteArray()))

        val scan = reader { ByteArrayInputStream(file) }.read(uri)

        assertThat(scan).isEqualTo(PassScan.Found(ScannedBarcode("123", BarcodeFormat.CODE_128)))
        assertThat(logosTried).containsExactly("2x", "1x").inOrder()
    }

    @Test
    fun aPassWithoutABarcode_stillGetsItsLogo() = runTest { // #22 slice 3: "Enter the number by hand" carries it
        val file = aPassFile("""{"description":"Rewards"}""", after = listOf("logo.png" to "1x".toByteArray()))

        val scan = reader(storeLogo = { "stored" }) { ByteArrayInputStream(file) }.read(uri)

        assertThat(scan).isEqualTo(PassScan.NoBarcode(PassDetails(label = "Rewards", logo = "stored")))
    }

    @Test
    fun aFileThatIsNotAPass_storesNoLogo() = runTest { // #22 slice 3
        val file = aPassFile(passJson = null, after = listOf("logo.png" to "1x".toByteArray()))

        val scan = reader(storeLogo = { "stored" }) { ByteArrayInputStream(file) }.read(uri)

        assertThat(scan).isEqualTo(PassScan.NotAPass)
        assertThat(logosTried).isEmpty()
    }

    @Test
    fun eachOfABundlesPasses_getsItsOwnLogo() = runTest { // #22 slice 4: every listed pass's, before one is picked
        val file = aBundle(
            "a.pkpass" to aPassOf("1", files = listOf("logo.png" to "a".toByteArray())),
            "b.pkpass" to aPassOf(null, """"description":"Rewards"""", files = listOf("logo.png" to "b".toByteArray())),
            "c.pkpass" to aPassOf("3", files = listOf("logo.png" to "not a picture".toByteArray())),
        )

        val scan = reader(storeLogo = { if (it.decodeToString() == "not a picture") throw IOException("Not a picture") else "stored-${it.decodeToString()}" }) {
            ByteArrayInputStream(file)
        }.read(uri)

        assertThat(scan).isEqualTo(
            PassScan.Bundle(
                listOf(
                    BundledPass(ScannedBarcode("1", BarcodeFormat.CODE_128), PassDetails(logo = "stored-a")),
                    BundledPass(null, PassDetails(label = "Rewards", logo = "stored-b")),
                    BundledPass(ScannedBarcode("3", BarcodeFormat.CODE_128), PassDetails()),
                ),
            ),
        )
        assertThat(logosTried).containsExactly("a", "b", "not a picture").inOrder()
    }

    @Test
    fun aBundleOfOnePass_storesItsLogo_asASinglePass() = runTest { // #22 slice 4
        val file = aBundle("a.pkpass" to aPassOf("1", files = listOf("logo.png" to "a".toByteArray())))

        val scan = reader(storeLogo = { "stored" }) { ByteArrayInputStream(file) }.read(uri)

        assertThat(scan).isEqualTo(PassScan.Found(ScannedBarcode("1", BarcodeFormat.CODE_128), PassDetails(logo = "stored")))
        assertThat(logosTried).containsExactly("a")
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
    fun aBundleWhosePassesTakeOver30SecondsTogether_isTimedOut() = runTest { // #22 slice 4: one limit for the whole bundle
        val file = aBundle(*(1..3).map { "p$it.pkpass" to aPassOf("$it", files = listOf("logo.png" to "$it".toByteArray())) }.toTypedArray())

        val scan = reader(storeLogo = { delay(11.seconds); "stored" }) { ByteArrayInputStream(file) }.read(uri)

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
