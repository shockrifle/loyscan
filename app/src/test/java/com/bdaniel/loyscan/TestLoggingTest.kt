package com.bdaniel.loyscan

import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * A failing test prints its exception's class and message in Gradle's console, without a stack trace (#262), and the
 * message on one line, its line breaks shown as ` ⏎ ` (#280): an agent shell's output filter keeps only the first
 * indented line under a `FAILED` line, and a Compose assertion's `Reason:` is on its second line. Gradle's own output
 * would be the real seam, but a JVM test inside the gate can't run Gradle; this reads the Test configuration in
 * `app/build.gradle.kts` instead, with comments taken out so a comment naming a setting doesn't pass. It checks that
 * the settings are there, not what the listener prints: the printed lines were checked by hand on throwaway failing
 * tests (wiki/workflows/tdd.md, "Running and reading coverage").
 */
class TestLoggingTest {

    @Test
    fun gradlesOwnFailureLines_areOff() {
        assertWithMessage("unitTests.all { … } in app/build.gradle.kts turns Gradle's own test events off")
            .that(unitTestsAll().lines().map { it.trim() })
            .contains("it.testLogging.events = emptySet()")
    }

    @Test
    fun aTestListener_printsEachFailure_withItsMessageOnOneLine() {
        val unitTestsAll = unitTestsAll()

        listOf("it.addTestListener(", "override fun afterTest(", "override fun afterSuite(", ".joinToString(\" ⏎ \")")
            .forEach { code ->
                assertWithMessage("unitTests.all { … } in app/build.gradle.kts has $code")
                    .that(unitTestsAll)
                    .contains(code)
            }
    }

    @Test
    fun aBlock_isFoundByItsOpening_andEndsAtItsMatchingBrace() {
        val text = "a {\n  b {\n    c = 1\n    d { e }\n  }\n  f = 2\n}\n"

        assertWithMessage("the block opened by \"b {\"")
            .that(block(text, "b {"))
            .isEqualTo("\n    c = 1\n    d { e }\n  ")
    }

    @Test
    fun aCommentedOutSetting_isNotPartOfTheScript() {
        val text = "x {\r\n  // showCauses = false\r\n  y = 1 // showStackTraces = false\r\n}\r\n"

        assertWithMessage("the script without its comments")
            .that(withoutComments(text))
            .isEqualTo("x {\n  \n  y = 1 \n}\n")
    }

    /** The `unitTests.all { … }` block of [buildScript]. */
    private fun unitTestsAll(): String = block(buildScript(), "unitTests.all {")

    /** `app/build.gradle.kts` with line endings as LF and `//` comments removed. Tests run with `app/` as their directory. */
    private fun buildScript(): String = withoutComments(File("build.gradle.kts").readText())

    /** [text] with CRLF turned into LF and each line's `//` comment removed (the script has no `//` inside a string). */
    private fun withoutComments(text: String): String =
        text.replace("\r\n", "\n").lines().joinToString("\n") { it.substringBefore("//") }

    /** What is between the first [opening] (which ends in `{`) in [text] and its matching `}`. */
    private fun block(text: String, opening: String): String {
        val start = text.indexOf(opening)
        check(start >= 0) { "no \"$opening\" in the text" }
        var depth = 1
        var at = start + opening.length
        while (depth > 0) {
            check(at < text.length) { "\"$opening\" has no matching }" }
            when (text[at]) {
                '{' -> depth++
                '}' -> depth--
            }
            at++
        }
        return text.substring(start + opening.length, at - 1)
    }
}
