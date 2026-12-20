package app.bdaniel.loyscan.data.pass

import android.content.Context
import android.net.Uri
import androidx.core.os.LocaleListCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Reads a Wallet pass shared to or opened with LoyScan (#22); [ContentPassReader] in the app, a fake in tests. */
fun interface PassReader {
    suspend fun read(uri: Uri): PassScan
}

/** How long opening and reading a pass may take before it is [PassScan.TimedOut]: as long as a shared picture (#81). */
internal val PASS_READ_TIMEOUT = 30.seconds

/**
 * Opens the pass behind a `content://` URI and reads it with [readPass], off the main thread. The file is only held
 * while it is read: never copied, stored or sent anywhere.
 *
 * Opening can wait on the network (a file in a cloud drive), and a provider's blocking read can't be interrupted, so
 * the read runs outside the caller's job and the caller stops waiting for it after [timeout]; a read still running
 * then finishes on its own and is dropped.
 */
class ContentPassReader(
    private val open: suspend (Uri) -> InputStream?,
    /** The phone's languages, most preferred first, as BCP 47 tags: the pass's texts are read in them (#22 slice 2). */
    private val languages: () -> List<String>,
    ioContext: CoroutineContext = Dispatchers.IO,
    private val timeout: Duration = PASS_READ_TIMEOUT,
) : PassReader {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        open = { uri -> context.contentResolver.openInputStream(uri) },
        // The phone's own list: LoyScan sets no language of its own, and has only English and Hungarian texts.
        languages = { LocaleListCompat.getDefault().toLanguageTags().split(',').filter(String::isNotEmpty) },
    )

    private val readScope = CoroutineScope(SupervisorJob() + ioContext)

    override suspend fun read(uri: Uri): PassScan {
        val scan = CompletableDeferred<PassScan>()
        readScope.launch { scan.complete(readNow(uri)) }
        return try {
            withTimeoutOrNull(timeout) { scan.await() } ?: run {
                Timber.w("Reading the pass took longer than %s", timeout)
                PassScan.TimedOut
            }
        } finally {
            scan.cancel() // nothing once it has completed
        }
    }

    private suspend fun readNow(uri: Uri): PassScan = try {
        open(uri)?.use { readPass(it, languages()) } ?: PassScan.Unreadable
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) { // missing, or the provider failed while it was read
        Timber.w(e, "Couldn't read the pass")
        PassScan.Unreadable
    } catch (e: RuntimeException) { // the grant is gone (SecurityException), or the provider failed some other way
        Timber.w(e, "Couldn't open the pass")
        PassScan.Unreadable
    }
}
