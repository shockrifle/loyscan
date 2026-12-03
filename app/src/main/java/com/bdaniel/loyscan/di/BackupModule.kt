package com.bdaniel.loyscan.di

import com.bdaniel.loyscan.data.backup.Backup
import com.bdaniel.loyscan.data.backup.RoomBackup
import com.bdaniel.loyscan.data.device.ContentResolverDocuments
import com.bdaniel.loyscan.data.device.Documents
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The backup archive (#19) and the documents the user picks for it. */
@Module
@InstallIn(SingletonComponent::class)
abstract class BackupModule {

    @Binds
    abstract fun bindBackup(impl: RoomBackup): Backup

    @Binds
    abstract fun bindDocuments(impl: ContentResolverDocuments): Documents
}
