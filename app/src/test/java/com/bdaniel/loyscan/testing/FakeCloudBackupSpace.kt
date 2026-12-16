package com.bdaniel.loyscan.testing

import com.bdaniel.loyscan.data.backup.CloudBackupSpace

/** A [CloudBackupSpace] that leaves out as many photos as [leftOut] says when asked. */
class FakeCloudBackupSpace(var leftOut: Int = 0) : CloudBackupSpace {
    override suspend fun photosLeftOut(): Int = leftOut
}
