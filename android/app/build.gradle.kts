import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Speedtrack's Android app, phase 1 of ANDROID.md: the speed, its unit and the top speed of the
// day, from the logic of android/logic, which this build takes in as an included build.
//
// The versions of the Android Gradle plugin (AGP), Kotlin and Gradle are the ones that
// android/logic/build.gradle.kts gives the reasons for. The rest, chosen on 2026-12-21:
// - Compose's BOM 2026.12.00 (2026-12-02) and activity-compose 1.13.0, because 1.13.1 was three
//   days old. Compose 1.13 asks to be compiled against Android 37.1, so compileSdk is 37.1.
// - targetSdk 36, Android 16. 37 would opt the app in to new behaviour that nothing here has been
//   tested with.
// - minSdk 28, Android 9, as ANDROID.md plans.
// - Build tools 36.0.0, the newest that is no release candidate.
// The SDK comes from tools/install-android-sdk.sh, the JDK from tools/install-jdk.sh.

plugins {
    id("com.android.application") version "9.4.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
}

android {
    namespace = "speedtrack.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "vc.einszweinulleins.speedtrack"
        minSdk = 28
        targetSdk = 36
        // play.yml passes its run's number, so each upload to Play has a higher one.
        versionCode = providers.gradleProperty("speedtrack.versionCode").map { it.toInt() }.getOrElse(1)
        versionName = "0.1.0"
        // The emulator test of ci/android-build-test.sh, in src/androidTest: an Instrumentation of
        // the framework's own, with no test library.
        testInstrumentationRunner = "speedtrack.app.EmulatorTest"
    }

    buildTypes {
        release {
            // Unsigned: play.yml's sign job signs the bundle with the upload key. No R8 yet, which
            // would need rules for what Compose and the logic keep; phase 2 can turn it on.
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        allWarningsAsErrors = true
    }
}

dependencies {
    implementation("speedtrack:logic")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.5.0")
}

tasks.withType<Test>().configureEach {
    testLogging {
        quiet {
            events("failed")
            exceptionFormat = TestExceptionFormat.FULL
        }
    }
    // The count, for the log of ci/local-check.sh.
    addTestListener(object : TestListener {
        override fun beforeSuite(suite: TestDescriptor) {}

        override fun beforeTest(testDescriptor: TestDescriptor) {}

        override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {}

        override fun afterSuite(suite: TestDescriptor, result: TestResult) {
            if (suite.parent == null) {
                println(
                    "Android app tests: ${result.testCount} run, ${result.failedTestCount} failed, " +
                        "${result.skippedTestCount} skipped"
                )
            }
        }
    })
}
