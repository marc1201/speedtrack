import groovy.json.JsonSlurper
import java.util.zip.ZipFile
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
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
//
// Google's map, work package 7 of ANDROID.md, by Marc's "Yes to 1-3" of 2026-12-23: the Maps
// SDK for Android, play-services-maps 20.1.0 (2026-10-13), the newest stable on Google's Maven
// that day. It brings in play-services-base, -basement and -tasks of its own group, and no other
// library of Google Play services comes in: location still comes from the platform's GPS
// provider. Those bring in androidx.fragment at 1.0.0 and 1.1.0, whose FragmentActivity lint
// flags against the ActivityResult API that MainActivity asks for permissions with, although the
// app has no fragment and MainActivity is no FragmentActivity. So fragment is pinned at 1.8.9
// (2025-08-13), the newest whose dependencies the app already has at the same version or newer,
// so that it changes no other library: 1.9 would raise androidx.tracing to 2.0.0 for the whole app.
//
// Outlines, work package 3, by the same "Yes to 1-3", to "2. May MapLibre for Android go into the
// Android build?": MapLibre Native Android as android-sdk-opengl 13.8.0 (2026-11-25), from Maven
// Central, the newest stable release that is a week old, since 13.8.1 came out on 2026-12-22. Its
// 64-bit native libraries are 16 KB aligned, which ci/check-native-alignment.py checks in the
// bundle. The default android-sdk renders with Vulkan alone and declares it required. It brings in
// MapLibre's geojson, turf and gestures libraries, OkHttp, Okio, Gson, Timber and Kotlin's
// coroutines from Maven Central, and AndroidX from Google's Maven, and it raises Kotlin's
// coroutines from 1.9.0 to 1.10.2 for the whole app. No plugin or annotation library of MapLibre's
// comes in.

plugins {
    id("com.android.application") version "9.4.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
}

// The Maps key of Google's map (ANDROID.md, decision f), which ci/android-bundle.sh alone passes,
// as SPEEDTRACK_MAPS_API_KEY, from the repository variable MAPS_API_KEY that Marc sets. It is no
// credential, because every installed copy of the app carries it, and a cap on its API in its
// Cloud project bounds its misuse, but it is printed nowhere all the same. Every other build has
// none, and its map's place says so. ci/android-bundle.sh checks the same pattern before Gradle
// starts, and this check covers any other way of building with the variable set.
val mapsApiKey: String = providers.environmentVariable("SPEEDTRACK_MAPS_API_KEY").getOrElse("")
check(mapsApiKey.isEmpty() || Regex("AIza[0-9A-Za-z_-]{35}").matches(mapsApiKey)) {
    "SPEEDTRACK_MAPS_API_KEY is neither empty nor a Maps key"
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
        // The meta-data com.google.android.geo.API_KEY of AndroidManifest.xml, which Google's map
        // reads.
        manifestPlaceholders["mapsApiKey"] = mapsApiKey
    }

    buildTypes {
        release {
            // Unsigned: play.yml's sign job signs the bundle with the upload key. No R8 yet, which
            // would need rules for what Compose and the logic keep; phase 2 can turn it on.
            isMinifyEnabled = false
        }
        debug {
            // MapLibre's native code for phones, arm64-v8a, and for the emulator, x86_64, alone, in
            // the debug APK and the emulator test's, as ANDROID.md plans. The release bundle keeps
            // every ABI that MapLibre ships, and Play gives each phone the one it needs.
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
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
    implementation("com.google.android.gms:play-services-maps:20.1.0")
    implementation("androidx.fragment:fragment:1.8.9")
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.0")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.5.0")
}

