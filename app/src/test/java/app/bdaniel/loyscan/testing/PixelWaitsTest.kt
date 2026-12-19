package app.bdaniel.loyscan.testing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * [pixelOnceDrawn] on a real box whose colour another thread changes, as Coil delivers a loaded logo from off the main
 * thread (#330).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, for the pixels
class PixelWaitsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val colour = mutableStateOf(Color.Red)

    private fun centre(map: androidx.compose.ui.graphics.PixelMap) = map[map.width / 2, map.height / 2]

    @Test
    fun aPixelDrawnLater_isWaitedFor() {
        setBox()
        val released = CountDownLatch(1)
        thread { released.await(); Thread.sleep(200); colour.value = Color.White }

        // Captured at once, the box is still red: the case races.
        assertThat(centre(composeRule.onNodeWithTag(BOX).captureToImage().toPixelMap())).isEqualTo(Color.Red)
        released.countDown()

        assertThat(composeRule.pixelOnceDrawn(hasTestTag(BOX), Color.White, ::centre)).isEqualTo(Color.White)
    }

    @Test
    fun aNodeShownLater_isWaitedFor() { // a screen's content can come after its first frame
        val shown = mutableStateOf(false)
        composeRule.setContent {
            val isShown by shown
            if (isShown) Box(Modifier.size(20.dp).testTag(BOX).background(Color.White))
        }
        thread { Thread.sleep(200); shown.value = true }

        assertThat(composeRule.pixelOnceDrawn(hasTestTag(BOX), Color.White, ::centre)).isEqualTo(Color.White)
    }

    @Test
    fun aPixelNeverDrawn_isReturnedAsLastRead_afterTheTimeout() { // waits WAIT_TIMEOUT_MS
        setBox()

        assertThat(composeRule.pixelOnceDrawn(hasTestTag(BOX), Color.White, ::centre)).isEqualTo(Color.Red)
    }

    private fun setBox() {
        composeRule.setContent {
            val drawn by colour
            Box(Modifier.size(20.dp).testTag(BOX).background(drawn))
        }
    }

    private companion object {
        const val BOX = "box"
    }
}
