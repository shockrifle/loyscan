package app.bdaniel.loyscan.di

import app.bdaniel.loyscan.ui.scanner.PictureReader
import app.bdaniel.loyscan.ui.scanner.ZxingCppPictureReader
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PictureReaderModule {

    @Binds
    abstract fun bindPictureReader(impl: ZxingCppPictureReader): PictureReader
}
