package app.bdaniel.loyscan

import app.bdaniel.loyscan.testing.WorkflowStep
import app.bdaniel.loyscan.testing.jobConditions
import app.bdaniel.loyscan.testing.jobIds
import app.bdaniel.loyscan.testing.jobNeeds
import app.bdaniel.loyscan.testing.jobOutputs
import app.bdaniel.loyscan.testing.jobText
import app.bdaniel.loyscan.testing.workflowSteps
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * The Tests workflow (#199, #267). Its first job, `decide`, runs `.github/scripts/ci-gate.sh`, which writes
 * `run=true|false` and `wiki=true|false`. The checking jobs run in parallel after it, each only when its output holds:
 * the gate's jobs on `run`, the wiki-only PR's tests on `wiki` (`PublicSafeRepoTest` and `OldAppIdTest`, which read every
 * tracked file, and `WikiReferencesTest`, which checks what every wiki page names). The last job, `test`, is the required check: it needs
 * every other job, so it reports on a skip too, fails when any of them failed or was cancelled, and records the tested
 * tree. What the script decides is checked by `.github/scripts/check-ci-gate.sh`; this test checks the workflow wires
 * it up. wiki/workflows/ci.md
 */
class TestsWorkflowTest {

    private val workflow = File("../.github/workflows/tests.yml").readText().replace("\r\n", "\n")
    private val jobs = jobIds(workflow)
    private fun steps(job: String) = workflowSteps(workflow, job)
    private fun step(job: String, label: String) = steps(job).single { it.label == label }

    @Test
    fun aWorkflowsJobs_theirNeeds_outputsConditionsAndSteps_areRead() {
        val snippet = """
            |on:
            |  push:
            |
            |jobs:
            |  first:
            |    runs-on: ubuntu-latest
            |    outputs:
            |      run: ${'$'}{{ steps.gate.outputs.run }}
            |      tree: ${'$'}{{ steps.gate.outputs.tree }}
            |    steps:
            |      - uses: actions/checkout@v7
            |
            |      # A comment line before a step
            |      - name: Decide
            |        id: gate
            |        if: always() && github.event_name == 'push'
            |        run: .github/scripts/ci-gate.sh
            |
            |  second:
            |    needs: first
            |    if: needs.first.outputs.run == 'true'
            |    steps:
            |      - run: true
            |  last-one:
            |    needs: [first, second]
            |    steps:
            |      - run: true
            |  block:
            |    needs:
            |      - first
            |      - last-one
            |    runs-on: ubuntu-latest
            |
            |permissions: {}
        """.trimMargin()

        assertThat(jobIds(snippet)).containsExactly("first", "second", "last-one", "block").inOrder()
        assertThat(jobNeeds(snippet, "first")).isEmpty()
        assertThat(jobNeeds(snippet, "second")).containsExactly("first")
        assertThat(jobNeeds(snippet, "last-one")).containsExactly("first", "second").inOrder()
        assertThat(jobNeeds(snippet, "block")).containsExactly("first", "last-one").inOrder()
        assertThat(jobOutputs(snippet, "first")).containsExactly(
            "run", "\${{ steps.gate.outputs.run }}",
            "tree", "\${{ steps.gate.outputs.tree }}",
        )
        assertThat(jobConditions(snippet, "first")).isEmpty()
        assertThat(jobConditions(snippet, "second")).containsExactly("    if: needs.first.outputs.run == 'true'")
        assertThat(workflowSteps(snippet, "first").map { it.label }).containsExactly("actions/checkout@v7", "Decide").inOrder()
        assertThat(workflowSteps(snippet, "first")[1].condition).isEqualTo("always() && github.event_name == 'push'")
        assertThat(jobText(snippet, "block")).doesNotContain("permissions")
    }

    @Test
    fun itRunsOnEveryPushToMaster_everyPullRequestIntoIt_andByHand() {
        val triggers = workflow.substringAfter("\non:\n").substringBefore("\n\n")

        assertThat(triggers).isEqualTo("  push:\n    branches: [master]\n  pull_request:\n    branches: [master]\n  workflow_dispatch:")
    }

    @Test
    fun theDecision_comesFirst_withTheBaseCommit_andPassesItsOutputsOn() {
        val decide = steps(DECIDE)

        assertThat(jobs.first()).isEqualTo(DECIDE)
        assertThat(jobConditions(workflow, DECIDE)).isEmpty()
        assertThat(jobNeeds(workflow, DECIDE)).isEmpty()
        assertThat(decide.map { it.label }).containsExactly("actions/checkout@v7", "Decide").inOrder()
        assertThat(decide[0].text).contains("\n          fetch-depth: 2")
        assertThat(decide[1].text).contains("\n        id: gate\n")
        assertThat(decide[1].text).contains("\n        run: .github/scripts/ci-gate.sh")
        assertThat(jobOutputs(workflow, DECIDE)).containsExactlyEntriesIn(
            listOf("run", "wiki", "marker", "tree").associateWith { "\${{ steps.gate.outputs.$it }}" },
        )
    }

    @Test
    fun everyCheckingJob_needsTheDecision_andRunsOnlyWhenItsOutputHolds() {
        val checking = jobs - DECIDE - REQUIRED

        assertThat(checking).containsAtLeast(WIKI_JOB, UNIT_TESTS, "lint", "release-build", "debug-build", "script-checks")
        checking.forEach { job ->
            val gate = if (job == WIKI_JOB) WIKI else RUN
            assertWithMessage("$job's needs").that(jobNeeds(workflow, job)).containsExactly(DECIDE)
            assertWithMessage("$job's if:").that(jobConditions(workflow, job)).containsExactly("    if: $gate")
        }
    }

    @Test
    fun onlyTheDecisionJob_readsTheDecisionStep() {
        // A step's `steps.gate` outside the job that runs it is empty, so its condition would silently be false.
        (jobs - DECIDE).forEach { job ->
            assertWithMessage("job $job").that(jobText(workflow, job)).doesNotContain("steps.gate")
        }
    }

    @Test
    fun theRequiredCheck_needsEveryOtherJob_andFailsWhenAnyFailedOrWasCancelled() {
        val check = steps(REQUIRED).first()

        assertThat(jobs.last()).isEqualTo(REQUIRED)
        assertThat(jobNeeds(workflow, REQUIRED)).containsExactlyElementsIn(jobs - REQUIRED)
        // Runs after a failed or skipped job too, so the check always reports; not on a cancelled run.
        assertThat(jobConditions(workflow, REQUIRED)).containsExactly("    if: \${{ !cancelled() }}")
        assertThat(check.condition).isEqualTo("contains(needs.*.result, 'failure') || contains(needs.*.result, 'cancelled')")
        assertThat(check.text.lines().map { it.trim() }).contains("exit 1")
    }

    @Test
    fun everyJobThatRunsGradle_setsItUpRightAfterTheCheckout_andOnlyTheTestsSaveItsCache() {
        GRADLE_JOBS.forEach { job ->
            val steps = steps(job)
            assertWithMessage("$job's first steps").that(steps.take(2).map { it.label })
                .containsExactly("actions/checkout@v7", SETUP).inOrder()
            if (job == UNIT_TESTS) {
                assertWithMessage(job).that(steps[1].text).doesNotContain("cache-read-only")
            } else {
                assertWithMessage(job).that(steps[1].text).contains("\n          cache-read-only: true")
            }
        }
        (jobs - GRADLE_JOBS).forEach { job ->
            assertWithMessage("job $job").that(steps(job).map { it.label }).doesNotContain(SETUP)
        }
    }

    @Test
    fun theJdkAndGradle_areSetUpByOneSharedAction() {
        // One copy of the setup for every job that runs Gradle (#267): wiki/workflows/ci.md -> What runs
        val action = File("../.github/actions/gradle-setup/action.yml").readText().replace("\r\n", "\n")

        assertThat(action).contains("\nruns:\n  using: composite\n")
        listOf(
            "uses: actions/setup-java@v6",
            "distribution: temurin",
            "java-version: 21",
            "uses: gradle/actions/setup-gradle@v6",
            "cache-provider: basic",
            "cache-read-only: \${{ inputs.cache-read-only }}",
            "path: ~/.gradle/wrapper/dists",
            "key: gradle-wrapper-\${{ hashFiles('gradle/wrapper/gradle-wrapper.properties') }}",
            "run: for attempt in 1 2 3; do ./gradlew --version && exit 0; sleep 30; done; exit 1",
            "shell: bash",
        ).forEach { line -> assertWithMessage("gradle-setup/action.yml").that(action.lines().map { it.trim().removePrefix("- ") }).contains(line) }
        // setup-gradle's own default: save only on the default branch. An explicit 'false' would make every PR run of
        // unit-tests save a Gradle home of its own (about 1 GB each) and crowd master's entries out of the cache.
        assertThat(action).contains(
            "\n    default: \${{ github.ref_name != github.event.repository.default_branch }}\n",
        )
        assertThat(workflow).doesNotContain("actions/setup-java")
        assertThat(workflow).doesNotContain("gradle/actions/setup-gradle")
    }

    @Test
    fun aWikiOnlyPullRequest_runsOnlyTheTestsThatReadEveryWikiPage() {
        val gradleRuns = steps(WIKI_JOB).filter { "./gradlew" in it.text }

        assertThat(gradleRuns.map { it.label }).containsExactly("Wiki checks")
        assertThat(gradleRuns.single().text).contains(
            "\n        run: ./gradlew testDebugUnitTest --tests 'app.bdaniel.loyscan.PublicSafeRepoTest'" +
                " --tests 'app.bdaniel.loyscan.WikiReferencesTest' --tests 'app.bdaniel.loyscan.OldAppIdTest'\n",
        )
    }

    @Test
    fun theUnitTests_runTheCoverageGate_andSaveNewRobolectricJarsAfterGreenTests() {
        val save = step(UNIT_TESTS, "Save Robolectric jars")
        val tests = step(UNIT_TESTS, "Tests and coverage gate")

        assertThat(tests.text).contains(
            "\n        run: ./gradlew --continue testDebugUnitTest koverVerify koverHtmlReportDebug koverXmlReportDebug",
        )
        assertThat(save.text).contains("\n        id: robolectric-save\n")
        assertThat(save.condition.orEmpty().split("&&").map { it.trim() }).containsExactly(
            "steps.robolectric-jars.outputs.count != '0'",
            "steps.robolectric-jars.outputs.key != steps.robolectric-restore.outputs.cache-matched-key",
        )
        assertThat(save.index).isGreaterThan(tests.index)
        assertThat(jobOutputs(workflow, UNIT_TESTS)).containsEntry("robolectric-save", "\${{ steps.robolectric-save.outcome }}")
    }

    @Test
    fun lint_andTheReleaseBuildWithItsChecks_runInJobsOfTheirOwn() {
        assertThat(steps("lint").filter { "./gradlew" in it.text }.map { it.text.substringAfter("run: ").trim() })
            .containsExactly("./gradlew lintDebug")
        assertThat(steps("release-build").map { it.label }).containsAtLeast(
            "Minified release build",
            "Release build checks",
            "Release wizard checks",
        ).inOrder()
        assertThat(step("release-build", "Minified release build").text)
            .contains("\n        run: ./gradlew assembleRelease compileSmokeAndroidTestKotlin")
    }

    @Test
    fun theDebugApp_isBuilt_andARewrittenRoomSchemaFailsTheJob() {
        // Room exports its schemas when the app compiles: a changed entity without a version bump rewrites a committed
        // app/schemas file, a bump without its export adds one (#262, wiki/workflows/database-schema-changes.md). Every
        // variant writes the same app/schemas, so the debug build's export is the one checked.
        val debug = step("debug-build", "Debug build")
        val check = step("debug-build", "Room schemas unchanged by the build")

        assertThat(debug.text).contains("\n        run: ./gradlew assembleDebug\n")
        assertThat(check.text).contains("git status --porcelain --untracked-files=all -- app/schemas")
        assertThat(check.text).contains("exit 1")
        assertThat(check.index).isGreaterThan(debug.index)
    }

    @Test
    fun theScripts_areCheckedOnCi() {
        val scripts = steps("script-checks")

        assertThat(jobs.flatMap { steps(it) }.filter { ".github/scripts/check-ci-gate.sh" in it.text }.map { it.label })
            .containsExactly("CI gate checks")
        assertThat(scripts.map { it.label }).containsAtLeast("CI gate checks", "Shellcheck")
    }

    @Test
    fun theDecision_canReadTheActionsApi_andNothingMore() {
        assertThat(workflow).contains("\npermissions:\n  actions: read\n  contents: read\n\n")
        assertThat(workflow.split("\npermissions:")).hasSize(2)
        assertThat(step(DECIDE, "Decide").text).contains("\n          GH_TOKEN: \${{ github.token }}")
    }

    @Test
    fun aGreenPullRequestRun_recordsItsTree_afterEveryJob_unlessItsCachesNeedMasterToRun() {
        val steps = steps(REQUIRED)
        val record = steps.single { it.label == "Record the tested tree" }
        val write = steps.single { "\$RUNNER_TEMP/tested-tree" in it.text }

        assertThat(record.condition.orEmpty().split("&&").map { it.trim() }).containsExactly(
            "success()",
            "github.event_name == 'pull_request'",
            "needs.decide.outputs.marker == 'true'",
            "needs.unit-tests.outputs.robolectric-save == 'skipped'",
            "needs.decide.outputs.run == 'true'",
        )
        assertThat(write.text).contains("\${{ needs.decide.outputs.tree }}")
        assertThat(write.index).isLessThan(record.index)
        assertThat(steps.first().index).isLessThan(write.index)
        assertThat(record.text).contains("\n        uses: actions/upload-artifact@v7\n")
        assertThat(record.text).contains("\n          name: tested-tree-\${{ needs.decide.outputs.tree }}\n")
        assertThat(record.text).contains("\n          path: \${{ runner.temp }}/tested-tree\n")
        // A failed upload only costs master a full run; it mustn't turn a green run red.
        assertThat(record.text).contains("\n        continue-on-error: true\n")
    }

    @Test
    fun everyUploadedArtifact_hasANameOfItsOwn() {
        // Two jobs uploading under one name fail the second upload, which would hide the failure it was reporting.
        val names = jobs.flatMap { steps(it) }
            .filter { "uses: actions/upload-artifact@" in it.text }
            .map { it.text.lines().single { line -> line.startsWith("          name: ") }.trim() }

        assertThat(names).containsNoDuplicates()
        assertThat(names).containsAtLeast("name: coverage-report", "name: test-reports", "name: lint-report", "name: wiki-test-reports")
    }

    @Test
    fun thePushLookup_asksForTheNameTheRecordIsSavedUnder() {
        val script = File("../.github/scripts/ci-gate.sh").readText()

        assertThat(script).contains("actions/artifacts?name=tested-tree-\$tree&")
        assertThat(script).contains("expected=\"pull_request completed success .github/workflows/tests.yml \$REPO\"")
    }

    private companion object {
        const val DECIDE = "decide"
        const val REQUIRED = "test"
        const val UNIT_TESTS = "unit-tests"
        const val WIKI_JOB = "wiki-checks"
        const val SETUP = "./.github/actions/gradle-setup"
        const val RUN = "needs.decide.outputs.run == 'true'"
        const val WIKI = "needs.decide.outputs.wiki == 'true'"
        val GRADLE_JOBS = listOf(WIKI_JOB, UNIT_TESTS, "lint", "release-build", "debug-build")
    }
}
