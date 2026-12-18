// Build for one Forge version (1.20.1 and older); Stonecutter runs it once per versions/<mc>-forge.
plugins {
    id("net.neoforged.moddev.legacyforge") version "2.0.148"
    id("neoforge-mutex")
}

val modId = property("mod.id") as String
val modVersion = property("mod.version") as String
val javaVersion = (property("java") as String).toInt()
val runDir = rootProject.file("run/${project.name}")
val loaderRange = property("mod.loader_range") as String
val mcRange = property("mod.mc_range") as String
val packFormat = property("mod.pack_format").toString()

// In-game tests (runClientTest): a second mod that plays through Particle Filter in a real game. Never in the jar.
val gametest: SourceSet by sourceSets.creating
val gameTestDir = rootProject.file("run/${project.name}-test")

version = "$modVersion+${sc.current.version}"
group = modId
base.archivesName = "$modId-forge"

java.toolchain.languageVersion = JavaLanguageVersion.of(javaVersion)

legacyForge {
    version = property("deps.forge") as String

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
            // NeoForge reads the mixin config from mods.toml; Forge 1.20.1 needs it named here.
            programArguments.addAll("--mixin.config", "pftest.mixins.json")
        }
    }

    mods {
        val main = register(modId) {
            sourceSet(sourceSets.main.get())
        }
        val tests = register("pftest") {
            sourceSet(gametest)
        }
        runs.named("client") { loadedMods = setOf(main.get()) }
        runs.named("clientTest") { loadedMods = setOf(main.get(), tests.get()) }
    }

    // Unit tests in src/test use Minecraft's plain classes (AABB, BlockPos) without starting the game.
    addModdingDependenciesTo(sourceSets.test.get())
    addModdingDependenciesTo(gametest)
}

// Forge runs on SRG names, so mixins need a refmap and the jar is reobfuscated (the dev jar goes to build/devlibs).
mixin {
    add(sourceSets.main.get(), "$modId.refmap.json")
    config("$modId.mixins.json")
    config("filtercore.mixins.json")
}

dependencies {
    "gametestImplementation"(sourceSets.main.get().output)
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    annotationProcessor("org.spongepowered:mixin:0.8.5:processor")
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
    }

    // Starts the in-game tests from scratch: a new world, default settings, and no window, sound or vsync (a window
    // nobody sees never gets its turn to draw). Results go to run/<version>-test/results.txt.
    named("runClientTest") {
        doFirst {
            delete(gameTestDir.resolve("saves"), gameTestDir.resolve("screenshots"), gameTestDir.resolve("results.txt"),
                gameTestDir.resolve("config/particlefilter.json"))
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

    named<ProcessResources>(gametest.processResourcesTaskName) {
        val props = mapOf("java" to "JAVA_$javaVersion", "pack_format" to packFormat, "required" to "mandatory = true")
        inputs.properties(props)
        filesMatching(listOf("META-INF/mods.toml", "*.mixins.json", "pack.mcmeta")) { expand(props) }
    }

    jar {
        manifest.attributes("MixinConfigs" to "$modId.mixins.json,filtercore.mixins.json")
    }

    register<Copy>("buildAndCollect") {
        group = "build"
        from(named<Jar>("reobfJar").flatMap { it.archiveFile })
        into(rootProject.layout.buildDirectory.dir("libs/$modVersion"))
    }

    named("createMinecraftArtifacts") {
        dependsOn("stonecutterGenerate")
    }
}
