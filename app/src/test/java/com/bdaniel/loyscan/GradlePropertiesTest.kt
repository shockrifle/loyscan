package com.bdaniel.loyscan

import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.io.StringReader
import java.util.Properties
import org.junit.Test

/**
 * Gradle reuses the configuration of a repeated run (the configuration cache), and doesn't store task outputs in its
 * build cache (#266): wiki/decisions/2026-12-01-gradle-caches.md. Gradle's own behaviour can't run inside the gate, so
 * this reads `gradle.properties` as Gradle does, as a properties file, where the last value of a repeated key wins.
 */
class GradlePropertiesTest {

    @Test
    fun theConfigurationCache_isOn_andTheBuildCacheIsNot() {
        val properties = properties(File("../gradle.properties").readText())

        assertWithMessage("org.gradle.configuration-cache in gradle.properties")
            .that(properties.getProperty("org.gradle.configuration-cache")?.trim()).isEqualTo("true")
        assertWithMessage("org.gradle.caching in gradle.properties")
            .that(properties.getProperty("org.gradle.caching")?.trim()).isNotEqualTo("true")
    }

    @Test
    fun aRepeatedKey_takesItsLastValue_andACommentedOutOneDoesntCount() {
        val text = "org.gradle.configuration-cache=true\n# org.gradle.caching=true\norg.gradle.configuration-cache = false\n"

        assertWithMessage("the repeated key").that(properties(text).getProperty("org.gradle.configuration-cache")).isEqualTo("false")
        assertWithMessage("the commented-out key").that(properties(text).getProperty("org.gradle.caching")).isNull()
    }

    private fun properties(text: String) = Properties().apply { load(StringReader(text)) }
}
