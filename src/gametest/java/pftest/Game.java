package pftest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorPresets;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import particlefilter.ParticleFilter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The running game, as the tests see it. Tests run on their own thread and read top to bottom: {@link #get} and
 * {@link #run} do something on the game's thread, {@link #ticks} and {@link #waitFor} let the game go on meanwhile.
 */
final class Game {

    /** The test world's save folder; its name differs, so moving zones from the one to the other can be tested. */
    static final String WORLD_FOLDER = "pftest";
    static final String WORLD_NAME = "Particle Filter test world";

    static final Minecraft MC = Minecraft.getInstance();
    private static final Object TICK = new Object();
    private static long tick;

    private Game() {}

    /** At the end of every client tick, after the mod's own. */
    static void onTick() {
        synchronized (TICK) {
            tick++;
            TICK.notifyAll();
        }
    }

    static <T> T get(Supplier<T> what) {
        if (MC.isSameThread()) return what.get(); // called from something already running there
        try {
            return MC.submit(what).get(60, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            if (e.getCause() instanceof Error cause) throw cause;
            throw new IllegalStateException(e.getCause());
        } catch (Exception e) {
            throw new IllegalStateException("The game's thread didn't answer", e);
        }
    }

    static void run(Runnable what) {
        get(() -> {
            what.run();
            return null;
        });
    }

    /** Lets [count] client ticks pass. */
    static void ticks(int count) {
        synchronized (TICK) {
            long until = tick + count;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (tick < until) {
                if (System.nanoTime() > deadline) throw new IllegalStateException("The game stopped ticking");
                try {
                    TICK.wait(1000);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
    }

    /** Waits until [condition] (read on the game's thread) holds, for at most [seconds]. */
    static void waitFor(String what, int seconds, BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!get(condition::getAsBoolean)) {
            if (System.nanoTime() > deadline) throw new AssertionError("Waited " + seconds + " s for " + what);
            ticks(1);
        }
    }

    // ---------------------------------------------------------------- The world

    static void waitForTitleScreen() {
        waitFor("the title screen", 180, () -> MC.screen instanceof TitleScreen && MC.getOverlay() == null);
    }

    /** Makes an empty, peaceful world with nothing in it that spawns particles by itself, and waits until it is open. */
    static void openTestWorld() {
        MC.execute(() -> {
            GameRules rules = new GameRules();
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_RANDOMTICKING).set(0, null);
            LevelSettings settings = new LevelSettings(WORLD_NAME, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT);
            WorldOptions options = new WorldOptions(1, false, false);
            java.util.function.Function<net.minecraft.core.RegistryAccess, net.minecraft.world.level.levelgen.WorldDimensions> dimensions = registries ->
                WorldPresets.createNormalWorldDimensions(registries).replaceOverworldGenerator(registries, new FlatLevelSource(registries
                    .registryOrThrow(Registries.FLAT_LEVEL_GENERATOR_PRESET).getHolderOrThrow(FlatLevelGeneratorPresets.THE_VOID).value().settings()));
            //? if >1.20.1 {
            MC.createWorldOpenFlows().createFreshLevel(WORLD_FOLDER, settings, options, dimensions, new TitleScreen());
            //?} else {
            /*MC.createWorldOpenFlows().createFreshLevel(WORLD_FOLDER, settings, options, dimensions);
            *///?}
        });
        waitFor("the test world", 180, () -> MC.level != null && MC.player != null && MC.screen == null);
    }

    /** Puts the player on a stone block at [pos], looking straight down at it, so a scan is centered on that block. */
    static void standOn(BlockPos pos) {
        IntegratedServer server = get(MC::getSingleplayerServer);
        server.submit(() -> {
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            ServerLevel level = server.overworld();
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
            player.teleportTo(level, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 0, 90);
        }).join();
        waitFor("the player to look at " + pos, 20, () -> ParticleFilter.targetedBlock().equals(Optional.of(pos)));
    }

    /** Spawns [count] of a particle in the middle of the block at [pos]; returns how many appeared. */
    static int spawn(ParticleOptions particle, BlockPos pos, int count) {
        return get(() -> {
            int appeared = 0;
            for (int i = 0; i < count; i++) {
                if (MC.particleEngine.createParticle(particle, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 0, 0, 0) != null) appeared++;
            }
            return appeared;
        });
    }

    /** True if the rules hide [particle] at [pos]. */
    static boolean hides(ParticleOptions particle, BlockPos pos) {
        return spawn(particle, pos, 1) == 0;
    }

    /** Particle Filter's config file as it is on disk. */
    static Path configFile() {
        return MC.gameDirectory.toPath().resolve("config/particlefilter.json");
    }

    static String savedConfig() {
        try {
            return Files.readString(configFile());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Saves a picture of the game to the run folder's screenshots/. */
    static void screenshot(String name) {
        ticks(2);
        run(() -> Screenshot.grab(MC.gameDirectory, name + ".png", MC.getMainRenderTarget(), message -> {}));
        ticks(2);
    }
}
