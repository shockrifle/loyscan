package com.bdaniel.loyscan.ui

import com.bdaniel.loyscan.data.photos.PhotoCrop
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The crop maths behind the crop screen (#10), pure so it runs without a device (like the barcode layout). */
class PhotoCropTest {

    @Test
    fun aWideFrameOverASquarePicture_keepsTheMiddleStrip() {
        // A 2:1 frame over a square picture, shown to cover the frame (its width fills it): the middle band stays.
        val crop = photoCrop(imageWidth = 100f, imageHeight = 100f, frameWidth = 80f, frameHeight = 40f, scale = 1f, offsetX = 0f, offsetY = 0f)

        assertCrop(crop, left = 0f, top = 0.25f, right = 1f, bottom = 0.75f)
    }

    @Test
    fun aFrameOverAPictureOfTheSameRatio_keepsTheWholePicture() {
        val crop = photoCrop(imageWidth = 200f, imageHeight = 100f, frameWidth = 80f, frameHeight = 40f, scale = 1f, offsetX = 0f, offsetY = 0f)

        assertCrop(crop, left = 0f, top = 0f, right = 1f, bottom = 1f)
    }

    @Test
    fun zoomingIn_keepsASmallerCentredPart() {
        val crop = photoCrop(imageWidth = 100f, imageHeight = 100f, frameWidth = 80f, frameHeight = 40f, scale = 2f, offsetX = 0f, offsetY = 0f)

        assertCrop(crop, left = 0.25f, top = 0.375f, right = 0.75f, bottom = 0.625f)
    }

    @Test
    fun panning_movesThePartKept_clampedToThePicture() {
        // Zoomed to 2×, panned fully to one side: the kept part reaches the picture's edge and no further.
        val crop = photoCrop(imageWidth = 100f, imageHeight = 100f, frameWidth = 80f, frameHeight = 40f, scale = 2f, offsetX = 40f, offsetY = 0f)

        assertCrop(crop, left = 0f, top = 0.375f, right = 0.5f, bottom = 0.625f)
    }

    @Test
    fun clampCropOffset_keepsThePanWithinThePicture() {
        // 2× zoom of a square picture in a 2:1 frame: it can move 40px across and 60px down from centred.
        val wayOut = clampCropOffset(100f, 100f, 80f, 40f, scale = 2f, offsetX = 500f, offsetY = -500f)
        assertThat(wayOut.x).isWithin(1e-4f).of(40f)
        assertThat(wayOut.y).isWithin(1e-4f).of(-60f)

        val within = clampCropOffset(100f, 100f, 80f, 40f, scale = 2f, offsetX = 10f, offsetY = -20f)
        assertThat(within.x).isWithin(1e-4f).of(10f)
        assertThat(within.y).isWithin(1e-4f).of(-20f)
    }

    @Test
    fun cropTransform_zoomsAndPans_keepingThePanWithinThePicture() {
        // Pinch to 2× and pan far right-down on a square picture in a 2:1 frame: scale caps, pan clamps to the edge.
        val t = cropTransform(100f, 100f, 80f, 40f, scale = 1f, offsetX = 0f, offsetY = 0f, panX = 500f, panY = 500f, zoom = 2f)

        assertThat(t.scale).isWithin(1e-4f).of(2f)
        assertThat(t.offset.x).isWithin(1e-4f).of(40f)
        assertThat(t.offset.y).isWithin(1e-4f).of(60f)
    }

    @Test
    fun cropTransform_doesNotZoomOutBelowCoveringTheFrame() {
        val t = cropTransform(100f, 100f, 80f, 40f, scale = 1f, offsetX = 0f, offsetY = 0f, panX = 0f, panY = 0f, zoom = 0.2f)

        assertThat(t.scale).isEqualTo(1f) // never below 1×
    }

    @Test
    fun clampCropOffset_withNoPictureSizeYet_leavesTheOffsetAlone() {
        val offset = clampCropOffset(Float.NaN, Float.NaN, 80f, 40f, scale = 1f, offsetX = 7f, offsetY = 9f)

        assertThat(offset.x).isEqualTo(7f)
        assertThat(offset.y).isEqualTo(9f)
    }

    @Test
    fun cropFrameSize_isAsWideAsTheStage_whenTheCardFitsItsHeight() { // #108
        val frame = cropFrameSize(stageWidth = 320f, stageHeight = 400f)

        assertThat(frame.width).isEqualTo(320f)
        assertThat(frame.height).isWithin(0.01f).of(201.79f) // 320 × 53.98 / 85.60
    }

    @Test
    fun cropFrameSize_isAsTallAsTheStage_whenTheStageIsShort() { // #108: landscape, or a large font
        val frame = cropFrameSize(stageWidth = 400f, stageHeight = 100f)

        assertThat(frame.width).isWithin(0.01f).of(158.58f) // 100 × 85.60 / 53.98
        assertThat(frame.height).isEqualTo(100f)
    }

    @Test
    fun cropFrameSize_ofASquare_isAsWideAsTheStage_orAsTallWhenItIsShort() { // #151: a logo's frame
        val tall = cropFrameSize(stageWidth = 320f, stageHeight = 400f, aspectRatio = 1f)
        val short = cropFrameSize(stageWidth = 400f, stageHeight = 100f, aspectRatio = 1f)

        assertThat(tall.width to tall.height).isEqualTo(320f to 320f)
        assertThat(short.width to short.height).isEqualTo(100f to 100f)
    }

    @Test
    fun fitCropScale_isTheZoomAtWhichTheWholePictureFitsTheFrame() { // #151: a wide logo in a square frame
        assertThat(fitCropScale(imageWidth = 200f, imageHeight = 100f, frameWidth = 100f, frameHeight = 100f)).isEqualTo(0.5f)
        assertThat(fitCropScale(imageWidth = 100f, imageHeight = 300f, frameWidth = 100f, frameHeight = 100f)).isWithin(1e-4f).of(1f / 3f)
        assertThat(fitCropScale(imageWidth = Float.NaN, imageHeight = Float.NaN, frameWidth = 100f, frameHeight = 100f)).isEqualTo(1f)
    }

    @Test
    fun cropTransform_withALowerMinimum_zoomsOutToIt() { // #151
        val t = cropTransform(200f, 100f, 100f, 100f, scale = 1f, offsetX = 0f, offsetY = 0f, panX = 0f, panY = 0f, zoom = 0.1f, minScale = 0.5f)

        assertThat(t.scale).isEqualTo(0.5f)
    }

    @Test
    fun clampCropOffset_zoomedOut_keepsThePictureInsideTheFrame() { // #151
        // A 2:1 picture fitted in a square frame shows 100×50: it can't move sideways, and 25px up or down.
        val wayOut = clampCropOffset(200f, 100f, 100f, 100f, scale = 0.5f, offsetX = 500f, offsetY = 500f)

        assertThat(wayOut.x).isWithin(1e-4f).of(0f)
        assertThat(wayOut.y).isWithin(1e-4f).of(25f)
    }

    @Test
    fun photoCrop_zoomedOut_reachesPastThePicture() { // #151: the logo is transparent there
        // A 2:1 picture fitted in a square frame: the frame is as wide as the picture and twice as tall.
        val crop = photoCrop(imageWidth = 200f, imageHeight = 100f, frameWidth = 100f, frameHeight = 100f, scale = 0.5f, offsetX = 0f, offsetY = 0f)

        assertCrop(crop, left = 0f, top = -0.5f, right = 1f, bottom = 1.5f)
    }

    @Test
    fun photoCoverSize_isThePictureScaledToCoverTheFrame() { // #108: what shows around the frame too
        val size = photoCoverSize(imageWidth = 100f, imageHeight = 100f, frameWidth = 80f, frameHeight = 40f)

        assertThat(size.width).isEqualTo(80f)
        assertThat(size.height).isEqualTo(80f)
    }

    @Test
    fun photoCoverSize_isTheFrame_untilThePictureHasASize() { // #108: not loaded yet, or failed to load
        val size = photoCoverSize(imageWidth = Float.NaN, imageHeight = Float.NaN, frameWidth = 80f, frameHeight = 40f)

        assertThat(size.width).isEqualTo(80f)
        assertThat(size.height).isEqualTo(40f)
    }

    @Test
    fun cropTransformFor_ofARegionFramedAtAnotherSize_givesTheSameZoomAndAProportionalPan() { // #100: after a rotation
        // The region a 320×200 frame keeps of a 200×100 picture at 2× zoom, panned (50, −30): worked out by hand
        // (shown 800×400, its top-left at (−190, −130) in the frame).
        val region = PhotoCrop(left = 0.2375f, top = 0.325f, right = 0.6375f, bottom = 0.825f)

        val half = cropTransformFor(region, imageWidth = 200f, imageHeight = 100f, frameWidth = 160f, frameHeight = 100f)
        val same = cropTransformFor(region, imageWidth = 200f, imageHeight = 100f, frameWidth = 320f, frameHeight = 200f)

        assertTransform(half, scale = 2f, offsetX = 25f, offsetY = -15f)
        assertTransform(same, scale = 2f, offsetX = 50f, offsetY = -30f)
    }

    @Test
    fun cropTransformFor_ofAZoomedOutLogoRegion_givesTheZoomBelowOne() { // #100, #151: a logo's frame reaches past it
        // The region a 100×100 frame keeps of a 200×100 picture zoomed out to 0.5 and panned (0, 10): the picture shows
        // 100×50 with its top 35 below the frame's, so the frame reaches 0.7 of its height above it.
        val region = PhotoCrop(left = 0f, top = -0.7f, right = 1f, bottom = 1.3f)

        // Zoomed out as far as a logo's crop goes: the wide picture fits the square frame at half covering it.
        val transform = cropTransformFor(region, imageWidth = 200f, imageHeight = 100f, frameWidth = 50f, frameHeight = 50f, minScale = 0.5f)

        assertTransform(transform, scale = 0.5f, offsetX = 0f, offsetY = 5f)
    }

    @Test
    fun cropTransformFor_ofTheCentredCover_isNoZoomAndNoPan() { // #100
        val region = PhotoCrop(left = 0f, top = 0.25f, right = 1f, bottom = 0.75f) // a 2:1 frame over a square picture

        val transform = cropTransformFor(region, imageWidth = 100f, imageHeight = 100f, frameWidth = 80f, frameHeight = 40f)

        assertTransform(transform, scale = 1f, offsetX = 0f, offsetY = 0f)
    }

    @Test
    fun cropTransformFor_withNoFrameOrPictureSize_isNoZoomAndNoPan() { // #100: mid-resize, or still loading
        val region = PhotoCrop(left = 0.2375f, top = 0.325f, right = 0.6375f, bottom = 0.825f)

        val noFrame = cropTransformFor(region, imageWidth = 200f, imageHeight = 100f, frameWidth = 0f, frameHeight = 0f)
        val noPicture = cropTransformFor(region, imageWidth = Float.NaN, imageHeight = Float.NaN, frameWidth = 160f, frameHeight = 100f)

        assertTransform(noFrame, scale = 1f, offsetX = 0f, offsetY = 0f)
        assertTransform(noPicture, scale = 1f, offsetX = 0f, offsetY = 0f)
    }

    @Test
    fun aCardPhotosFramingRebuiltForAnyFrame_staysWithinThePicture() { // #100 review: a rebuilt zoom of 0.99999994
        // Camera and screen sizes, panned anywhere: rebuilt after a restore, the framing must still be a crop the encoder
        // takes (within the picture). Rounding put the rebuilt zoom a hair under 1, where photoCrop no longer clamps.
        val pictures = listOf(2048f to 1152f, 1152f to 2048f, 2048f to 1536f, 4032f to 3024f, 1600f to 1200f, 1000f to 1000f)
        val frameWidths = (300..1400 step 37).map { it.toFloat() }
        val outside = mutableListOf<String>()
        for ((imageWidth, imageHeight) in pictures) for (frameWidth in frameWidths) for (pan in listOf(-0.9f, -0.3f, 0f, 0.4f, 1f)) {
            val frameHeight = frameWidth / CARD_ASPECT_RATIO
            val shown = photoCoverSize(imageWidth, imageHeight, frameWidth, frameHeight)
            val offset = clampCropOffset(imageWidth, imageHeight, frameWidth, frameHeight, 1f, pan * shown.width, pan * shown.height)
            val framed = photoCrop(imageWidth, imageHeight, frameWidth, frameHeight, 1f, offset.x, offset.y)

            val rebuilt = cropTransformFor(framed, imageWidth, imageHeight, frameWidth * 0.6f, frameHeight * 0.6f)
            val crop = photoCrop(imageWidth, imageHeight, frameWidth * 0.6f, frameHeight * 0.6f, rebuilt.scale, rebuilt.offset.x, rebuilt.offset.y)

            if (!crop.isWithinPicture) outside += "${imageWidth}x$imageHeight frame $frameWidth pan $pan: $crop"
        }

        assertThat(outside).isEmpty()
    }

    private fun assertTransform(transform: CropTransform, scale: Float, offsetX: Float, offsetY: Float) {
        assertThat(transform.scale).isWithin(1e-4f).of(scale)
        assertThat(transform.offset.x).isWithin(1e-3f).of(offsetX)
        assertThat(transform.offset.y).isWithin(1e-3f).of(offsetY)
    }

    private fun assertCrop(crop: PhotoCrop, left: Float, top: Float, right: Float, bottom: Float) {
        assertThat(crop.left).isWithin(1e-4f).of(left)
        assertThat(crop.top).isWithin(1e-4f).of(top)
        assertThat(crop.right).isWithin(1e-4f).of(right)
        assertThat(crop.bottom).isWithin(1e-4f).of(bottom)
    }
}
