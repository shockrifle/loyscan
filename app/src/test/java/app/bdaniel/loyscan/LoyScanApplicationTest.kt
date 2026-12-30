package app.bdaniel.loyscan

import android.app.Application
import android.app.Instrumentation
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.widget.glance.CardWidget
import app.bdaniel.loyscan.widget.glance.GlanceCardWidgetRefresher
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * What a process does with no screen open. Android 16 may start [LoyScanApplication] for a backup or a restore, while the
 * database's files are copied or replaced (#319). Robolectric's own application is a plain one, so that the widget is
 * placed before the only [LoyScanApplication] starts.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class LoyScanApplicationTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun startedAlone_withAWidgetPlaced_leavesTheDatabaseClosed() {
        placeAWidget()
        val database = context.getDatabasePath("loyscan.db")
        assertThat(database.exists()).isFalse()

        startLoyScan()

        // The widget's updater runs on a background thread. Started here, as until #319, it made the file in under 0.5 s.
        val end = System.nanoTime() + 3_000_000_000
        while (System.nanoTime() < end && !database.exists()) Thread.sleep(20)
        assertThat(database.exists()).isFalse()
    }

    private fun startLoyScan() {
        lateinit var app: Application
        val base = object : ContextWrapper(context) { // Hilt looks for its components on the application context
            override fun getApplicationContext(): Context = app
        }
        app = Instrumentation.newApplication(LoyScanApplication::class.java, base)
        app.onCreate()
    }

    /**
     * A widget as Glance sees one. Glance lists its receivers once per JVM: asked while no provider was installed, as in any
     * earlier test that opens the app, it keeps an empty list. A receiver adds itself to it on any widget event; another
     * widget's removal is one that draws nothing, so nothing here reads the cards.
     */
    private fun placeAWidget() {
        assertThat(hasWidget()).isFalse()
        val provider = ComponentName(context, PlacedCardWidgetReceiver::class.java)
        val manager = AppWidgetManager.getInstance(context)
        shadowOf(manager).addInstalledProvider(AppWidgetProviderInfo().apply { this.provider = provider })
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        assertThat(manager.bindAppWidgetIdIfAllowed(1, provider)).isTrue()
        val removal = IntentFilter(AppWidgetManager.ACTION_APPWIDGET_DELETED)
        ContextCompat.registerReceiver(context, PlacedCardWidgetReceiver(), removal, ContextCompat.RECEIVER_NOT_EXPORTED)
        context.sendBroadcast(
            Intent(AppWidgetManager.ACTION_APPWIDGET_DELETED)
                .setPackage(context.packageName)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 2)
        )

        val end = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < end && !hasWidget()) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertThat(hasWidget()).isTrue()
    }

    private fun hasWidget() = runBlocking { GlanceCardWidgetRefresher(context).hasWidget() }
}

/** Top-level, because Glance builds the component from the class's canonical name, which a nested class's doesn't match. */
private class PlacedCardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CardWidget()
}
