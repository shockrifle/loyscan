package com.bdaniel.loyscan

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.testing.TestNavHostController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Where the Settings screen's directions lead (#19), and About's from it (#150), on a graph with empty screens. */
@RunWith(AndroidJUnit4::class)
class SettingsDirectionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var navController: TestNavHostController

    @Before
    fun setUp() {
        composeRule.setContent {
            navController = TestNavHostController(ApplicationProvider.getApplicationContext()).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            NavHost(navController, startDestination = CardList) {
                composable<CardList> {}
                composable<Settings> {}
                composable<About> {}
            }
        }
    }

    @Test
    fun settingsOnTheList_opensSettingsOverIt_andBackReturnsToIt() {
        composeRule.runOnIdle { navController.cardListDirections(currentEntry()).toSettings() }

        composeRule.runOnIdle {
            assertThat(currentIs<Settings>()).isTrue()
            assertThat(navController.previousBackStackEntry?.destination?.hasRoute(CardList::class)).isTrue()
        }
        composeRule.runOnIdle { navController.settingsDirections(currentEntry()).toBack() }

        composeRule.runOnIdle { assertThat(currentIs<CardList>()).isTrue() }
    }

    @Test
    fun aboutInSettings_opensAboutOverIt_andBackReturnsToSettings() {
        composeRule.runOnIdle { navController.cardListDirections(currentEntry()).toSettings() }
        composeRule.runOnIdle { navController.settingsDirections(currentEntry()).toAbout() }

        composeRule.runOnIdle {
            assertThat(currentIs<About>()).isTrue()
            assertThat(navController.previousBackStackEntry?.destination?.hasRoute(Settings::class)).isTrue()
        }
        composeRule.runOnIdle { navController.aboutDirections(currentEntry()).toBack() }

        composeRule.runOnIdle { assertThat(currentIs<Settings>()).isTrue() }
    }

    @Test
    fun aSecondTapOnSettings_opensOneSettingsScreen() { // as #69
        val list = composeRule.runOnIdle { navController.cardListDirections(currentEntry()) }
        composeRule.runOnIdle { list.toSettings() }

        composeRule.runOnIdle { list.toSettings() }

        composeRule.runOnIdle { assertThat(navController.previousBackStackEntry?.destination?.hasRoute(CardList::class)).isTrue() }
    }

    @Test
    fun aSecondTapOnAbout_opensOneAboutScreen() { // as #69
        composeRule.runOnIdle { navController.cardListDirections(currentEntry()).toSettings() }
        val settings = composeRule.runOnIdle { navController.settingsDirections(currentEntry()) }
        composeRule.runOnIdle { settings.toAbout() }

        composeRule.runOnIdle { settings.toAbout() }

        composeRule.runOnIdle { assertThat(navController.previousBackStackEntry?.destination?.hasRoute(Settings::class)).isTrue() }
    }

    private fun currentEntry() = navController.currentBackStackEntry!!

    private inline fun <reified T : Any> currentIs() = navController.currentBackStackEntry?.destination?.hasRoute(T::class) == true
}
