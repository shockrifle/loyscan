package app.bdaniel.loyscan

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app's ID comes from a domain the project holds (#323): the reverse of bdaniel.app. It is permanent once the app is
 * on Play. wiki/decisions/2026-12-18-app-id-from-our-own-domain.md
 */
@RunWith(AndroidJUnit4::class)
class AppIdTest {

    @Test
    fun theApp_isKnownToAndroidByItsOwnDomainsId() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertThat(context.packageName).isEqualTo("app.bdaniel.loyscan")
        assertThat(BuildConfig.APPLICATION_ID).isEqualTo("app.bdaniel.loyscan")
    }
}
