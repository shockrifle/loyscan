package app.bdaniel.loyscan

import app.bdaniel.loyscan.testing.REPO_ROOT
import app.bdaniel.loyscan.testing.TRACKED_FILES
import app.bdaniel.loyscan.testing.isTrackedText
import app.bdaniel.loyscan.testing.oldAppIdProblems
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * The app's ID moved to the reverse of a domain the project holds (#323). No tracked file names the old one, in its
 * path or its text, except the two pages that must: the decision and the runbook for moving cards off an old install.
 * The old ID is written here in parts, so this file holds no match. A wiki-only PR runs this test on CI too.
 * wiki/decisions/2026-12-18-app-id-from-our-own-domain.md
 */
class OldAppIdTest {

    // ---- The rule, on snippets ----

    @Test
    fun theOldDottedId_inAFilesText_isAProblem() {
        val text = "package x\nimport " + "com" + ".bdaniel.loyscan.R\nok"

        assertThat(oldAppIdProblems("app/src/main/java/x/A.kt", text)).containsExactly("line 2")
    }

    @Test
    fun theOldIdAsAFolderPath_inAFilesText_isAProblem() {
        val text = "see app/src/main/java/" + "com" + "/bdaniel/loyscan/MainActivity.kt"

        assertThat(oldAppIdProblems("wiki/a.md", text)).containsExactly("line 1")
    }

    @Test
    fun theOldId_inAFilesPath_isAProblem_evenInABinaryFile() {
        val path = "app/schemas/" + "com" + ".bdaniel.loyscan.data.local.db.AppDatabase/1.json"

        assertThat(oldAppIdProblems(path, "{}")).containsExactly("path")
        assertThat(oldAppIdProblems("app/src/main/java/" + "com" + "/bdaniel/a.png", null)).containsExactly("path")
    }

    @Test
    fun theNewId_andOtherNames_areFine() {
        val text = "package app.bdaniel.loyscan\nwww.bdaniel.app\ncom.example.bdaniel\ncommon/bdaniel"

        assertThat(oldAppIdProblems("app/src/main/java/app/bdaniel/loyscan/A.kt", text)).isEmpty()
    }

    // ---- The real tree ----

    @Test
    fun noTrackedFile_namesTheOldId_outsideTheTwoPagesThatMust() {
        val problems = TRACKED_FILES.filterNot { it in ALLOWED }.flatMap { path ->
            val text = if (path.isTrackedText()) File(REPO_ROOT, path).readText() else null
            oldAppIdProblems(path, text).map { "$path $it" }
        }

        assertWithMessage("tracked files naming the old app ID (wiki/decisions/2026-12-18-app-id-from-our-own-domain.md)")
            .that(problems).isEmpty()
    }

    @Test
    fun theTwoPagesThatMayNameTheOldId_areTracked() {
        assertThat(TRACKED_FILES).containsAtLeastElementsIn(ALLOWED)
    }

    private companion object {
        /** The decision says why the ID changed, and the runbook uninstalls the old app by its ID. */
        val ALLOWED = setOf(
            "wiki/decisions/2026-12-18-app-id-from-our-own-domain.md",
            "wiki/runbooks/move-cards-to-a-new-install.md",
        )
    }
}
