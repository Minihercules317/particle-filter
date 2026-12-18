pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://maven.neoforged.net/releases") { name = "NeoForged" }
        maven("https://maven.kikugie.dev/releases") { name = "KikuGie Releases" }
    }
}

plugins {
    id("dev.kikugie.stonecutter") version "0.9.8"
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

// Three mods, each a Stonecutter branch with its own source: core/ (Filter Core), particle/ (Particle Filter) and
// render/ (Render Filter), the last two needing the core. Each has one build per Minecraft version and loader, as
// <branch>/versions/<mc>-<loader>, and all use the root's build.<loader>.gradle.kts. A branch's source is shared by its
// builds; `//? if ...` comments switch the parts that differ (see stonecutter.gradle.kts).
stonecutter {
    create(rootProject) {
        for (mod in listOf("core", "particle")) branch(mod) {
            // Inside the branch, so these are the branch's versions (the tree has none of its own).
            version("1.21.1-neoforge", "1.21.1").buildscript("../build.neoforge.gradle.kts")
            version("1.20.1-forge", "1.20.1").buildscript("../build.forge.gradle.kts")
        }
        // Render Filter needs Flywheel 1.x, so it is built for NeoForge 1.21.1 only. While another version is active,
        // this branch is inactive.
        branch("render") {
            version("1.21.1-neoforge", "1.21.1").buildscript("../build.neoforge.gradle.kts")
        }
        vcsVersion = "1.21.1-neoforge"
    }
}

rootProject.name = "particlefilter"
