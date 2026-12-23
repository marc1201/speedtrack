// The Android app, a build of its own beside android/logic, which it takes in as an included build
// for the logic. It runs with the wrapper of android/logic: android/logic/gradlew -p android/app.
// build.gradle.kts says why these versions, ../logic/PORTING.md how the builds are pinned.
pluginManagement {
    repositories {
        // The Android Gradle plugin's and AndroidX's groups come from Google's Maven alone, by
        // Marc's word of 2026-12-21, and nothing else comes from there. Google Play services
        // (com.google.android.gms) is not among them: no plugin needs it, and only the libraries
        // below get it. Everything else comes from Maven Central.
        exclusiveContent {
            forRepository { google() }
            filter {
                includeGroupByRegex("""com\.android(\..+)?""")
                includeGroupByRegex("""androidx\..+""")
            }
        }
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        exclusiveContent {
            forRepository { google() }
            filter {
                includeGroupByRegex("""com\.android(\..+)?""")
                includeGroupByRegex("""androidx\..+""")
                // Google Play services, for libraries only, by Marc's "Yes to 1-3" of
                // 2026-12-23, to the question "May Google Play services' map library go into the
                // Android build?": play-services-maps, which build.gradle.kts declares, and the
                // libraries of its group that it brings in.
                includeGroup("com.google.android.gms")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "app"

includeBuild("../logic") {
    dependencySubstitution {
        substitute(module("speedtrack:logic")).using(project(":"))
    }
}
