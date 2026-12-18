import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt.android.plugin)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kover)
}

// The release version (#74): semver X.Y.Z, set by hand as loyscan.versionName in gradle.properties. versionCode is
// derived, X*10000 + Y*100 + Z, so it grows with every release; Y and Z stay below 100 so no two versions share a code.
// .github/scripts/check-release-build.sh checks it; why: wiki/decisions/2026-11-17-release-versioning.md
val appVersionName: String = providers.gradleProperty("loyscan.versionName").getOrElse("")
val appVersionCode: Int = run {
    val parts = Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""").matchEntire(appVersionName)
        ?.destructured?.toList()?.map(String::toInt)
    require(parts != null && parts[1] < 100 && parts[2] < 100) {
        "loyscan.versionName must be X.Y.Z (no leading zeros, Y and Z below 100), not \"$appVersionName\""
    }
    parts[0] * 10000 + parts[1] * 100 + parts[2]
}

// Prints "<versionName> <versionCode>" as Gradle resolved them, for the release scripts: ./gradlew -q :app:printVersion
tasks.register("printVersion") {
    val version = "$appVersionName $appVersionCode"
    doLast { println(version) }
}

// Release signing (#74): the upload key comes from Gradle properties (~/.gradle/gradle.properties, outside the repo)
// or LOYSCAN_UPLOAD_* environment variables (the release workflow's secrets); nothing about it is in the repo. All three
// set: release is signed. None: release stays unsigned (CI's PR builds). Some: the build stops, naming only what's
// missing, never a value. One password: a PKCS12 keystore ignores a separate key password.
// wiki/decisions/2026-11-17-release-signing-on-ci.md
val uploadSigningNames = listOf(
    "storeFile" to "LOYSCAN_UPLOAD_STORE_FILE",
    "storePassword" to "LOYSCAN_UPLOAD_STORE_PASSWORD",
    "keyAlias" to "LOYSCAN_UPLOAD_KEY_ALIAS",
)
val uploadSigning: Map<String, String?> = uploadSigningNames.associate { (property, variable) ->
    property to (providers.gradleProperty("loyscan.upload.$property").orNull?.takeIf { it.isNotEmpty() }
        ?: providers.environmentVariable(variable).orNull?.takeIf { it.isNotEmpty() })
}
val uploadSigningMissing = uploadSigningNames.filter { (property, _) -> uploadSigning[property] == null }
if (uploadSigningMissing.size in 1 until uploadSigningNames.size) {
    throw GradleException(
        "Release signing is half set up. Missing: " +
            uploadSigningMissing.joinToString { (property, variable) -> "loyscan.upload.$property or $variable" } +
            ". Set all three or none: wiki/workflows/release.md",
    )
}

android {
    namespace = "app.bdaniel.loyscan"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.bdaniel.loyscan"
        minSdk = 29
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // The name and icon the manifest gives the app, its launcher entry and its share entry: release's own here;
        // debug and smoke set theirs below (#322). The About heading reads app_name, whatever the build.
        manifestPlaceholders += mapOf(
            "appLabel" to "@string/app_name",
            "appIcon" to "@mipmap/ic_launcher",
            "appRoundIcon" to "@mipmap/ic_launcher_round",
        )
    }

    ksp {
        arg("room.schemaLocation", "$projectDir/schemas")
    }

    signingConfigs {
        if (uploadSigningMissing.isEmpty()) {
            create("upload") {
                storeFile = file(uploadSigning.getValue("storeFile")!!)
                storePassword = uploadSigning.getValue("storePassword")
                keyAlias = uploadSigning.getValue("keyAlias")
                keyPassword = uploadSigning.getValue("storePassword")
            }
        }
    }

    buildTypes {
        // Debug installs beside the release (#322): its own ID, name, teal icon and version, as it's signed with
        // another key. JVM tests run on debug, so the real icon stays ic_launcher and debug's is ic_launcher_dev, not
        // an overlay. wiki/decisions/2026-12-18-debug-installs-beside-release.md
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders += mapOf(
                "appLabel" to "@string/app_name_debug",
                "appIcon" to "@mipmap/ic_launcher_dev",
                "appRoundIcon" to "@mipmap/ic_launcher_dev_round",
            )
        }
        release {
            // Signed only when the upload key is set up (above); otherwise unsigned.
            signingConfig = signingConfigs.findByName("upload")
            // R8 (#73): shrinks, optimizes and obfuscates; keep rules only where a library doesn't ship its own.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The release build, R8 and all, but signed with the debug key and installed beside the real app (its own
        // applicationId), so the instrumented smoke test can run against it on any device (#73). Not shipped.
        // wiki/decisions/2026-11-05-r8-smoke-test-on-a-device.md
        create("smoke") {
            initWith(getByName("release"))
            applicationIdSuffix = ".smoke"
            manifestPlaceholders += mapOf(
                "appLabel" to "@string/app_name_smoke",
                "appIcon" to "@mipmap/ic_launcher_dev",
                "appRoundIcon" to "@mipmap/ic_launcher_dev_round",
            )
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            proguardFile("proguard-smoke-rules.pro")
            testProguardFiles("proguard-smoke-test-rules.pro")
        }
    }
    // androidTest (the smoke test) runs against the minified build, not debug.
    testBuildType = "smoke"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        // Robolectric (Room, SavedStateHandle, Compose UI tests on the JVM) needs the merged resources.
        unitTests.isIncludeAndroidResources = true
        // Robolectric on SDK 36 reaches into FileDescriptor internals; without this every Robolectric test fails
        // with "Failed to interact with raw FileDescriptor internals".
        unitTests.all {
            it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
            // A failing test prints its exception and message in the console, not just "FAILED" and a file and line,
            // and no stack trace: the failure reads from the build output, not the XML report (#262). The message is
            // printed on one line, its line breaks shown as " ⏎ ": an agent shell's output filter keeps only the first
            // indented line under "FAILED", and a Compose assertion's "Reason:" is on its second line (#280). Gradle's
            // own failure lines are off, or both would print. TestLoggingTest; wiki/workflows/tdd.md.
            it.testLogging.events = emptySet()
            it.addTestListener(object : TestListener {
                override fun beforeSuite(suite: TestDescriptor) {}
                override fun beforeTest(testDescriptor: TestDescriptor) {}

                override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) =
                    printFailures(testDescriptor, result)

                // A failure outside any test (a crashed test worker, say) is reported on its suite.
                override fun afterSuite(suite: TestDescriptor, result: TestResult) = printFailures(suite, result)

                private fun printFailures(descriptor: TestDescriptor, result: TestResult) {
                    if (result.resultType != TestResult.ResultType.FAILURE || result.exceptions.isEmpty()) return
                    val name = listOfNotNull(descriptor.className?.substringAfterLast('.'), descriptor.name)
                        .distinct().joinToString(" > ")
                    println("\n$name FAILED")
                    result.exceptions.forEach { failure ->
                        println("    " + failure.toString().lines().filter { line -> line.isNotBlank() }.joinToString(" ⏎ "))
                    }
                }
            })
            // FrozenSchemaTest and DatabaseMigrationTest read the exported Room schemas from disk (#12): an edited
            // schema JSON must rerun the tests, not leave them UP-TO-DATE.
            it.inputs.dir("$projectDir/schemas").withPropertyName("roomSchemas").withPathSensitivity(PathSensitivity.RELATIVE)
            // RouteKeepRulesTest reads the app's R8 rules (#73).
            it.inputs.file("$projectDir/proguard-rules.pro").withPropertyName("r8Rules").withPathSensitivity(PathSensitivity.RELATIVE)
            // DesignValuesTest reads the app's sources for design values used directly (#108).
            it.inputs.dir("$projectDir/src/main/java").withPropertyName("mainSources").withPathSensitivity(PathSensitivity.RELATIVE)
            // GitIgnoreTest asks git about the repo's ignore rules (#74).
            it.inputs.file("$rootDir/.gitignore").withPropertyName("gitIgnore").withPathSensitivity(PathSensitivity.RELATIVE)
            // ReleaseWorkflowTest reads the release workflow and its build script (#74).
            it.inputs.file("$rootDir/.github/workflows/release.yml").withPropertyName("releaseWorkflow").withPathSensitivity(PathSensitivity.RELATIVE)
            it.inputs.dir("$rootDir/.github/scripts").withPropertyName("ciScripts").withPathSensitivity(PathSensitivity.RELATIVE)
            // ... and checks the release-signing wizard sets exactly the secrets the workflow reads.
            it.inputs.dir("$rootDir/scripts").withPropertyName("wizards").withPathSensitivity(PathSensitivity.RELATIVE)
            // StoreIconTest compares Play's store icon with the launcher icon's layers (#75). `files`, not `file`: the
            // test names the PNG when it is missing, which `file` would turn into a Gradle error.
            it.inputs.files("$rootDir/play/store-icon.png").withPropertyName("storeIcon").withPathSensitivity(PathSensitivity.RELATIVE)
            // StoreListingTest reads Play's listing texts and checks them against the catalogue's retailer names (#75).
            it.inputs.files("$rootDir/play/listing").withPropertyName("storeListing").withPathSensitivity(PathSensitivity.RELATIVE)
            // PrivacyPolicyTest reads the privacy policy's Markdown (#75).
            it.inputs.files("$rootDir/play/privacy-policy").withPropertyName("privacyPolicy").withPathSensitivity(PathSensitivity.RELATIVE)
            // AppContentTest reads Play's App content answers and checks them against the policy (#75).
            it.inputs.files("$rootDir/play/app-content.md").withPropertyName("appContent").withPathSensitivity(PathSensitivity.RELATIVE)
            // ... and that the google-play wiki page names the tests behind the listing's and the policy's claims (#178, #75).
            it.inputs.files("$rootDir/wiki/integrations/google-play.md").withPropertyName("googlePlayWiki")
                .withPathSensitivity(PathSensitivity.RELATIVE)
            it.inputs.files("$projectDir/src/main/assets/catalogue/stores.json").withPropertyName("storeCatalogue")
                .withPathSensitivity(PathSensitivity.RELATIVE)
            // PublicSafeRepoTest reads every file git tracks (#200): any edited file, a wiki page too, must rerun it.
            it.inputs.files(
                fileTree(rootDir) {
                    exclude("**/build/**", ".git/**", ".gradle/**", ".kotlin/**", ".idea/**", ".claude/worktrees/**", "local.properties")
                },
            ).withPropertyName("repoFiles").withPathSensitivity(PathSensitivity.RELATIVE)
        }
    }
}

// JVM tests run on the debug variant only: Compose UI tests need ui-test-manifest, which is debug-only. The other
// variants' test tasks exist (AGP 9's Compose Preview tasks need unit tests enabled on every variant, and
// gradle.properties turns them on beyond testBuildType) but are switched off. wiki/workflows/build-and-run.md
tasks.withType<Test>().configureEach {
    if (name != "testDebugUnitTest") enabled = false
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // User preferences (the card list's sort, the app lock)
    implementation(libs.androidx.datastore.preferences)

    // The app lock's prompt: the phone's screen lock or biometrics (#20)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)

    // JSON (card-number rules)
    implementation(libs.kotlinx.serialization.json)

    // Card photos' EXIF orientation (PNG and WebP too on API 29, which the platform reader skips)
    implementation(libs.androidx.exifinterface)

    // Home-screen widget (#11)
    implementation(libs.androidx.glance.appwidget)
    // Glance draws the widget in a WorkManager worker; its own 2.7.1 breaks under R8 (#331, libs.versions.toml)
    implementation(libs.androidx.work.runtime)

    // Barcode drawing (encoding only; pure Java, offline)
    implementation(libs.zxing.core)

    // Barcode scanning (CameraX + zxing-cpp; native, offline, no Play Services)
    implementation(libs.zxing.cpp)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)

    // Timber
    implementation(libs.timber)

    // Coil
    implementation(libs.coil.compose)

    // AndroidSVG: an SVG store logo is drawn once, when it is copied in (#211)
    implementation(libs.androidsvg)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.truth)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.navigation.testing)
    testImplementation(libs.androidx.glance.appwidget.testing)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // The smoke test drives the minified app from outside, through UiAutomator only: Compose's test APIs would need
    // Compose internals that R8 has stripped from the app (#73).
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.uiautomator)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
// Coverage: ./gradlew koverHtmlReportDebug / koverVerifyDebug. Targets, exclusions and the ratchet rule:
// wiki/decisions/2026-10-09-coverage-gate-kover.md
kover {
    reports {
        filters {
            excludes {
                // No logic to test: theme values and hand-rolled icon vectors.
                packages("app.bdaniel.loyscan.ui.theme")
                // Glance/AppWidget glue that runs only on a real home screen: the GlanceAppWidget's provideGlance
                // wiring (repositories in via a Hilt EntryPoint, out to provideContent), the manifest receiver, and the
                // refresher's updateAll/getGlanceIds calls. The logic they drive is tested — toWidgetTiles,
                // CardWidgetContent and CardWidgetUpdater, all in app.bdaniel.loyscan.widget (#11).
                packages("app.bdaniel.loyscan.widget.glance")
                annotatedBy("androidx.compose.ui.tooling.preview.Preview")
                classes(
                    // The app lock's biometric prompt (#20): AndroidX Biometric's BiometricPrompt, which only a real
                    // phone shows. What it asks for and how it reads the phone's answer (promptInfo, canAuthenticate in
                    // lock/Authenticator.kt) are tested; tests pass a FakeAuthenticator for the rest.
                    "app.bdaniel.loyscan.lock.BiometricAuthenticator", "app.bdaniel.loyscan.lock.BiometricAuthenticator\$*",
                    // (Its answer across a rotation, PendingAnswer, is a class of its own and is tested.)
                    // Generated by Hilt / Dagger.
                    // (Patterns match fully-qualified names; module providers are named Module_ProvideXFactory.)
                    "*_Factory", "*_Factory\$*", "*Module_*Factory", "*Module_*Factory\$*", "*_MembersInjector",
                    "*_HiltModules*", "*_GeneratedInjector", "*_ComponentTreeDeps", "*_HiltComponents*", "*.Hilt_*",
                    "dagger.hilt.internal.*", "hilt_aggregated_deps.*",
                    // Generated by Room.
                    "*_Impl", "*_Impl\$*",
                    // Generated by kotlinx.serialization (route serializers).
                    "*\$\$serializer",
                    "*.BuildConfig",
                )
            }
        }
        verify {
            rule("Line coverage") {
                // Ratchet: raise to the new measured floor whenever coverage grows; never lower it.
                minBound(98)
            }
        }
    }
}
