package app.bdaniel.loyscan

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.testing.REPO_ROOT
import app.bdaniel.loyscan.testing.adaptiveLayers
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import kotlin.math.abs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The app's ID comes from a domain the project holds (#323): the reverse of bdaniel.app. It is permanent once the app is
 * on Play. wiki/decisions/2026-12-18-app-id-from-our-own-domain.md
 *
 * The debug build is a different app beside the release (#322): its own ID, name, teal icon and version. JVM tests run on
 * debug, so this is debug's row of the table; release's is checked on its APK by check-release-build.sh, and smoke's by
 * MinifiedAppSmokeTest. wiki/decisions/2026-12-18-debug-installs-beside-release.md
 */
@RunWith(AndroidJUnit4::class)
class AppIdTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun theDebugApp_isKnownToAndroidByTheReleaseIdPlusDebug() {
        assertThat(context.packageName).isEqualTo("app.bdaniel.loyscan.debug")
        assertThat(BuildConfig.APPLICATION_ID).isEqualTo("app.bdaniel.loyscan.debug")
    }

    @Test
    fun theDebugApp_itsLauncherEntry_andItsShareEntry_areNamedLoyScanDebug() {
        val packageManager = context.packageManager

        assertThat(context.applicationInfo.loadLabel(packageManager).toString()).isEqualTo("LoyScan Debug")
        listOf(MainActivity::class.java, ShareActivity::class.java).forEach { activity ->
            val info = packageManager.getActivityInfo(ComponentName(context, activity), 0)
            assertWithMessage(activity.simpleName).that(info.loadLabel(packageManager).toString()).isEqualTo("LoyScan Debug")
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theDebugAppsIcon_isTheLauncherIconOnTeal() {
        val icon = context.applicationInfo.icon
        val layers = context.adaptiveLayers(icon)
        val real = context.adaptiveLayers(R.mipmap.ic_launcher)

        assertThat(layers["foreground"]).isEqualTo(real["foreground"])
        assertThat(layers["monochrome"]).isEqualTo(real["monochrome"])
        val background = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        context.getDrawable(layers.getValue("background"))!!.apply { setBounds(0, 0, SIZE, SIZE) }.draw(Canvas(background))
        val centre = background.getPixel(SIZE / 2, SIZE / 2)
        assertWithMessage("background #%s", Integer.toHexString(centre)).that(
            maxOf(abs(Color.red(centre) - 0x00), abs(Color.green(centre) - 0x69), abs(Color.blue(centre) - 0x5C)),
        ).isAtMost(2)
    }

    @Test
    fun theDebugAppsVersion_isTheReleaseVersionPlusDebug() {
        val declared = File(REPO_ROOT, "gradle.properties").readLines()
            .single { it.startsWith("loyscan.versionName=") }.substringAfter('=').trim()

        assertThat(BuildConfig.VERSION_NAME).isEqualTo("$declared-debug")
    }

    private companion object {
        const val SIZE = 108
    }
}
