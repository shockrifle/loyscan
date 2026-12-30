package app.bdaniel.loyscan

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

/**
 * Opens nothing on start: should Android start it for a backup or a restore, the database is being copied or replaced
 * (#319; the manifest asks Android not to). What follows the cards starts with [MainActivity] or the widget.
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
