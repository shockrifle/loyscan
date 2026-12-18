package app.bdaniel.loyscan.di

import android.content.Context
import coil.EventListener
import coil.ImageLoader
import app.bdaniel.loyscan.data.photos.FileCardPhotos
import app.bdaniel.loyscan.ui.CardPhotoMapper
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import timber.log.Timber
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ImageLoaderModule {

    @Provides
    @Singleton
    fun provideImageLoader(
        @ApplicationContext context: Context,
        photos: FileCardPhotos,
    ): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(CardPhotoMapper(photos))
            }
            .eventListener(object : EventListener {
                override fun onError(request: coil.request.ImageRequest, result: coil.request.ErrorResult) {
                    Timber.w(result.throwable, "Image loading failed for: ${request.data}")
                }
            })
            .build()
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ImageLoaderEntryPoint {
    fun getImageLoader(): ImageLoader
}
