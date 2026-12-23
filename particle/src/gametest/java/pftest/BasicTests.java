package pftest;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.particle.FireworkParticles;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import org.lwjgl.glfw.GLFW;
//? if >1.20.1 {
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.world.item.component.FireworkExplosion;
//?} else {
/*import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
*///?}
//? if neoforge {
import net.neoforged.neoforge.client.ClientCommandHandler;
//?} else {
/*import net.minecraftforge.client.ClientCommandHandler;
*///?}
import filtercore.api.ModuleRegistries;
import filtercore.config.FilterMode;
import filtercore.config.CoreConfig;
import filtercore.gui.MenuWalking;
import filtercore.gui.FilterMenuScreen;
import filtercore.gui.page.HiddenPage;
import filtercore.gui.page.ZonesPage;
import particlefilter.filter.ParticlePattern;
import particlefilter.filter.SpawnObservers;
import filtercore.gui.page.ScanPage;
import filtercore.scan.Scan;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static pftest.Runner.test;
import static pftest.Spots.A;
import static pftest.Spots.B;
import static pftest.Spots.scan;
import static pftest.Spots.spawn;

/** Hiding particles in the running game: the hooks into it, rules, the config file and keybinds. */
final class BasicTests {

    static final String MOVED_ZONES = "zones kept under a world's name move to its save folder";

