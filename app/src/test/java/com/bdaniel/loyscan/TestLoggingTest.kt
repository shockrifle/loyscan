package com.bdaniel.loyscan

import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * A failing test prints its exception's message in Gradle's console, without a stack trace (#262), so an agent reads
 * why a test failed from the build output instead of opening the XML report. Gradle's own output would be the real
 * seam, but a JVM test inside the gate can't run Gradle; this reads the Test configuration in `app/build.gradle.kts`
 * instead, with comments taken out so a comment naming a setting doesn't pass. The settings' output was checked by
 * hand on a throwaway failing test (wiki/workflows/tdd.md, "Running and reading coverage").
 */
class TestLoggingTest {

    @Test
    fun failingTests_printTheirMessage_withoutAStackTrace() {
        val testLogging = block(block(buildScript(), "unitTests.all {"), "testLogging {")

        listOf(
            "events(TestLogEvent.FAILED)",
            "exceptionFormat = TestExceptionFormat.FULL",
            "showStackTraces = false",
            "showCauses = false",
        ).forEach { setting ->
            assertWithMessage("unitTests.all { testLogging { … } } in app/build.gradle.kts sets $setting")
                .that(testLogging.lines().map { it.trim() })
                .contains(setting)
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
