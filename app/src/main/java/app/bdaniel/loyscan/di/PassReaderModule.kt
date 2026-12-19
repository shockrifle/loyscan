package app.bdaniel.loyscan.di

import app.bdaniel.loyscan.data.pass.ContentPassReader
import app.bdaniel.loyscan.data.pass.PassReader
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PassReaderModule {

    @Binds
    abstract fun bindPassReader(impl: ContentPassReader): PassReader
}
