package com.bdaniel.loyscan.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bdaniel.loyscan.data.photos.PhotoCrop
import com.bdaniel.loyscan.di.CardPhotosModule
import com.bdaniel.loyscan.testing.WAIT_TIMEOUT_MS
import com.bdaniel.loyscan.testing.writeWidePng
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * The crop screen keeps what the user framed across a rotation or a process death (#100): the framed region is its
 * saved state, and the zoom and pan are rebuilt from it for the frame as laid out after the restore. Driven through
 * [PhotoCropScreen]'s `onConfirm`, on a real 2×1 picture staged where the app's image loader finds it.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp") // room for a tall stage, and a short one about half its size
class PhotoCropScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val restoration = StateRestorationTester(composeRule)
    private val confirmed = mutableListOf<PhotoCrop>()

    // The stage the screen is laid out in, read while composing, so a restore can lay it out at another size.
    private var stageWidth = 400
    private var stageHeight = 880

    @Before
    fun stageAPicture() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        File(context.filesDir, CardPhotosModule.PHOTO_DIRECTORY).resolve(STAGED).writeWidePng()
    }

    @Test
    fun withNoGesture_cropStoresTheCentredCoverOfThePicture() { // a guard: what the screen did before #100 too
        setScreen()

        crop()

        // A 2×1 picture covering a card-ratio frame: its height fills the frame, and the frame keeps the middle
        // 85.60 / 53.98 / 2 = 0.7929 of its width, 0.1035 cut off each side.
        assertCrop(confirmed.single(), left = 0.1035f, top = 0f, right = 0.8965f, bottom = 1f)
    }

    @Test
    fun aZoomAndPan_survivesARestore() { // #100
        setScreen()
        pinch(from = 20f, to = 120f)
        drag(Offset(-6f, 4f), steps = 8)
        crop()
        val framed = confirmed.last()

        restoration.emulateSavedInstanceStateRestore()
        waitForThePictureToCoverTheFrame()
        crop()

        assertThat(framed.right - framed.left).isLessThan(0.7f) // zoomed in
        assertThat(framed.left).isGreaterThan(0.1035f + 0.01f) // and panned off the centre
        assertCrop(confirmed.last(), framed.left, framed.top, framed.right, framed.bottom)
    }

    @Test
    fun aPanToTheEdge_survivesARestoreIntoAShortWideStage() { // #100: a rotation lays the frame out at another size
        setScreen()
        // Many small steps, so the pan builds up only if each step starts from the last one.
        drag(Offset(20f, 0f), steps = 40)
        crop()
        val tallFrame = frame()

        stageHeight = 250 // the stage of a phone held sideways, about half as big
        restoration.emulateSavedInstanceStateRestore()
        waitForThePictureToCoverTheFrame()
        crop()

        // Panned to the picture's left edge: the frame keeps its left 0.7929 (85.60 / 53.98 / 2), before and after.
        assertCrop(confirmed.first(), left = 0f, top = 0f, right = 0.7929f, bottom = 1f)
        assertThat(frame().width).isLessThan(tallFrame.width * 0.6f)
        assertCrop(confirmed.last(), left = 0f, top = 0f, right = 0.7929f, bottom = 1f)
    }

    @Test
    fun aLogoZoomedOutBelowCovering_survivesARestoreIntoAShortWideStage() { // #100, #151
        setScreen(aspectRatio = 1f, zoomOutToFit = true)
        pinch(from = 150f, to = 20f) // zoomed out until the wide picture fits the square frame
        drag(Offset(0f, 6f), steps = 6)
        crop()
        val framed = confirmed.last()

        stageHeight = 250
        restoration.emulateSavedInstanceStateRestore()
        waitForThePictureToCoverTheFrame()
        crop()

        assertThat(framed.isWithinPicture).isFalse() // the frame reaches past the picture: it really zoomed out
        assertCrop(confirmed.last(), framed.left, framed.top, framed.right, framed.bottom, tolerance = 0.01f)
    }

    private fun setScreen(aspectRatio: Float = CARD_ASPECT_RATIO, zoomOutToFit: Boolean = false) {
        restoration.setContent {
            Box(Modifier.size(stageWidth.dp, stageHeight.dp)) {
                PhotoCropScreen(
                    photo = STAGED,
                    description = PICTURE,
                    onConfirm = { confirmed += it },
                    onCancel = {},
                    aspectRatio = aspectRatio,
                    zoomOutToFit = zoomOutToFit,
                )
            }
        }
        waitForThePictureToCoverTheFrame()
    }

    /**
     * The picture has loaded and is laid out to cover the frame: until then it is shown at the frame's own size. Its
     * layout size, not its bounds, which the clipped stage cuts to the frame's width.
     */
    private fun waitForThePictureToCoverTheFrame() {
        composeRule.waitUntil(WAIT_TIMEOUT_MS) {
            ShadowLooper.idleMainLooper()
            val picture = composeRule.onNodeWithContentDescription(PICTURE).fetchSemanticsNode().size
            picture.width > frame().width * 1.1f
        }
    }

    private fun frame(): Rect = composeRule.onNodeWithTag(PHOTO_CROP_FRAME_TAG).fetchSemanticsNode().boundsInRoot

    private fun crop() = composeRule.onNodeWithText("Crop").performClick()

    /** Two fingers either side of the centre, moved from [from] to [to] px apart from it in small steps. */
    private fun pinch(from: Float, to: Float) = composeRule.onNodeWithTag(PHOTO_CROP_TAG).performTouchInput {
        down(0, center - Offset(from, 0f))
        down(1, center + Offset(from, 0f))
        val steps = 10
        for (step in 1..steps) {
            val apart = from + (to - from) * step / steps
            moveTo(0, center - Offset(apart, 0f))
            moveTo(1, center + Offset(apart, 0f))
        }
        up(0)
        up(1)
    }

    private fun drag(by: Offset, steps: Int) = composeRule.onNodeWithTag(PHOTO_CROP_TAG).performTouchInput {
        down(center)
        dragBy(by, steps)
        up()
    }

    private fun TouchInjectionScope.dragBy(by: Offset, steps: Int) = repeat(steps) { moveBy(by) }

    private fun assertCrop(crop: PhotoCrop, left: Float, top: Float, right: Float, bottom: Float, tolerance: Float = 0.002f) {
        assertThat(crop.left).isWithin(tolerance).of(left)
        assertThat(crop.top).isWithin(tolerance).of(top)
        assertThat(crop.right).isWithin(tolerance).of(right)
        assertThat(crop.bottom).isWithin(tolerance).of(bottom)
    }

    private companion object {
        const val STAGED = "staged-1"
        const val PICTURE = "Picture"
    }
}
