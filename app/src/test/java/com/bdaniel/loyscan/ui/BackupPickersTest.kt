package com.bdaniel.loyscan.ui

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The system document pickers a backup is saved with and read from (#19), answered by a test registry. */
@RunWith(AndroidJUnit4::class)
class BackupPickersTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val launched = mutableListOf<Pair<ActivityResultContract<*, *>, Any?>>()
    private var answer: Uri? = PICKED
    private val picked = mutableListOf<Uri?>()

    private val registry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            launched += contract to input
            dispatchResult(requestCode, answer)
        }
    }

    private val owner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = registry
    }

    @Test
    fun export_opensTheCreateDocumentPicker_onAZipWithTheSuggestedName_andHandsOnThePickedUri() {
        lateinit var picker: ExportPicker
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                picker = rememberExportPicker { picked += it }
            }
        }

        composeRule.runOnIdle { picker.pick("loyscan-backup-2026-12-03.zip") }

        composeRule.runOnIdle {
            val (contract, input) = launched.single()
            assertThat(contract).isInstanceOf(ActivityResultContracts.CreateDocument::class.java)
            assertThat(input).isEqualTo("loyscan-backup-2026-12-03.zip")
            val intent = (contract as ActivityResultContracts.CreateDocument).createIntent(composeRule.activity, "x.zip")
            assertThat(intent.type).isEqualTo("application/zip")
            assertThat(picked).containsExactly(PICKED)
        }
    }

    @Test
    fun import_opensTheOpenDocumentPicker_onZipFiles_andHandsOnThePickedUri() {
        lateinit var picker: ImportPicker
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                picker = rememberImportPicker { picked += it }
            }
        }

        composeRule.runOnIdle { picker.pick() }

        composeRule.runOnIdle {
            val (contract, input) = launched.single()
            assertThat(contract).isInstanceOf(ActivityResultContracts.OpenDocument::class.java)
            @Suppress("UNCHECKED_CAST")
            assertThat((input as Array<String>).toList()).containsExactly("application/zip", "application/x-zip-compressed", "application/octet-stream")
            assertThat(picked).containsExactly(PICKED)
        }
    }

    @Test
    fun aCancelledPicker_handsOnNull() {
        answer = null
        lateinit var picker: ImportPicker
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                picker = rememberImportPicker { picked += it }
            }
        }

        composeRule.runOnIdle { picker.pick() }

        composeRule.runOnIdle { assertThat(picked).containsExactly(null) }
    }

    private companion object {
        val PICKED: Uri = Uri.parse("content://documents.test/document/1")
    }
}
