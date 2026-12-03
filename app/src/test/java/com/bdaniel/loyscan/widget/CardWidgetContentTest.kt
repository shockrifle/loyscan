package com.bdaniel.loyscan.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.BackgroundModifier
import androidx.glance.BitmapImageProvider
import androidx.glance.EmittableImage
import androidx.glance.GlanceModifier
import androidx.glance.layout.Alignment
import androidx.glance.layout.ContentScale
import androidx.glance.layout.EmittableBox
import androidx.glance.AndroidResourceImageProvider
import android.graphics.drawable.GradientDrawable
import androidx.compose.ui.graphics.toArgb
import com.bdaniel.loyscan.R
import com.bdaniel.loyscan.ui.PHOTO_LABEL_SCRIM
import com.google.common.truth.Truth.assertThat
import androidx.glance.text.EmittableText
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.layout.PaddingModifier
import androidx.glance.layout.HeightModifier
import androidx.glance.layout.WidthModifier
import androidx.glance.testing.GlanceNodeMatcher
import androidx.glance.testing.unit.MappedNode
import androidx.glance.unit.Dimension
import android.content.Intent
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.testing.unit.hasClickAction
import com.bdaniel.loyscan.MainActivity
import androidx.glance.testing.unit.hasContentDescriptionEqualTo
import androidx.glance.testing.unit.hasTestTag
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The widget's content (#11): one clickable tile per card, each showing the store's initials and the card's label. */
@RunWith(AndroidJUnit4::class)
class CardWidgetContentTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val tiles = listOf(
        WidgetTile("c1", "#112233", "TE", "Tesco", "Gold"),
        WidgetTile("c2", "#223344", "AL", "Aldi", "Family"),
    )

    @Test
    fun content_showsOneClickableTilePerCard_withItsInitialsAndLabel() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(tiles) }

        onNode(hasText("Gold")).assertExists()
        onNode(hasText("TE")).assertExists() // #108
        onNode(hasText("Family")).assertExists()
        onNode(hasText("AL")).assertExists()
        // One clickable tile per card. That a tile opens its own card (a start-activity intent carrying that card's
        // id) is checked on a device: the Glance unit API matches a start-activity action by component and
        // ActionParameters, not by the intent extras the tile uses, so it can't assert the id here (#11 field check).
        onAllNodes(hasClickAction()).assertCountEquals(2)
    }

    @Test
    fun anUnlabelledTile_showsOnlyItsInitials_neverTheStoreName() = runGlanceAppWidgetUnitTest { // #181, as #183
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(listOf(WidgetTile("c1", "#112233", "TE", "Tesco", label = null))) }

        onAllNodes(hasText("TE")).assertCountEquals(1)
        onAllNodes(hasText("Tesco")).assertCountEquals(0)
    }

    @Test
    fun aTile_isDescribedAsItsStoreAndLabel_orItsStoreAlone() = runGlanceAppWidgetUnitTest { // #181: TalkBack
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable {
            CardWidgetContent(listOf(tiles.first(), WidgetTile("c3", "#334455", "SP", "Spar", label = null)))
        }

        onAllNodes(hasClickAction() and hasContentDescriptionEqualTo("Tesco, Gold")).assertCountEquals(1)
        onAllNodes(hasClickAction() and hasContentDescriptionEqualTo("Spar")).assertCountEquals(1)
    }

    private val aLogo = Bitmap.createBitmap(20, 10, Bitmap.Config.ARGB_8888)
    private val aPhoto = Bitmap.createBitmap(40, 25, Bitmap.Config.ARGB_8888)

    @Test
    fun aTileWithAPhoto_showsItCroppedToFillTheTile_withNoMargin() = runGlanceAppWidgetUnitTest { // #185
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable {
            CardWidgetContent(listOf(tiles.first().copy(logo = "l1", photo = "p1")), pictures = mapOf("l1" to aLogo, "p1" to aPhoto))
        }

        onNode(hasTestTag(WIDGET_TILE_PHOTO_TAG) and showsBitmap(aPhoto) and isCropped() and fillsItsParentWithNoPadding()).assertExists()
        onAllNodes(hasTestTag(WIDGET_TILE_LOGO_TAG)).assertCountEquals(0)
        onAllNodes(hasText("TE")).assertCountEquals(0)
        onAllNodes(hasText("Tesco")).assertCountEquals(0)
    }

    @Test
    fun aLabelOnAPhotoTile_isWhite_onTheWidgetsScrimBehindItAlone() = runGlanceAppWidgetUnitTest { // #185
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable {
            CardWidgetContent(
                listOf(
                    WidgetTile("c1", "#000000", "DA", "Dark", "Gold", photo = "p1"),
                    WidgetTile("c2", "#FFFFFF", "LI", "Light", "Silver", photo = "p1"),
                ),
                pictures = mapOf("p1" to aPhoto),
            )
        }

        onNode(hasText("Gold") and hasTextColour(Color.White)).assertExists()
        onNode(hasText("Silver") and hasTextColour(Color.White)).assertExists()
        onAllNodes(holdsOnTheScrimAtTheBottom("Gold") or holdsOnTheScrimAtTheBottom("Silver")).assertCountEquals(2)
    }

    @Test
    fun aTileWithoutAPhoto_showsItsLogo_orItsInitials() = runGlanceAppWidgetUnitTest { // #185: the switch off
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable {
            CardWidgetContent(
                listOf(tiles[0].copy(logo = "l1", photo = null), tiles[1].copy(photo = null)),
                pictures = mapOf("l1" to aLogo, "p1" to aPhoto),
            )
        }

        onAllNodes(hasTestTag(WIDGET_TILE_PHOTO_TAG)).assertCountEquals(0)
        onNode(hasTestTag(WIDGET_TILE_LOGO_TAG) and showsBitmap(aLogo)).assertExists()
        onNode(hasText(tiles[1].initials)).assertExists()
    }

    @Test
    fun aTileWhosePhotoDidNotDecode_showsItsLogo_orItsInitials() = runGlanceAppWidgetUnitTest { // #185
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable {
            CardWidgetContent(
                listOf(tiles[0].copy(logo = "l1", photo = "p1"), tiles[1].copy(photo = "p2")),
                pictures = mapOf("l1" to aLogo),
            )
        }

        onAllNodes(hasTestTag(WIDGET_TILE_PHOTO_TAG)).assertCountEquals(0)
        onNode(hasTestTag(WIDGET_TILE_LOGO_TAG) and showsBitmap(aLogo)).assertExists()
        onNode(hasText(tiles[1].initials)).assertExists()
    }

    @Test
    fun aTileWithALogo_showsItFitted_insideAn8dpMargin_onItsBrandColour() = runGlanceAppWidgetUnitTest { // #181
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(listOf(tiles.first().copy(logo = "l1")), pictures = mapOf("l1" to aLogo)) }

        onNode(hasTestTag(WIDGET_TILE_LOGO_TAG) and showsBitmap(aLogo) and isFitted() and hasPaddingOnEverySide(8.dp)).assertExists()
        onNode(hasClickAction() and hasBackground(Color(0xFF112233))).assertExists()
    }

    @Test
    fun aTileWithALogo_showsNoInitials_andNoStoreName() = runGlanceAppWidgetUnitTest { // #181
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable {
            CardWidgetContent(listOf(tiles.first().copy(label = null, logo = "l1")), pictures = mapOf("l1" to aLogo))
        }

        onAllNodes(hasText("TE")).assertCountEquals(0)
        onAllNodes(hasText("Tesco")).assertCountEquals(0)
    }

    @Test
    fun aLabelOnALogoTile_isWhite_onADarkScrimBehindItAlone() = runGlanceAppWidgetUnitTest {
        // #181, changed after the device checks (2026-11-24): a label straight on the brand colour over the logo was
        // hard to read, and a solid band with a fade above it covered too much of the logo, so a scrim in the My cards
        // colour sits behind the label alone, and the label is white whatever the brand colour.
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable {
            CardWidgetContent(
                listOf(
                    WidgetTile("c1", "#000000", "DA", "Dark", "Gold", logo = "l1"),
                    WidgetTile("c2", "#FFFFFF", "LI", "Light", "Silver", logo = "l1"),
                ),
                pictures = mapOf("l1" to aLogo),
            )
        }

        onNode(hasText("Gold") and hasTextColour(Color.White)).assertExists()
        onNode(hasText("Silver") and hasTextColour(Color.White)).assertExists()
        onAllNodes(holdsOnTheScrimAtTheBottom("Gold") or holdsOnTheScrimAtTheBottom("Silver")).assertCountEquals(2)
    }

    @Test
    fun theScrim_runsFromClearAtTheLabelsTop_toTheListsScrimColourAtTheBottom() {
        // #181, device checks: no solid band, no middle stop; one fade from clear to the My cards scrim colour.
        val scrim = context.getDrawable(R.drawable.widget_label_scrim) as GradientDrawable

        assertThat(scrim.colors?.toList()).containsExactly(0x00000000, PHOTO_LABEL_SCRIM.toArgb()).inOrder()
        assertThat(scrim.orientation).isEqualTo(GradientDrawable.Orientation.TOP_BOTTOM)
    }

    @Test
    fun aLabelledTileWithoutALogo_hasNoScrim() = runGlanceAppWidgetUnitTest { // #181: initials stay on the colour
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(listOf(tiles.first())) }

        onNode(hasText("Gold") and hasTextColour(Color.White)).assertExists() // white on #112233, its contrast colour
        onAllNodes(holdsOnTheScrimAtTheBottom("Gold")).assertCountEquals(0)
    }

    @Test
    fun aTileWhoseLogoDidNotDecode_showsTheInitials() = runGlanceAppWidgetUnitTest { // #181: missing or broken file
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(listOf(tiles.first().copy(logo = "l1")), pictures = emptyMap()) }

        onNode(hasText("TE")).assertExists()
        onAllNodes(hasTestTag(WIDGET_TILE_LOGO_TAG)).assertCountEquals(0)
    }

    @Test
    fun content_inANarrowWidget_stillShowsEveryTile() = runGlanceAppWidgetUnitTest { // #108: one column
        setAppWidgetSize(DpSize(110.dp, 90.dp))
        setContext(context)
        provideComposable { CardWidgetContent(tiles) }

        onAllNodes(hasClickAction()).assertCountEquals(2)
    }

    @Test
    fun content_withNoCards_showsTheNoCardsMessage_inTheNarrowestWidget() = runGlanceAppWidgetUnitTest { // #103
        setAppWidgetSize(DpSize(110.dp, 110.dp))
        setContext(context)
        provideComposable { CardWidgetContent(emptyList()) }

        onNode(hasText("No cards yet")).assertExists()
        onAllNodes(hasClickAction()).assertCountEquals(1) // the message, not a tile
    }

    @Test
    fun content_withNoCards_showsTheNoCardsMessage_inAWideWidget() = runGlanceAppWidgetUnitTest { // #103
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(emptyList()) }

        onNode(hasText("No cards yet")).assertExists()
        onAllNodes(hasClickAction()).assertCountEquals(1)
    }

    @Test
    fun content_withCards_showsTheTiles_andNoNoCardsMessage() = runGlanceAppWidgetUnitTest { // #103
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(tiles) }

        onAllNodes(hasText("No cards yet")).assertCountEquals(0)
        onAllNodes(hasClickAction()).assertCountEquals(2)
    }

    @Test
    fun theNoCardsMessage_opensLoyScan() = runGlanceAppWidgetUnitTest { // #103
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(emptyList()) }

        // The matcher compares the activity, not the extras: that the intent opens no card is OpenCardIntentTest's.
        onNode(hasStartActivityClickAction(Intent(context, MainActivity::class.java))).assertExists()
    }

    @Test
    @Config(sdk = [32]) // #103, as #182: the empty widget rounds its background too
    fun theNoCardsMessage_sitsOnTheRoundedBackground() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(emptyList()) }

        onAllNodes(hasCornerRadius(12.dp)).assertCountEquals(1)
    }

    @Test
    @Config(sdk = [29]) // #103, as #182: square before Android 12
    fun theNoCardsMessage_beforeAndroid12_sitsOnASquareBackground() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(emptyList()) }

        onNode(hasText("No cards yet")).assertExists()
        onAllNodes(hasCornerRadius(12.dp)).assertCountEquals(0)
    }

    @Test
    @Config(sdk = [32]) // #182: Android 12+, where the widget rounds its background
    fun content_roundsTheBackground_andEachTileConcentricWithIt() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(tiles) }

        // The widget rounds its own background, so the launcher leaves it alone; a tile's corners are 4dp less.
        onAllNodes(hasCornerRadius(12.dp)).assertCountEquals(1)
        onAllNodes(hasClickAction() and hasCornerRadius(8.dp)).assertCountEquals(2)
    }

    @Test
    @Config(sdk = [29]) // #182: before Android 12 the widget's background is square, and so are its tiles
    fun content_beforeAndroid12_leavesTheTilesSquare() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(tiles) }

        onAllNodes(hasClickAction() and hasCornerRadius(0.dp)).assertCountEquals(2)
        onAllNodes(hasCornerRadius(12.dp)).assertCountEquals(0)
    }

    @Test
    fun content_hasA4dpEdgeAndGap_madeOf2dpAroundTheGridAndAroundEachTile() = runGlanceAppWidgetUnitTest { // #182
        setAppWidgetSize(DpSize(300.dp, 200.dp))
        setContext(context)
        provideComposable { CardWidgetContent(tiles) }

        // Glance has no grid spacing: the grid's 2dp and a tile's 2dp make the edge, two tiles' 2dp the gap.
        onAllNodes(hasPaddingOnEverySide(2.dp)).assertCountEquals(1 + tiles.size)
    }

    private fun showsBitmap(bitmap: Bitmap) = GlanceNodeMatcher<MappedNode>("shows the bitmap") { node ->
        ((node.value.emittable as? EmittableImage)?.provider as? BitmapImageProvider)?.bitmap === bitmap
    }

    private fun isFitted() = GlanceNodeMatcher<MappedNode>("is fitted whole") { node ->
        (node.value.emittable as? EmittableImage)?.contentScale == ContentScale.Fit
    }

    private fun isCropped() = GlanceNodeMatcher<MappedNode>("is cropped to fill") { node ->
        (node.value.emittable as? EmittableImage)?.contentScale == ContentScale.Crop
    }

    private fun fillsItsParentWithNoPadding() = GlanceNodeMatcher<MappedNode>("fills its parent, no padding") { node ->
        val elements = node.value.emittable.modifier.elements()
        elements.none { it is PaddingModifier } &&
            elements.any { it is WidthModifier && it.width == Dimension.Fill } &&
            elements.any { it is HeightModifier && it.height == Dimension.Fill }
    }

    private fun hasBackground(colour: Color) = GlanceNodeMatcher<MappedNode>("has background $colour") { node ->
        node.value.emittable.modifier.elements().filterIsInstance<BackgroundModifier.Color>()
            .any { it.colorProvider.getColor(context) == colour }
    }

    private fun hasTextColour(colour: Color) = GlanceNodeMatcher<MappedNode>("has text colour $colour") { node ->
        (node.value.emittable as? EmittableText)?.style?.color?.getColor(context) == colour
    }

    /**
     * A bottom-aligned box holding a box with the scrim drawable, and no solid colour, behind [text]: the scrim covers
     * the label alone, not a band above it.
     */
    private fun holdsOnTheScrimAtTheBottom(text: String) = GlanceNodeMatcher<MappedNode>("holds '$text' on the scrim") { node ->
        val outer = node.value.emittable as? EmittableBox ?: return@GlanceNodeMatcher false
        val label = outer.children.singleOrNull() as? EmittableBox ?: return@GlanceNodeMatcher false
        val backgrounds = label.modifier.elements().filterIsInstance<BackgroundModifier>()
        val onScrim = backgrounds.singleOrNull()
            .let { it is BackgroundModifier.Image && (it.imageProvider as? AndroidResourceImageProvider)?.resId == R.drawable.widget_label_scrim }
        outer.contentAlignment == Alignment.BottomCenter && onScrim &&
            label.children.any { (it as? EmittableText)?.text == text }
    }

    // Glance's `CornerRadiusModifier` is internal to Kotlin, so its radius is read by reflection.
    private fun hasCornerRadius(radius: androidx.compose.ui.unit.Dp) =
        GlanceNodeMatcher<MappedNode>("has corner radius $radius") { node ->
            node.value.emittable.modifier.elements()
                .filter { it.javaClass.name == "androidx.glance.appwidget.CornerRadiusModifier" }
                .any { (it.javaClass.getMethod("getRadius").invoke(it) as? Dimension.Dp)?.dp == radius }
        }

    private fun hasPaddingOnEverySide(padding: androidx.compose.ui.unit.Dp) =
        GlanceNodeMatcher<MappedNode>("has $padding padding on every side") { node ->
            val paddings = node.value.emittable.modifier.elements().filterIsInstance<PaddingModifier>()
            paddings.isNotEmpty() && paddings.reduce(PaddingModifier::plus).let {
                val start = it.left + it.start
                val end = it.right + it.end
                listOf(start, it.top, end, it.bottom).all { side -> side.dp == padding && side.resourceIds.isEmpty() }
            }
        }

    private fun GlanceModifier.elements(): List<GlanceModifier.Element> = foldIn(emptyList()) { acc, e -> acc + e }
}
