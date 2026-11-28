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
    }
}
rootProject.name = "Kept"
include(":app")

// relate-memory (the memory library) has no Maven package yet, so it is built from its own repo next to this one.
// Its Android module needs Relate built first: run kotlin/scripts/build-relate-android.sh there once.
// Another location: relateMemory.dir=/path/to/relate-memory/kotlin in local.properties.
val relateMemoryDir: String = file("local.properties").takeIf { it.exists() }?.readLines()
    ?.firstOrNull { it.trim().startsWith("relateMemory.dir=") }?.substringAfter('=')?.trim()
    ?: "../learn_neo4j/kotlin"
check(file(relateMemoryDir).resolve("settings.gradle.kts").exists()) {
    "relate-memory not found at ${file(relateMemoryDir)}: clone https://github.com/pramodthe/relate-memory " +
        "and set relateMemory.dir=<its kotlin folder> in local.properties"
}
includeBuild(relateMemoryDir) {
    dependencySubstitution {
        substitute(module("io.github.pramodthe:relate-memory-android")).using(project(":android"))
    }
}
