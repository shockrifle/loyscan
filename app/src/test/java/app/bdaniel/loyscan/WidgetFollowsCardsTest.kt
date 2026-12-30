package app.bdaniel.loyscan

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.di.WidgetModule
import app.bdaniel.loyscan.di.WidgetScope
import app.bdaniel.loyscan.testing.FakeCardWidgetRefresher
import app.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import app.bdaniel.loyscan.testing.aLoyaltyCardEntity
import app.bdaniel.loyscan.testing.aStoreEntity
import app.bdaniel.loyscan.widget.CardWidgetRefresher
import app.bdaniel.loyscan.widget.glance.CardWidgetReceiver
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import javax.inject.Inject

/**
 * What starts the placed widget's following of the cards (#11, #319): a LoyScan screen, or the widget's own update. Not
 * the process: `LoyScanApplicationTest`. Real Hilt and Room; `HiltTestApplication` starts nothing itself.
 */
@HiltAndroidTest
@UninstallModules(WidgetModule::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
@RunWith(AndroidJUnit4::class)
class WidgetFollowsCardsTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    private val widget = FakeCardWidgetRefresher(hasWidget = true)

    @BindValue
    @JvmField
    val refresher: CardWidgetRefresher = widget

    /** The app's scope is never cancelled; this one is, so nothing goes on reading the test's closed database. */
    @BindValue
    @WidgetScope
    @JvmField
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Inject
    lateinit var db: AppDatabase

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() = hiltRule.inject()

    @After
    fun tearDown() {
        scenario?.close()
        scope.cancel()
    }

    @Test
    fun openingLoyScan_theWidgetFollowsTheCards() {
        scenario = ActivityScenario.launch(Intent(context, MainActivity::class.java))

        assertTheWidgetFollowsTheCards()
    }

    @Test
    fun aPictureShared_theWidgetFollowsTheCards() {
        scenario = ActivityScenario.launch(
            Intent(context, ShareActivity::class.java)
                .setAction(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://pictures/1"))
        )

        assertTheWidgetFollowsTheCards()
    }

    @Test
    fun theWidgetsOwnUpdate_withNoScreenOpen_theWidgetFollowsTheCards() {
        context.sendBroadcast(
            Intent(context, CardWidgetReceiver::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(1))
        )

        assertTheWidgetFollowsTheCards()
    }

    private fun assertTheWidgetFollowsTheCards() {
        waitForMoreRefreshesThan(0)
        val before = widget.refreshes
        runBlocking {
            db.storeDao().insert(aStoreEntity(name = "Test Store"))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(label = "New card"))
        }
        waitForMoreRefreshesThan(before)
    }

    private fun waitForMoreRefreshesThan(count: Int) = composeRule.waitUntil(WAIT_TIMEOUT_MS) {
        ShadowLooper.idleMainLooper()
        widget.refreshes > count
    }
}
