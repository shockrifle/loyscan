package com.bdaniel.loyscan

import com.bdaniel.loyscan.testing.WorkflowStep
import com.bdaniel.loyscan.testing.jobConditions
import com.bdaniel.loyscan.testing.ungatedSteps
import com.bdaniel.loyscan.testing.workflowSteps
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * The Tests workflow decides first whether this run needs the gate (#199): `.github/scripts/ci-gate.sh` writes
 * `run=true|false`, and every later step runs only when it is true, except the JDK and Gradle setup (`setup`, also for
 * a wiki-only PR) and that PR's tests (`wiki`: `PublicSafeRepoTest`, which reads every tracked file, and
 * `WikiReferencesTest`, which checks what every wiki page names). The `test` job itself always runs, so the required
 * check reports green on a skip instead of "skipped". What the script decides is checked by
 * `.github/scripts/check-ci-gate.sh`; this test checks the workflow wires it up. wiki/workflows/ci.md
 */
class TestsWorkflowTest {

    private val workflow = File("../.github/workflows/tests.yml").readText().replace("\r\n", "\n")
    private val steps = workflowSteps(workflow, "test")

    @Test
    fun aStepWithoutTheGate_orWithAnOrAroundIt_isFound() {
        val snippet = """
            |jobs:
            |  test:
            |    runs-on: ubuntu-latest
            |    steps:
            |      - uses: actions/checkout@v7
            |
            |      - name: Decide
            |        id: gate
            |        run: .github/scripts/ci-gate.sh
            |
            |      # A comment line before a step
            |      - name: Gated
            |        if: steps.gate.outputs.run == 'true'
            |        run: ./gradlew test
            |
            |      - name: Gated with another term
            |        if: always() && steps.gate.outputs.run == 'true'
            |        run: ./gradlew lint
            |
            |      - name: No condition
            |        run: ./gradlew assemble
            |
            |      - name: Or around it
            |        if: always() || steps.gate.outputs.run == 'true'
            |        run: ./gradlew check
            |
            |      - name: Another output
            |        if: steps.gate.outputs.run == 'false'
            |        run: true
            |  other:
            |    if: false
            |    steps:
            |      - run: true
        """.trimMargin()

        val snippetSteps = workflowSteps(snippet, "test")

        assertThat(snippetSteps.map { it.label })
            .containsExactly("actions/checkout@v7", "Decide", "Gated", "Gated with another term", "No condition", "Or around it", "Another output")
            .inOrder()
        assertThat(ungatedSteps(snippetSteps, from = 2) { GATE }).containsExactly(
            "No condition: no if:",
            "Or around it: its if: has ||",
            "Another output: its if: doesn't require $GATE",
        ).inOrder()
        assertThat(jobConditions(snippet, "test")).isEmpty()
        assertThat(jobConditions(snippet, "other")).containsExactly("    if: false")
    }

    @Test
    fun itRunsOnEveryPushToMaster_everyPullRequestIntoIt_andByHand() {
        val triggers = workflow.substringAfter("\non:\n").substringBefore("\n\n")

        assertThat(triggers).isEqualTo("  push:\n    branches: [master]\n  pull_request:\n    branches: [master]\n  workflow_dispatch:")
    }

    @Test
    fun theTestJob_alwaysRuns_soTheRequiredCheckAlwaysReports() {
        assertThat(workflow).contains("\njobs:\n  test:\n")
        assertThat(jobConditions(workflow, "test")).isEmpty()
    }

    @Test
    fun theCheckout_bringsTheBaseCommit_andTheDecisionComesRightAfterIt() {
        assertThat(steps.size).isAtLeast(3)
        assertThat(steps[0].label).isEqualTo("actions/checkout@v7")
        assertThat(steps[0].text).contains("\n          fetch-depth: 2")
        assertThat(steps[0].condition).isNull()
        assertThat(steps[1].text).contains("\n        id: gate\n")
        assertThat(steps[1].text).contains("\n        run: .github/scripts/ci-gate.sh")
        assertThat(steps[1].condition).isNull()
    }

    @Test
    fun everyStepAfterTheDecision_runsOnlyWhenItsGateHolds() {
        val gateOf = { step: WorkflowStep ->
            when (step.label) {
                in SETUP_STEPS -> SETUP
                WIKI_STEP -> WIKI
                else -> GATE
            }
        }

        assertWithMessage("steps of tests.yml that can run when ci-gate.sh says they shouldn't")
            .that(ungatedSteps(steps, from = 2, gateOf))
            .isEmpty()
        assertThat(steps.map { it.label }).containsAtLeastElementsIn(SETUP_STEPS + WIKI_STEP)
    }

