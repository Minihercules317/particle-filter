package rftest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorPresets;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The running game, as the bench sees it (adapted from Particle Filter's in-game tests). The bench runs on its own
 * thread: {@link #get} and {@link #run} do something on the game's thread, {@link #ticks} and {@link #waitFor} let
 * the game go on meanwhile.
 */
final class Game {

    static final Minecraft MC = Minecraft.getInstance();
    private static final Object TICK = new Object();
    private static long tick;

    private Game() {}

    static void onTick() {
        synchronized (TICK) {
            tick++;
            TICK.notifyAll();
        }
    }

    static <T> T get(Supplier<T> what) {
        if (MC.isSameThread()) return what.get();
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

    /** Runs [what] on the integrated server's thread and waits for it. */
    static void server(Consumer<ServerLevel> what) {
        IntegratedServer server = get(MC::getSingleplayerServer);
        server.submit(() -> what.accept(server.overworld())).join();
    }

    static <T> T serverGet(java.util.function.Function<ServerLevel, T> what) {
        IntegratedServer server = get(MC::getSingleplayerServer);
        return server.submit(() -> what.apply(server.overworld())).join();
    }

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

    static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    static void waitFor(String what, int seconds, BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!get(condition::getAsBoolean)) {
            if (System.nanoTime() > deadline) throw new AssertionError("Waited " + seconds + " s for " + what);
            ticks(1);
        }
    }

    static void waitForTitleScreen() {
        waitFor("the title screen", 300, () -> MC.screen instanceof TitleScreen && MC.getOverlay() == null);
    }

    /** Makes an empty void world (creative, peaceful, no day cycle or weather) and waits until it is open. */
    static void openTestWorld(String folder) {
        MC.execute(() -> {
            GameRules rules = new GameRules();
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_RANDOMTICKING).set(0, null);
            LevelSettings settings = new LevelSettings(folder, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT);
            WorldOptions options = new WorldOptions(1, false, false);
            java.util.function.Function<net.minecraft.core.RegistryAccess, net.minecraft.world.level.levelgen.WorldDimensions> dimensions = registries ->
                WorldPresets.createNormalWorldDimensions(registries).replaceOverworldGenerator(registries, new FlatLevelSource(registries
                    .registryOrThrow(Registries.FLAT_LEVEL_GENERATOR_PRESET).getHolderOrThrow(FlatLevelGeneratorPresets.THE_VOID).value().settings()));
            MC.createWorldOpenFlows().createFreshLevel(folder, settings, options, dimensions, new TitleScreen());
        });
        waitFor("the test world", 300, () -> MC.level != null && MC.player != null && MC.screen == null);
    }

    /** Saves a picture of the game to the run folder's screenshots/. */
    static void screenshot(String name) {
        ticks(2);
        run(() -> Screenshot.grab(MC.gameDirectory, name + ".png", MC.getMainRenderTarget(), message -> {}));
        ticks(2);
    }
}
