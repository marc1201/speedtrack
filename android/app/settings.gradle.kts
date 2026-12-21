// The Android app, a build of its own beside android/logic, which it takes in as an included build
// for the logic. It runs with the wrapper of android/logic: android/logic/gradlew -p android/app.
// build.gradle.kts says why these versions, ../logic/PORTING.md how the builds are pinned.
pluginManagement {
    repositories {
        // Google's own groups come from Google's Maven alone, by Marc's word of 2026-12-21, and
        // nothing else comes from there. Everything else comes from Maven Central.
        exclusiveContent {
            forRepository { google() }
            filter {
                includeGroupByRegex("""com\.android(\..+)?""")
                includeGroupByRegex("""androidx\..+""")
                includeGroupByRegex("""com\.google\.android\..+""")
                includeGroupByRegex("""com\.google\.testing\.platform""")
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
                includeGroupByRegex("""com\.google\.android\..+""")
                includeGroupByRegex("""com\.google\.testing\.platform""")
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
