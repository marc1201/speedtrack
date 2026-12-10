// The Kotlin mirror of the Swift logic in App/, a build of its own. PORTING.md says how it works,
// build.gradle.kts why these versions.
pluginManagement {
    repositories {
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "logic"
