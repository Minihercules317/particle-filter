// Build of one mod for one Forge version (1.20.1 and older); Stonecutter runs it once per <branch>/versions/<mc>-forge,
// for Filter Core (branch core) and Particle Filter (branch particle, which builds on the core of the same version).
plugins {
    id("net.neoforged.moddev.legacyforge") version "2.0.148"
    id("neoforge-mutex")
}

val modId = property("mod.id") as String
val modVersion = property("mod.version") as String
val coreVersion = property("core.mod.version") as String
val javaVersion = (property("java") as String).toInt()
val loaderRange = property("mod.loader_range") as String
val mcRange = property("mod.mc_range") as String
val packFormat = property("mod.pack_format").toString()

/** Filter Core's build of this version, for Particle Filter; null in the core's own build. */
val core: Project? = if (sc.node.branch.id == "core") null else sc.node.sibling("core")!!.project
if (core != null) evaluationDependsOn(core.path)
val coreMain: SourceSet? = core?.the<SourceSetContainer>()?.getByName("main")
if (core != null) {
    // The filter mods use the core only through its API (gradle/core-api-check.gradle.kts).
    extra["moduleSources"] = rootProject.file("${sc.node.branch.id}/src/main/java")
    apply(from = rootProject.file("gradle/core-api-check.gradle.kts"))
}

version = "$modVersion+${sc.current.version}"
group = modId
base.archivesName = "$modId-forge"

java.toolchain.languageVersion = JavaLanguageVersion.of(javaVersion)

legacyForge {
    version = property("deps.forge") as String

    // Unit tests in src/test use Minecraft's plain classes (AABB, BlockPos) without starting the game.
    addModdingDependenciesTo(sourceSets.test.get())
}

// Forge runs on SRG names, so each mod's mixins need a refmap of their own and the jar is reobfuscated (the dev jar
// goes to build/devlibs).
mixin {
    add(sourceSets.main.get(), "$modId.refmap.json")
    config("$modId.mixins.json")
}

dependencies {
    // ModDevGradle gives a project dependency's Mojang-named classes, as the dev game runs on.
    if (core != null) implementation(project(core.path))
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    annotationProcessor("org.spongepowered:mixin:0.8.5:processor")
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        // Every compiler warning stops the build, so CI catches them (CONTRIBUTING.md, "Conventions"), except three
        // that the shared source can't follow on this pinned Forge: it marks vanilla's registries (which the code
        // shares with NeoForge) and its own mod-loading context getters as deprecated or for removal, and the Mixin
        // processor leaves some annotations unclaimed.
        options.compilerArgs.addAll(listOf("-Xlint:all,-deprecation,-removal,-processing", "-Werror"))
    }

    // Unit tests run as part of `build`, once per version; a failing test fails the build.
    test {
        useJUnitPlatform()
        // Minecraft's logging setup writes logs/ into the working directory, so keep that inside build/.
        val testRunDir = layout.buildDirectory.dir("test-run").get().asFile
        workingDir = testRunDir
        doFirst { testRunDir.mkdirs() }
    }

    processResources {
        val props = mapOf(
            "version" to modVersion,
            "core_version" to coreVersion,
            "loader" to "forge",
            "required" to "mandatory = true",
            "loader_range" to loaderRange,
            "mc_range" to mcRange,
            "java" to "JAVA_$javaVersion",
            "pack_format" to packFormat,
            "refmap" to "\n  \"refmap\": \"$modId.refmap.json\",",
        )
        inputs.properties(props)
        filesMatching(listOf("META-INF/mods.toml", "*.mixins.json", "pack.mcmeta")) { expand(props) }
    }

    // NeoForge reads the mixin config from mods.toml; Forge 1.20.1 from the jar's manifest.
    jar {
        manifest.attributes("MixinConfigs" to "$modId.mixins.json")
    }

    // Copies the jar to build/libs/<version>/ at the root, next to the other versions' jars of the same mod version.
    register<Copy>("buildAndCollect") {
        group = "build"
        from(named<Jar>("reobfJar").flatMap { it.archiveFile })
        into(rootProject.layout.buildDirectory.dir("libs/$modVersion"))
    }

    named("createMinecraftArtifacts") {
        dependsOn("stonecutterGenerate")
    }
}

// Particle Filter's build also has the dev runs, with the core loaded beside it, and the in-game tests (runClientTest):
// a third mod that plays through Particle Filter in a real game. Never in the jar.
if (core != null) {
    val runDir = rootProject.file("run/${project.name}")
    val gametest: SourceSet by sourceSets.creating
    val gameTestDir = rootProject.file("run/${project.name}-test")

    // Forge 1.20.1 dev runs apply only the mixin configs named on the command line: the core's too.
    mixin {
        config("filtercore.mixins.json")
    }

    legacyForge {
        runs {
            register("client") {
                gameDirectory = runDir
                client()
            }
            register("clientTest") {
                gameDirectory = gameTestDir
                client()
                sourceSet = gametest
                programArguments.addAll("--width", "1280", "--height", "720")
                jvmArguments.add("-Xmx2G")
                systemProperty("pftest.only", providers.gradleProperty("only").getOrElse(""))
                programArguments.addAll("--mixin.config", "pftest.mixins.json")
            }
        }

        mods {
            val filterCore = register("filtercore") {
                sourceSet(coreMain!!)
            }
            val main = register(modId) {
                sourceSet(sourceSets.main.get())
            }
            val tests = register("pftest") {
                sourceSet(gametest)
            }
            runs.named("client") { loadedMods = setOf(filterCore.get(), main.get()) }
            runs.named("clientTest") { loadedMods = setOf(filterCore.get(), main.get(), tests.get()) }
        }

        addModdingDependenciesTo(gametest)
    }

    dependencies {
        "gametestImplementation"(sourceSets.main.get().output)
        "gametestImplementation"(project(core.path))
    }

    tasks {
        // Starts the in-game tests from scratch: a new world, default settings, and no window, sound or vsync (a
        // window nobody sees never gets its turn to draw). Results go to run/<version>-test/results.txt.
        named("runClientTest") {
            doFirst {
                delete(gameTestDir.resolve("saves"), gameTestDir.resolve("screenshots"), gameTestDir.resolve("results.txt"),
                    gameTestDir.resolve("config/filtercore.json"), gameTestDir.resolve("config/particlefilter.json"))
                gameTestDir.resolve("config").mkdirs()
                gameTestDir.resolve("config/fml.toml").writeText("earlyWindowControl = false\n")
                gameTestDir.resolve("options.txt").writeText(listOf("onboardAccessibility:false", "enableVsync:false", "maxFps:60",
                    "pauseOnLostFocus:false", "guiScale:2", "renderDistance:4", "simulationDistance:5", "tutorialStep:none",
                    "joinedFirstServer:true", "soundCategory_master:0.0").joinToString("\n", postfix = "\n"))
            }
        }

        // `build` doesn't play them, but does check that they still compile.
        check {
            dependsOn(gametest.classesTaskName)
        }

        named<ProcessResources>(gametest.processResourcesTaskName) {
            val props = mapOf("java" to "JAVA_$javaVersion", "pack_format" to packFormat, "required" to "mandatory = true")
            inputs.properties(props)
            filesMatching(listOf("META-INF/mods.toml", "*.mixins.json", "pack.mcmeta")) { expand(props) }
        }
    }
}
