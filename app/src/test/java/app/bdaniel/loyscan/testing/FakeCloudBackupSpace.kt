package app.bdaniel.loyscan.testing

import app.bdaniel.loyscan.data.backup.CloudBackupSpace
import kotlinx.coroutines.CompletableDeferred

/** A [CloudBackupSpace] that leaves out as many photos as [leftOut] says, once [gate] (when set) opens. */
class FakeCloudBackupSpace(var leftOut: Int = 0) : CloudBackupSpace {
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun photosLeftOut(): Int {
        gate?.await()
        return leftOut
    }
}