/**
 * The assets that the app takes from outside src/main/assets at build time, each from its one
 * source: App/OverviewMap.dat, the built-in overview that both apps draw on the online map
 * without internet and as the Outlines map; App/MapGlyphs, the label font of Outlines and
 * OpenStreetMap with its licence, which MapLibre reads as asset://MapGlyphs/; App/CountryMaps.json,
 * the list of the countries that Settings downloads for OpenStreetMap and the map server
 * publishes; and the open source notices that the AARs of Google Play services carry.
 * Each such AAR holds third_party_licenses.txt, the notices one after another, each under a line
 * with its name, and third_party_licenses.json, which says where each starts and how long it is.
 * They come from the AARs that the build resolved and checked against
 * gradle/verification-metadata.xml, each text once, under the names of all that share it, for the
 * Licences page.
 */
abstract class SharedAssets : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val overview: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val glyphs: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val countries: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val playServices: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun write() {
        val folder = output.get().asFile
        folder.deleteRecursively()
        File(folder, "licences").mkdirs()
        overview.get().asFile.copyTo(File(folder, "OverviewMap.dat"))
        glyphs.get().asFile.copyRecursively(File(folder, "MapGlyphs"))
        countries.get().asFile.copyTo(File(folder, "CountryMaps.json"))
        File(folder, "licences/play-services.txt").writeText(notices(playServices.files.sortedBy { it.name }))
    }

    private fun notices(archives: List<File>): String {
        check(archives.isNotEmpty()) { "the build has no AAR of Google Play services" }
        // Each text, without the blank lines around it, and the names whose notice it is.
        val names = linkedMapOf<String, MutableSet<String>>()
        for (archive in archives) {
            ZipFile(archive).use { zip ->
                fun read(entry: String): ByteArray = zip.getEntry(entry)?.let { found ->
                    zip.getInputStream(found).use { it.readBytes() }
                } ?: error("${archive.name} holds no $entry")
                val text = read("third_party_licenses.txt")
                val index = JsonSlurper().parseText(read("third_party_licenses.json").toString(Charsets.UTF_8))
                for ((name, place) in index as Map<*, *>) {
                    val start = ((place as Map<*, *>)["start"] as Number).toInt()
                    val length = (place["length"] as Number).toInt()
                    // Each notice stands under a line with its name, so an index that does not fit
                    // the text fails the build rather than show the wrong text.
                    val heading = "\n\n$name:\n\n".toByteArray()
                    check(
                        start >= heading.size && length >= 0 && start + length <= text.size &&
                            text.copyOfRange(start - heading.size, start).contentEquals(heading),
                    ) { "the notice of $name in ${archive.name} is not where its index says" }
                    names.getOrPut(String(text, start, length, Charsets.UTF_8).trim('\n')) { sortedSetOf() } += "$name"
                }
            }
        }
        val from = archives.joinToString { it.name.removeSuffix(".aar") }
        return "From $from.\n\n" +
            names.entries.sortedBy { it.value.first().lowercase() }
                .joinToString("\n\n") { (text, of) -> "${of.joinToString()}:\n\n$text" } + "\n"
    }
}

androidComponents {
    onVariants { variant ->
        val assets = tasks.register<SharedAssets>("${variant.name}SharedAssets") {
            overview = layout.projectDirectory.file("../../App/OverviewMap.dat")
            glyphs = layout.projectDirectory.dir("../../App/MapGlyphs")
            countries = layout.projectDirectory.file("../../App/CountryMaps.json")
            // The AARs themselves, as Gradle fetched and checked them for this variant.
            playServices.from(
                variant.runtimeConfiguration.incoming.artifactView {
                    componentFilter { it is ModuleComponentIdentifier && it.group == "com.google.android.gms" }
                    attributes { attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "aar") }
                }.files,
            )
        }
        variant.sources.assets?.addGeneratedSourceDirectory(assets, SharedAssets::output)
    }
}

tasks.withType<Test>().configureEach {
    // LicencesTest, MapsTest and CountryMapStoreTest read the debug build's generated assets too.
    val shared = tasks.named<SharedAssets>("debugSharedAssets").flatMap { it.output }
    inputs.dir(shared).withPropertyName("sharedAssets").withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgumentProviders += CommandLineArgumentProvider {
        listOf("-Dspeedtrack.sharedAssets=${shared.get().asFile.path}")
    }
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
