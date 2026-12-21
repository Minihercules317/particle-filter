// Build of one mod for one NeoForge version; Stonecutter runs it once per <branch>/versions/<mc>-neoforge, for Filter
// Core (branch core), Particle Filter (branch particle) and Render Filter (branch render, 1.21.1 only); the last two
// build on the core of the same version.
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

val branch = sc.node.branch.id
val isRender = branch == "render"
/** Filter Core's build of this version, for the filter mods; null in the core's own build. */
val core: Project? = if (branch == "core") null else sc.node.sibling("core")!!.project
if (core != null) evaluationDependsOn(core.path)
val coreMain: SourceSet? = core?.the<SourceSetContainer>()?.getByName("main")
if (core != null) {
    // The filter mods use the core only through its API (gradle/core-api-check.gradle.kts).
    extra["moduleSources"] = rootProject.file("${sc.node.branch.id}/src/main/java")
    apply(from = rootProject.file("gradle/core-api-check.gradle.kts"))
}

version = "$modVersion+${sc.current.version}"
group = modId
base.archivesName = "$modId-neoforge"

java.toolchain.languageVersion = JavaLanguageVersion.of(javaVersion)

if (isRender) repositories {
    maven("https://maven.createmod.net") { name = "Create" } // Create, Ponder, Flywheel
    maven("https://maven.ithundxr.dev/snapshots") { name = "Registrate" }
    maven("https://api.modrinth.com/maven") { name = "Modrinth"; content { includeGroup("maven.modrinth") } }
    maven("https://modmaven.dev") { name = "ModMaven"; content { includeGroup("mekanism") } }
}

neoForge {
    version = property("deps.neoforge") as String

    // Unit tests in src/test use Minecraft's plain classes (AABB, BlockPos) without starting the game.
    addModdingDependenciesTo(sourceSets.test.get())
}

// Render Filter's dependencies. The mod itself compiles against Flywheel's API only; dev runs also load Create, so
// there is something Flywheel draws. Versions as in Create's guide for addons on NeoForge 1.21.1
// (wiki.createmod.net/developers/depend-on-create); Mekanism's as in the owner's ATM10 To the Sky.
val createVersion = "6.0.10-280"
val ponderVersion = "1.0.82+mc1.21.1"
val flywheelVersion = "1.0.6"
val registrateVersion = "MC1.21-1.3.0+67"
val mekanismVersion = "1.21.1-10.7.19.85"
// -Pshaders=true: dev runs and the bench load Sodium + Iris (the versions in the owner's ATM10 To the Sky), and the bench
// turns a shader pack on (-PshaderPack=..., from the untracked render/shaderpacks/ folder).
val renderShaders = isRender && providers.gradleProperty("shaders").getOrElse("false").toBoolean()
val renderShaderPack = providers.gradleProperty("shaderPack").getOrElse("ComplementaryReimagined_r5.9.3.zip")
val renderShaderPackDir = rootProject.file("render/shaderpacks")
// -PnoFlywheel=true: the dev client runs without Flywheel and Create (Flywheel is optional), to check Render Filter
// starts and works without them. The bench always has them: its scenes are built from Create's blocks.
val renderNoFlywheel = isRender && providers.gradleProperty("noFlywheel").getOrElse("false").toBoolean()

