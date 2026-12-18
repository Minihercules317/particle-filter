// Build of one mod for one NeoForge version; Stonecutter runs it once per <branch>/versions/<mc>-neoforge, for Filter
// Core (branch core) and Particle Filter (branch particle, which builds on the core of the same version).
plugins {
    id("net.neoforged.moddev") version "2.0.148"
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

version = "$modVersion+${sc.current.version}"
group = modId
base.archivesName = "$modId-neoforge"

java.toolchain.languageVersion = JavaLanguageVersion.of(javaVersion)

neoForge {
    version = property("deps.neoforge") as String

    // Unit tests in src/test use Minecraft's plain classes (AABB, BlockPos) without starting the game.
    addModdingDependenciesTo(sourceSets.test.get())
}

dependencies {
    if (core != null) implementation(project(core.path))
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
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
            "loader" to "neoforge",
            "loader_range" to loaderRange,
            "mc_range" to mcRange,
            "java" to "JAVA_$javaVersion",
            "pack_format" to packFormat,
            "refmap" to "",
            "required" to "type = \"required\"",
        )
        inputs.properties(props)
        filesMatching(listOf("META-INF/mods.toml", "*.mixins.json", "pack.mcmeta")) { expand(props) }
        rename("mods.toml", "neoforge.mods.toml")
    }

    // Copies the jar to build/libs/<version>/ at the root, next to the other versions' jars of the same mod version.
    register<Copy>("buildAndCollect") {
        group = "build"
        from(jar.flatMap { it.archiveFile })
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

    neoForge {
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
            val props = mapOf("java" to "JAVA_$javaVersion", "pack_format" to packFormat, "required" to "type = \"required\"")
            inputs.properties(props)
            filesMatching(listOf("META-INF/mods.toml", "*.mixins.json", "pack.mcmeta")) { expand(props) }
            rename("mods.toml", "neoforge.mods.toml")
        }
    }
}