    private static final BlockParticleOption STONE = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STONE.defaultBlockState());
    private static final BlockParticleOption IRON_ORE = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_ORE.defaultBlockState());

    private BasicTests() {}

    /** On the title screen: a zone as 1.2.0 saved it, under the name of the world about to be opened. */
    static void beforeJoining() {
        try {
            java.nio.file.Files.writeString(Game.configFile(), """
                {"zones": [{"id": "old", "name": "Old zone", "world": "%s", "dimension": "minecraft:overworld",
                  "x": 0, "y": 100, "z": 0, "width": 5, "height": 5, "length": 5, "particles": ["minecraft:smoke"]}]}
                """.formatted(Game.WORLD_NAME));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        Game.run(() -> CoreConfig.load(Game.configFile()));
    }

    /** Runs /reload on [server], which reloads its data packs and sends the client their tags. */
    private static void reload(IntegratedServer server) {
        server.submit(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload")).join();
    }

    static void register() {
        test(MOVED_ZONES, () -> {
            Check.equal("the zone's world", List.of(Game.WORLD_FOLDER), Game.get(() -> CoreConfig.zones().stream().map(z -> z.world).toList()));
            Check.equal("zones in this world", 1, Game.get(() -> CoreConfig.zonesHere().size()));
            Check.that("the zone doesn't hide smoke", Game.hides(ParticleTypes.SMOKE, new net.minecraft.core.BlockPos(0, 101, 0)));
        });

        test("a scan lists what spawned, with the block it was made from", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 5), spawn(STONE, A, 3));
            Check.equal("smoke", 5, Game.get(() -> Scan.result(ParticlePattern.KIND, "minecraft:smoke").count()));
            Check.equal("stone dust", 3, Game.get(() -> Scan.result(ParticlePattern.KIND, "minecraft:block@minecraft:stone").count()));
        });

        test("Everywhere hides a particle everywhere, and is saved", () -> {
            scan(spawn(ParticleTypes.SMOKE, A, 5), spawn(ParticleTypes.FLAME, A, 5));
            Menu.open(ScanPage.ID);
            Menu.click(Menu.everywhere("minecraft:smoke"));
            Check.that("smoke still appears", Game.hides(ParticleTypes.SMOKE, A) && Game.hides(ParticleTypes.SMOKE, B));
            Check.that("flame is hidden too", !Game.hides(ParticleTypes.FLAME, A));
            Check.that("the rule wasn't saved", Game.savedConfig().contains("minecraft:smoke"));
            Menu.click(Menu.everywhere("minecraft:smoke"));
            Check.that("smoke stays hidden after switching it off", !Game.hides(ParticleTypes.SMOKE, A));
        });

        test("Enter on the Hidden page hides a block tag", () -> {
            //? if >1.20.1 {
            String tag = "#c:ores";
            //?} else {
            /*String tag = "#forge:ores";
            *///?}
            Menu.open(HiddenPage.ID);
            Menu.click(Menu.fields().get(0));
            Menu.type(tag);
            Menu.key(GLFW.GLFW_KEY_ENTER);
            Check.equal("rules", List.of("*@" + tag), Game.get(() -> List.copyOf(CoreConfig.hiddenEverywhere(ParticlePattern.KIND))));
            Check.that("ore dust still appears", Game.hides(IRON_ORE, A));
            Check.that("stone dust is hidden too", !Game.hides(STONE, A));
        });

        test("block tag rules follow the game's tags when they are reloaded", () -> {
            // A data pack that makes the ore tag hold stone alone; /reload sends the client the new tags.
            //? if >1.20.1 {
            String tag = "c:ores";
            String tagFile = "data/c/tags/block/ores.json";
            int packFormat = 48;
            //?} else {
            /*String tag = "forge:ores";
            String tagFile = "data/forge/tags/blocks/ores.json";
            int packFormat = 15;
            *///?}
            TagKey<Block> ores = TagKey.create(Registries.BLOCK, ResourceLocation.tryParse(tag));
            Game.run(() -> CoreConfig.setHiddenEverywhere(ParticlePattern.KIND, "*@#" + tag, true));
            Check.that("ore dust still appears", Game.hides(IRON_ORE, A));
            Check.that("stone dust is hidden before the reload", !Game.hides(STONE, A));

            IntegratedServer server = Game.get(Game.MC::getSingleplayerServer);
            Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve("pftest_tags");
            Path mcmeta = pack.resolve("pack.mcmeta"), tagJson = pack.resolve(tagFile);
            try {
                Files.createDirectories(tagJson.getParent());
                Files.writeString(mcmeta, "{\"pack\": {\"pack_format\": " + packFormat + ", \"description\": \"pftest\"}}");
                Files.writeString(tagJson, "{\"replace\": true, \"values\": [\"minecraft:stone\"]}");
                reload(server);
                Game.waitFor("stone in the reloaded tag", 30, () -> Blocks.STONE.defaultBlockState().is(ores));
                Game.waitFor("the rule to hide stone dust", 10, () -> Game.hides(STONE, A));
                Check.that("ore dust is still hidden after leaving the tag", !Game.hides(IRON_ORE, A));
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            } finally {
                try {
                    Files.deleteIfExists(tagJson);
                    Files.deleteIfExists(mcmeta);
                    for (Path dir = tagJson.getParent(); dir.startsWith(pack); dir = dir.getParent()) Files.deleteIfExists(dir);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
                reload(server);
                Game.waitFor("the game's own tags back", 30, () -> !Blocks.STONE.defaultBlockState().is(ores));
            }
        });

        test("a renamed zone keeps its name in the file", () -> {
            Game.run(() -> CoreConfig.createZone(0, 100, 0, 3, 3, 3));
            Menu.open(ZonesPage.ID);
            Menu.click(Menu.labelled("filtercore.edit"));
            Menu.click(Menu.fields().get(0));
            Menu.key(GLFW.GLFW_KEY_END);
            Menu.type(" of mine");
            Menu.close();
            Check.equal("the name", "Zone 1 of mine", Game.get(() -> CoreConfig.zones().get(0).name));
            Game.run(() -> CoreConfig.load(Game.configFile())); // as a restart would
            Check.equal("the name after loading the file", "Zone 1 of mine", Game.get(() -> CoreConfig.zones().get(0).name));
        });

        test("Toggle block saves and removes its rule while Active rules is Zones only", () -> {
            KeyMapping toggle = ModuleRegistries.KEYS.all().stream().filter(k -> k.getName().endsWith("toggle_block")).findFirst().orElseThrow();
            InputConstants.Key f9 = InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F9);
            Game.run(() -> {
                toggle.setKey(f9);
                KeyMapping.resetMapping();
                CoreConfig.setMode(FilterMode.ZONES);
            });
            Game.run(() -> KeyMapping.click(f9));
            Game.ticks(2);
            Check.equal("rules after the first press", List.of("*@minecraft:stone"), Game.get(() -> List.copyOf(CoreConfig.hiddenEverywhere(ParticlePattern.KIND))));
            Game.run(() -> KeyMapping.click(f9));
            Game.ticks(2);
            Check.equal("rules after the second press", List.of(), Game.get(() -> List.copyOf(CoreConfig.hiddenEverywhere(ParticlePattern.KIND))));
        });

        test("/filter opens the menu on the page asked for", () -> {
            for (String page : List.of(HiddenPage.ID, ZonesPage.ID)) {
                Check.that("the game doesn't know /filter " + page, Game.get(() -> ClientCommandHandler.runCommand("filter " + page)));
                Game.ticks(2);
                Check.equal("the page shown", page, Game.get(() -> Game.MC.screen instanceof FilterMenuScreen menu ? menu.pageId() : null));
                Menu.close();
            }
        });

        test("/particles opens nothing and points to /filter in chat", () -> {
            for (String page : List.of("", " hidden")) {
                Check.that("the game doesn't know /particles" + page, Game.get(() -> ClientCommandHandler.runCommand("particles" + page)));
                Game.ticks(2);
                Check.equal("the screen shown", null, Game.get(() -> Game.MC.screen));
                String line = Game.get(BasicTests::lastChatLine);
                Check.that("the last chat line doesn't name /filter" + page + ": " + line, line.contains("/filter" + page));
            }
        });

        test("settings are saved in the core's own file, never in Particle Filter's old one", () -> {
            Game.run(() -> CoreConfig.setHiddenEverywhere(ParticlePattern.KIND, "minecraft:lava", true));
            Check.that("filtercore.json doesn't have the new rule", Game.savedConfig().contains("\"minecraft:lava\""));
            Check.that("particlefilter.json was written", java.nio.file.Files.notExists(Game.configFile().resolveSibling("particlefilter.json")));
        });

        test("walking in the menu is hooked into the game", () -> {
            // The physical keys it reads can't be pressed from here, so this only checks that the core's mixin config
            // was loaded and applied: Mixin merges the hook into KeyboardInput under a name holding the handler's.
            Check.that("KeyboardInput has no walking hook", java.util.Arrays.stream(KeyboardInput.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().contains("filtercore$walkInMenu")));
        });

        test("walking in the menu leaves other mods' movement hooks running", () -> {
            Game.run(() -> CoreConfig.setWalkInMenu(true));
            Menu.open(ScanPage.ID);
            Check.that("walking in the menu isn't on (setup)", Game.get(MenuWalking::active));
            long before = TestHooks.movementTicksEnded;
            Game.ticks(5);
            Check.that("the movement tick never reached its end, where other mods hook it", TestHooks.movementTicksEnded > before);
        });

        test("a mod's particle code failing doesn't stop the filter", () -> {
            // A particle call that throws while a server message is handled disconnects instead of crashing, so the
            // game goes on; the engine hook mustn't stay in the middle of that call.
            List<String> untyped = new java.util.concurrent.CopyOnWriteArrayList<>();
            Runnable stopWatching = SpawnObservers.add(new SpawnObservers.Observer() {
                @Override
                public boolean isObserving() {
                    return true;
                }

                @Override
                public void spawned(String key, boolean typed, double x, double y, double z, boolean hidden) {
                    if (!typed) untyped.add(key);
                }
            });
            BlockPos block = Spots.FIRST;
            try {
                Check.that("a typed particle didn't fail (setup)", failsOnce(() ->
                    Game.MC.particleEngine.createParticle(ParticleTypes.SMOKE, block.getX() + 0.5, block.getY() + 1.5, block.getZ() + 0.5, 0, 0, 0)));
                Check.that("mining a block didn't fail (setup)", failsOnce(() -> Game.MC.particleEngine.crack(block, Direction.UP)));
                Game.ticks(1);
                untyped.clear();
                Game.run(() -> Game.MC.particleEngine.add(new TerrainParticle(Game.MC.level, block.getX() + 0.5, block.getY() + 1.5,
                    block.getZ() + 0.5, 0, 0, 0, Blocks.GOLD_BLOCK.defaultBlockState())));
                Check.equal("what the filter saw of a particle added a tick later", List.of(TerrainParticle.class.getName()), untyped);
            } finally {
                TestHooks.failNextAdd = false;
                stopWatching.run();
            }
        });

        test("mining particles a mod draws itself are named with their block", () -> {
            //? if forge {
            /*giveOwnHitEffects();
            *///?}
            BlockPos pos = Spots.FIRST.above(2);
            Game.run(() -> Game.MC.level.setBlock(pos, TestHooks.OWN_EFFECTS_BLOCK.defaultBlockState(), 0));
            List<String> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
            Runnable stopWatching = SpawnObservers.add(new SpawnObservers.Observer() {
                @Override
                public boolean isObserving() {
                    return true;
                }

                @Override
                public void spawned(String key, boolean typed, double x, double y, double z, boolean hidden) {
                    if (key.startsWith(TerrainParticle.class.getName())) seen.add(key + (hidden ? " hidden" : ""));
                }
            });
            String key = TerrainParticle.class.getName() + "@minecraft:sponge";
            Runnable mine = () -> Game.run(() -> Game.MC.particleEngine.addBlockHitEffects(pos,
                new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos), Direction.UP, pos, false)));
            try {
                mine.run();
                Check.equal("what the filter saw", List.of(key), seen);
                seen.clear();
                Game.run(() -> CoreConfig.setHiddenEverywhere(ParticlePattern.KIND, "*@minecraft:sponge", true));
                mine.run();
                Check.equal("what it saw with a rule for the block", List.of(key + " hidden"), seen);
            } finally {
                stopWatching.run();
                Game.run(() -> Game.MC.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 0));
            }
        });

        test("a firework whose particles are hidden explodes without crashing", () -> {
            // The game's own code colors each particle of an explosion as soon as it asked for it.
            Check.equal("what an explosion shows with no rules", Set.of("minecraft:firework", "minecraft:flash"), explodeFirework());
            Map<String, Set<String>> shownWith = Map.of(
                "minecraft:firework", Set.of("minecraft:flash"),
                "minecraft:flash", Set.of("minecraft:firework"),
                "minecraft:*", Set.of());
            shownWith.forEach((rule, shown) -> {
                Game.run(() -> CoreConfig.setHiddenEverywhere(ParticlePattern.KIND, rule, true));
                Check.equal("what an explosion shows with " + rule + " hidden", shown, explodeFirework());
                Game.run(() -> CoreConfig.setHiddenEverywhere(ParticlePattern.KIND, rule, false));
            });
        });

        test("another mod skipping a particle call doesn't stop the filter", () -> {
            BlockPos block = Spots.FIRST;
            Map<String, Runnable> calls = Map.of(
                "createParticle", () -> Game.MC.particleEngine.createParticle(ParticleTypes.SMOKE, block.getX() + 0.5, block.getY() + 1.5, block.getZ() + 0.5, 0, 0, 0),
                "destroy", () -> Game.MC.particleEngine.destroy(block, Blocks.STONE.defaultBlockState()),
                "crack", () -> Game.MC.particleEngine.crack(block, Direction.UP));
            Map<String, Set<String>> seen = new TreeMap<>();
            calls.forEach((name, call) -> {
                seen.put(name, shownDuring(() -> {
                    TestHooks.skipCalls = true;
                    try {
                        call.run();
                    } finally {
                        TestHooks.skipCalls = false;
                    }
                    // In the same tick: what a call left behind is forgotten at the next one.
                    Game.MC.particleEngine.add(new TerrainParticle(Game.MC.level, block.getX() + 0.5, block.getY() + 1.5,
                        block.getZ() + 0.5, 0, 0, 0, Blocks.GOLD_BLOCK.defaultBlockState()));
                }));
                Game.ticks(1);
            });
            Set<String> added = Set.of(TerrainParticle.class.getName());
            Check.equal("what the filter saw of a particle added after each skipped call",
                Map.of("createParticle", added, "destroy", added, "crack", added), seen);
        });
    }

    /** Explodes a firework at {@link Spots#A} and plays it to its end; returns the particles that weren't hidden. */
    private static Set<String> explodeFirework() {
        return shownDuring(() -> {
            //? if >1.20.1 {
            var explosions = List.of(new FireworkExplosion(FireworkExplosion.Shape.SMALL_BALL, IntList.of(0xFF0000), IntList.of(0x0000FF), false, true));
            //?} else {
            /*CompoundTag explosion = new CompoundTag();
            explosion.putIntArray("Colors", new int[] {0xFF0000});
            explosion.putIntArray("FadeColors", new int[] {0x0000FF});
            explosion.putBoolean("Flicker", true);
            ListTag list = new ListTag();
            list.add(explosion);
            CompoundTag explosions = new CompoundTag();
            explosions.put("Explosions", list);
            *///?}
            // Ticked here rather than by the particle engine, where a failure would end the game and the test run with it.
            var firework = new FireworkParticles.Starter(Game.MC.level, A.getX() + 0.5, A.getY() + 0.5, A.getZ() + 0.5, 0, 0, 0,
                Game.MC.particleEngine, explosions);
            for (int tick = 0; tick < 100 && firework.isAlive(); tick++) firework.tick();
            Check.that("the firework never ended", !firework.isAlive());
        });
    }

    /** The keys of the particles that spawn while [call] runs on the game's thread and aren't hidden. */
    private static Set<String> shownDuring(Runnable call) {
        return Game.get(() -> {
            Set<String> shown = new TreeSet<>();
            Runnable stopWatching = SpawnObservers.add(new SpawnObservers.Observer() {
                @Override
                public boolean isObserving() {
                    return true;
                }

                @Override
                public void spawned(String key, boolean typed, double x, double y, double z, boolean hidden) {
                    if (!hidden) shown.add(key);
                }
            });
            try {
                call.run();
            } finally {
                stopWatching.run();
            }
            return shown;
        });
    }

    //? if forge {
    /*/^* Forge asks a block for its extensions once, when it is made, so the test puts them there afterwards. ^/
    private static void giveOwnHitEffects() {
        try {
            var field = net.minecraft.world.level.block.Block.class.getDeclaredField("renderProperties");
            field.setAccessible(true);
            field.set(TestHooks.OWN_EFFECTS_BLOCK, TestHooks.OWN_HIT_EFFECTS);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    *///?}
    /** Runs [call] on the game's thread with the next particle added failing; true if the call threw. */
    private static boolean failsOnce(Runnable call) {
        return Game.get(() -> {
            TestHooks.failNextAdd = true;
            try {
                call.run();
                return false;
            } catch (IllegalStateException e) {
                return true;
            } finally {
                TestHooks.failNextAdd = false;
            }
        });
    }

    /** The newest line in the chat, as text (read from the chat's own list: the game has no getter for it). */
    private static String lastChatLine() {
        try {
            var field = net.minecraft.client.gui.components.ChatComponent.class.getDeclaredField("allMessages");
            field.setAccessible(true);
            List<?> messages = (List<?>) field.get(Game.MC.gui.getChat());
            return messages.isEmpty() ? "" : ((net.minecraft.client.GuiMessage) messages.get(0)).content().getString();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
