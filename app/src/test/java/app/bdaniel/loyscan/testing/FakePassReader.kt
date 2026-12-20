package app.bdaniel.loyscan.testing

import android.net.Uri
import app.bdaniel.loyscan.data.pass.PassReader
import app.bdaniel.loyscan.data.pass.PassScan
import kotlinx.coroutines.CompletableDeferred

/** A [PassReader] that answers [result] for every pass (#22); [gate], when set, holds a read back until it completes. */
class FakePassReader(var result: PassScan = PassScan.NoBarcode()) : PassReader {
    val reads = mutableListOf<Uri>()
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun read(uri: Uri): PassScan {
        reads += uri
        gate?.await()
        return result
    }
}
