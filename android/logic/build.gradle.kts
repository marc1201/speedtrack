import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The Kotlin mirror of the logic in App/ that needs only Foundation: one file per Swift file, with
// the same names, checked against the golden vectors in spec/ that the Swift tests write.
// PORTING.md says how to port a file.
//
// The versions, chosen on 2026-12-09 for this build and for the Android app's build to come, each
// inside the documented compatibility tables of the others:
// - Kotlin 2.5.0 (2026-12-02), the newest. Its table covers Gradle 8.14 to 9.8.1 and the Android
//   Gradle plugin (AGP) 8.8.2 to 9.4.1.
// - Gradle 9.8.1, the newest in that table and the first open-source 9.x release that fixes three
//   high advisories (GHSA-mvvg-497x-hmj8, GHSA-xwqc-3h47-hg64, GHSA-j5m7-59rp-24f5). Gradle 9.9.3
//   is newer, but outside Kotlin's table.
// - For the app: AGP 9.4.1, the newest in Kotlin's table (9.5.3 is newer, but outside it). It needs
//   Gradle 9.6.0 or later and supports API level 37, so targetSdk 36. Its built-in Kotlin defaults to
//   2.2.10; the Compose compiler plugin declared at 2.5.0 aligns it to 2.5.0. Under Gradle 9.8 it
//   warns that Configuration.setVisible() is deprecated (Google issue 565740572, fixed in AGP 9.5).
//   MapLibre's android-sdk-opengl 13.8.0 is built with Kotlin 2.2.10, which 2.5.0 reads.
// - JDK 21, Temurin from tools/install-jdk.sh, runs Gradle. The classes are JVM 17 bytecode,
//   compiled against JDK 17's API, which the app's build can take in.
plugins {
    kotlin("jvm") version "2.5.0"
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        // Against JDK 17's API rather than the running JDK's, so that a call such as JDK 21's
        // List.removeFirst(), which Android before 15 lacks, cannot slip in.
        freeCompilerArgs.add("-Xjdk-release=17")
        allWarningsAsErrors = true
    }
}

dependencies {
    testImplementation(kotlin("test-junit"))
}

// The golden vectors, which the tests read, and whose change makes the tests run again.
val spec: File = file("../../spec")
// The bundled files that OverviewMapTest and CountryMapTest read in place, likewise.
val bundled: List<File> = listOf("App/OverviewMap.dat", "App/CountryMaps.json").map { file("../../$it") }

tasks.test {
    useJUnit()
    inputs.dir(spec).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("spec")
    inputs.files(bundled).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("bundled")
    systemProperty("speedtrack.spec", spec.path)
    maxHeapSize = "256m"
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
                    "Kotlin tests: ${result.testCount} run, ${result.failedTestCount} failed, " +
                        "${result.skippedTestCount} skipped"
                )
            }
        }
    })
}