    @Test
    fun aWikiOnlyPullRequest_runsOnlyTheTestsThatReadEveryWikiPage() {
        val wiki = steps.single { it.label == WIKI_STEP }

        assertThat(wiki.text).contains(
            "\n        run: ./gradlew testDebugUnitTest --tests 'com.bdaniel.loyscan.PublicSafeRepoTest'" +
                " --tests 'com.bdaniel.loyscan.WikiReferencesTest'\n",
        )
        assertThat(steps.filter { WIKI in it.condition.orEmpty() }.map { it.label }).containsExactly(WIKI_STEP)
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
        assertThat(workflow).doesNotContain("actions/setup-java")
        assertThat(workflow).doesNotContain("gradle/actions/setup-gradle")
    }

    @Test
    fun theDecisionScript_isCheckedOnCi() {
        assertThat(steps.filter { ".github/scripts/check-ci-gate.sh" in it.text }).hasSize(1)
    }

    @Test
    fun theGate_buildsTheDebugApp_inAStepOfItsOwn() {
        // Agents no longer build the debug app at merge (#262), so CI does; a step of its own names the cause.
        val debug = steps.single { it.label == "Debug build" }

        assertThat(debug.condition).isEqualTo(GATE)
        assertThat(debug.text).contains("\n        run: ./gradlew assembleDebug\n")
    }

    @Test
    fun aBuildThatRewritesARoomSchema_failsTheRun_afterEveryBuildOfTheApp() {
        // Room exports its schemas when the app compiles: a changed entity without a version bump rewrites a committed
        // app/schemas file, a bump without its export adds one (#262, wiki/workflows/database-schema-changes.md).
        val check = steps.single { it.label == "Room schemas unchanged by the build" }
        val builds = listOf("Tests and coverage gate", "Minified release build", "Debug build")
            .map { label -> steps.single { it.label == label }.index }

        assertThat(check.condition).isEqualTo(GATE)
        assertThat(check.text).contains("git status --porcelain --untracked-files=all -- app/schemas")
        assertThat(check.text).contains("exit 1")
        assertThat(builds.all { it < check.index }).isTrue()
    }

    @Test
    fun theDecision_canReadTheActionsApi_andNothingMore() {
        assertThat(workflow).contains("\npermissions:\n  actions: read\n  contents: read\n\n")
        assertThat(workflow.split("\npermissions:")).hasSize(2)
        assertThat(steps[1].text).contains("\n          GH_TOKEN: \${{ github.token }}")
    }

    @Test
    fun aGreenPullRequestRun_recordsItsTree_unlessItsCachesNeedMasterToRun() {
        val record = steps.single { it.label == "Record the tested tree" }
        val terms = record.condition.orEmpty().split("&&").map { it.trim() }

        assertThat(terms).containsExactly(
            "success()",
            "github.event_name == 'pull_request'",
            "steps.gate.outputs.marker == 'true'",
            "steps.robolectric-save.outcome == 'skipped'",
            GATE,
        )
        assertThat(steps.single { "id: robolectric-save" in it.text }.label).isEqualTo("Save Robolectric jars")
        assertThat(record.text).contains("\n        uses: actions/upload-artifact@v7\n")
        assertThat(record.text).contains("\n          name: tested-tree-\${{ steps.gate.outputs.tree }}\n")
        assertThat(record.text).contains("\n          path: \${{ runner.temp }}/tested-tree\n")
        // A failed upload only costs master a full run; it mustn't turn a green run red.
        assertThat(record.text).contains("\n        continue-on-error: true\n")
    }

    @Test
    fun theTreeIsRecorded_onlyAfterEveryStepThatChecksSomething() {
        val record = steps.indexOfFirst { it.label == "Record the tested tree" }
        val checks = steps.drop(2).filterNot { step ->
            val condition = step.condition.orEmpty()
            "always()" in condition || "failure()" in condition || step.label == "Record the tested tree"
        }

        assertThat(checks.map { it.index }.all { it < record }).isTrue()
    }

    @Test
    fun thePushLookup_asksForTheNameTheRecordIsSavedUnder() {
        val script = File("../.github/scripts/ci-gate.sh").readText()

        assertThat(script).contains("actions/artifacts?name=tested-tree-\$tree&")
        assertThat(script).contains("expected=\"pull_request completed success .github/workflows/tests.yml \$REPO\"")
    }

    private companion object {
        const val GATE = "steps.gate.outputs.run == 'true'"
        const val SETUP = "steps.gate.outputs.setup == 'true'"
        const val WIKI = "steps.gate.outputs.wiki == 'true'"
        const val WIKI_STEP = "Wiki checks (wiki-only PR)"
        val SETUP_STEPS = listOf(
            "./.github/actions/gradle-setup",
            "Upload test reports",
        )
    }
}
