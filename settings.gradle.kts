pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // relate-memory's packages: its GitHub repo's "maven" branch is a Maven folder.
        maven("https://raw.githubusercontent.com/pramodthe/relate-memory/maven") {
            content { includeGroup("io.github.pramodthe") }
        }
    }
}
rootProject.name = "Kept"
include(":app")

// relate-memory comes as pinned packages (app/build.gradle.kts). To try a change to the library itself, build it from
// its repo instead: set relateMemory.dir=<the repo's kotlin folder> in local.properties (its Android module needs
// Relate built first: run kotlin/scripts/build-relate-android.sh there once).
val relateMemoryDir: String? = file("local.properties").takeIf { it.exists() }?.readLines()
    ?.firstOrNull { it.trim().startsWith("relateMemory.dir=") }?.substringAfter('=')?.trim()
if (relateMemoryDir != null) {
    check(file(relateMemoryDir).resolve("settings.gradle.kts").exists()) { "relate-memory not found at ${file(relateMemoryDir)}" }
    includeBuild(relateMemoryDir) {
        dependencySubstitution {
            substitute(module("io.github.pramodthe:relate-memory-android")).using(project(":android"))
            substitute(module("io.github.pramodthe:relate-memory-adk")).using(project(":adk"))
        }
    }
}
