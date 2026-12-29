package app.bdaniel.loyscan.widget.glance

import android.content.Context
import app.bdaniel.loyscan.data.photos.FileCardPhotos
import app.bdaniel.loyscan.widget.WidgetPictures
import app.bdaniel.loyscan.widget.widgetLogoBoxPx
import app.bdaniel.loyscan.widget.widgetPhotoBoxPx
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * The widget's pictures, store logos (#181) and front photos, one for the app, so a picture is decoded once however often
 * the widget redraws. Only the widget asks for it, on a real home screen, so it sits with the Glance glue.
 */
@Module
@InstallIn(SingletonComponent::class)
object WidgetPicturesModule {

    @Provides
    @Singleton
    fun provideWidgetPictures(photos: FileCardPhotos, @ApplicationContext context: Context): WidgetPictures =
        context.resources.displayMetrics.density.let { density ->
            WidgetPictures(photos::file, logoBox = widgetLogoBoxPx(density), photoBox = widgetPhotoBoxPx(density))
        }
}
