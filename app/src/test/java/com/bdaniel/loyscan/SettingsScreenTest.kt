package com.bdaniel.loyscan

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bdaniel.loyscan.testing.ShownTexts
import com.bdaniel.loyscan.testing.WithFontScale
import com.bdaniel.loyscan.testing.assertTextFitsAndDoesNotOverlap
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Settings screen (#19): backup and restore, and the About entry moved there from My cards. */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var backs = 0
    private var abouts = 0

    @Test
    fun about_opensAbout() {
        setScreen()

        composeRule.onNodeWithText("About").performClick()

        assertThat(abouts).isEqualTo(1)
    }

    @Test
    fun back_goesBack() {
        setScreen()

        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        assertThat(backs).isEqualTo(1)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring
    fun atFontScale2_onANarrowScreen_noTextIsClippedOrOverlaps() { // Robolectric's default screen is 320dp wide
        setScreen(fontScale = 2f)

        composeRule.assertTextFitsAndDoesNotOverlap()
    }

    @Test
    @Config(qualifiers = "+hu")
    fun inHungarian_everyTextIsTranslated() {
        setScreen()
        val shown = ShownTexts(composeRule)
        shown.collect()

        shown.assertSeen("Beállítások", "Vissza", "Névjegy")
        shown.assertEveryTextIsTranslated()
    }

    private fun setScreen(fontScale: Float = 1f) {
        composeRule.setContent {
            WithFontScale(fontScale) {
                SettingsScreen(directions = SettingsDirections(toBack = { backs++ }, toAbout = { abouts++ }))
            }
        }
    }
}