dependencies {
    if (core != null) implementation(project(core.path))
    if (isRender) {
        compileOnly("dev.engine-room.flywheel:flywheel-neoforge-api-1.21.1:$flywheelVersion")
        if (!renderNoFlywheel) {
            runtimeOnly("dev.engine-room.flywheel:flywheel-neoforge-1.21.1:$flywheelVersion")
            runtimeOnly("com.simibubi.create:create-1.21.1:$createVersion:slim") { isTransitive = false }
            runtimeOnly("net.createmod.ponder:ponder-neoforge:$ponderVersion")
            runtimeOnly("com.tterrag.registrate:Registrate:$registrateVersion")
        }
        if (renderShaders) {
            runtimeOnly("maven.modrinth:sodium:mc1.21.1-0.6.13-neoforge")
            runtimeOnly("maven.modrinth:iris:1.8.12+1.21.1-neoforge")
        }
    }
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        // Every compiler warning stops the build, so CI catches them (CONTRIBUTING.md, "Conventions").
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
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

// Each filter mod's build also has the dev runs, with the core loaded beside it, and a third mod that is never in the
// jar (src/gametest): Particle Filter's in-game tests (runClientTest), which play through it in a real game, and
// Render Filter's bench (runBench), which checks hiding and measures frame times.
if (core != null) {
    // Both filter mods have a 1.21.1-neoforge build, so Render Filter's run folders carry its name.
    val runName = if (isRender) "render-${project.name}" else project.name
    val runDir = rootProject.file("run/$runName")
    val gametest: SourceSet by sourceSets.creating
    val gameTestDir = rootProject.file(if (isRender) "run/$runName-bench" else "run/$runName-test")
    val testRun = if (isRender) "bench" else "clientTest"

    neoForge {
        runs {
            register("client") {
                gameDirectory = runDir
                client()
                // Render Filter's /renderfilter dev commands (test rules, A/B tests, profiling) exist only in dev runs.
                if (isRender) systemProperty("renderfilter.dev", "true")
            }
            register(testRun) {
                gameDirectory = gameTestDir
                client()
                sourceSet = gametest
                if (isRender) {
                    programArguments.addAll("--width", "1920", "--height", "1080")
                    jvmArguments.addAll("-Xmx4G", "-XX:+UseG1GC")
                    systemProperty("rfbench.only", providers.gradleProperty("only").getOrElse(""))
                    systemProperty("rfbench.blockSeconds", providers.gradleProperty("blockSeconds").getOrElse("8"))
                    systemProperty("rfbench.shaders", renderShaders.toString())
                    systemProperty("rfbench.side", providers.gradleProperty("side").getOrElse("24"))
                    systemProperty("rfbench.blocks", providers.gradleProperty("blocks").getOrElse("6"))
                    systemProperty("rfbench.mixedBlocks", providers.gradleProperty("mixedBlocks").getOrElse("4"))
                    systemProperty("rfbench.freezeTop", providers.gradleProperty("freezeTop").getOrElse("5"))
                    systemProperty("renderfilter.freezeReplay", providers.gradleProperty("freezeReplay").getOrElse("false"))
                    systemProperty("renderfilter.dev", "true")
                } else {
                    programArguments.addAll("--width", "1280", "--height", "720")
                    jvmArguments.add("-Xmx2G")
                    systemProperty("pftest.only", providers.gradleProperty("only").getOrElse(""))
                }
            }
        }

        mods {
            val filterCore = register("filtercore") {
                sourceSet(coreMain!!)
            }
            val main = register(modId) {
                sourceSet(sourceSets.main.get())
            }
            val tests = register(if (isRender) "rfbench" else "pftest") {
                sourceSet(gametest)
            }
            runs.named("client") { loadedMods = setOf(filterCore.get(), main.get()) }
            runs.named(testRun) { loadedMods = setOf(filterCore.get(), main.get(), tests.get()) }
        }

        addModdingDependenciesTo(gametest)
    }

    dependencies {
        "gametestImplementation"(sourceSets.main.get().output)
        "gametestImplementation"(project(core.path))
    }

    if (isRender) {
        // The bench sees what the mod compiles and runs with (Flywheel), and builds its world from Create and Mekanism.
        configurations["gametestCompileOnly"].extendsFrom(configurations.compileOnly.get())
        configurations["gametestRuntimeOnly"].extendsFrom(configurations.runtimeOnly.get())
        dependencies {
            "gametestImplementation"("com.simibubi.create:create-1.21.1:$createVersion:slim") { isTransitive = false }
            "gametestImplementation"("net.createmod.ponder:ponder-neoforge:$ponderVersion")
            "gametestImplementation"("com.tterrag.registrate:Registrate:$registrateVersion")
            // A second mod with heavy renderers for the bench's mixed scene.
            "gametestRuntimeOnly"("mekanism:Mekanism:$mekanismVersion") { isTransitive = false }
            "gametestRuntimeOnly"("mekanism:Mekanism:$mekanismVersion:generators") { isTransitive = false }
        }

        tasks {
            // A fresh bench world and default settings each run; no vsync or FPS cap, so frame times show the real cost.
            named("runBench") {
                doFirst {
                    delete(gameTestDir.resolve("saves"), gameTestDir.resolve("screenshots"), gameTestDir.resolve("results.txt"),
                        gameTestDir.resolve("renderfilter"), gameTestDir.resolve("config/filtercore.json"))
                    gameTestDir.resolve("config").mkdirs()
                    gameTestDir.resolve("config/fml.toml").writeText("earlyWindowControl = false\n")
                    gameTestDir.resolve("options.txt").writeText(listOf("onboardAccessibility:false", "enableVsync:false", "maxFps:260",
                        "pauseOnLostFocus:false", "guiScale:2", "renderDistance:8", "simulationDistance:8", "tutorialStep:none",
                        "joinedFirstServer:true", "soundCategory_master:0.0", "fov:0.0", "entityDistanceScaling:5.0").joinToString("\n", postfix = "\n"))
                    delete(gameTestDir.resolve("config/iris.properties"), gameTestDir.resolve("shaderpacks"))
                    if (renderShaders) {
                        copy { from(renderShaderPackDir.resolve(renderShaderPack)); into(gameTestDir.resolve("shaderpacks")) }
                        gameTestDir.resolve("config/iris.properties").writeText(
                            "enableShaders=true\nshaderPack=$renderShaderPack\nmaxShadowRenderDistance=12\ndisableUpdateMessage=true\n")
                    }
                }
            }
        }
    }

    tasks {
        // Starts the in-game tests from scratch: a new world, default settings, and no window, sound or vsync (a
        // window nobody sees never gets its turn to draw). Results go to run/<version>-test/results.txt.
        if (!isRender) named("runClientTest") {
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
