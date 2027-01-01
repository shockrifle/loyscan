package app.bdaniel.loyscan

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

/**
 * Opens nothing on start: Android 16+ can start it for a backup, while the database is being copied (#319). What follows
 * the cards starts with [MainActivity] or the widget.
 */
@HiltAndroidApp
class LoyScanApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
    }
}
