package renderfilter;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import filtercore.api.Core;
import filtercore.api.ModuleRegistries;
import filtercore.api.Rules;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Render Filter: hides the rendering of chosen block entity and entity types, everywhere or inside zones, on the client
 * only, and profiles what each type costs to render. The rules are the player's, saved by Filter Core as entries of
 * the two kinds in {@link RenderKinds}, with the core's zones, Active rules and Show All.
 *
 * <p>The bench, {@code /renderfilter test} and the other {@code /renderfilter} commands (dev runs only, {@link #DEV})
 * are dev tools: they set test rules in memory (patterns hidden in boxes, as in the proof of concept), which replace
 * the saved ones until {@code /renderfilter saved} or {@link #useSavedRules} and are never written to the config.
 */
@Mod(value = "renderfilter", dist = Dist.CLIENT)
public final class RenderFilter {

    public static final Logger LOGGER = LoggerFactory.getLogger("Render Filter");

    /**
     * True in dev runs and the bench ({@code -Drenderfilter.dev=true}): only then is {@code /renderfilter} there. Its
     * test rules replace the player's until {@code /renderfilter saved}, which would only confuse a player; the Scan
     * page is the players' profiler. The bench and the world-copy driver call these tools directly.
     */
    static final boolean DEV = Boolean.getBoolean("renderfilter.dev");

    /** The test rules' types to start with: Create's small and large water wheels. */
    public static final List<String> DEFAULT_TYPES = List.of("create:water_wheel", "create:large_water_wheel");

    private static final Rules BLOCK_RULES = Rules.of(RenderKinds.BLOCK_ENTITY);
    private static final Rules ENTITY_RULES = Rules.of(RenderKinds.ENTITY);
    private static final Rules FROZEN_RULES = Rules.of(RenderKinds.FROZEN_BLOCK_ENTITY);

    /** True while test rules replace the saved ones. */
    private static boolean testing;
    /** The saved rules' snapshots [rules] was made from, to tell when the core has rebuilt them. */
    private static Rules.Compiled compiledBlocks, compiledEntities, compiledFrozen;

    // The test rules.
    private static boolean enabled = true;
    private static final Set<String> BLOCK_TYPES = new LinkedHashSet<>(DEFAULT_TYPES);
    private static final Set<String> ENTITY_TYPES = new LinkedHashSet<>();
    /** Block entity types drawn frozen (prototype: test rules only). */
    private static final Set<String> FROZEN_TYPES = new LinkedHashSet<>();
    private static final List<AABB> ZONES = new ArrayList<>();
    private static volatile RenderRules rules = RenderRules.NONE;

    /** Renderer draws skipped so far (the vanilla paths); debug counts. */
    public static long rendererSkips, entitySkips;

    private static long benchUntil, profileUntil;
    private static Consumer<RenderProfiler.Report> profileDone;
    private static int ticks;

    public RenderFilter(ModContainer container) {
        // Runs after Filter Core's constructor (ordering AFTER in mods.toml), which reads what this adds.
        // The mod list's Config button opens the core's settings, as Filter Core's and Particle Filter's do.
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> Core.configScreen(parent));
        ModuleRegistries.KINDS.add(RenderKinds.BLOCK_ENTITY_MENU);
        ModuleRegistries.KINDS.add(RenderKinds.FROZEN_BLOCK_ENTITY_MENU);
        ModuleRegistries.KINDS.add(RenderKinds.ENTITY_MENU);
        ModuleRegistries.SCANNERS.add(RenderScanner.BLOCK_ENTITIES);
        ModuleRegistries.SCANNERS.add(RenderScanner.ENTITIES);
        ModuleRegistries.GUIDE.add("renderfilter.guide.scan");
        ModuleRegistries.TICK.add(RenderFilter::tick);
        if (DEV) ModuleRegistries.COMMANDS.add(RenderFilter::register);
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> {
            Flight.onFrame();
            FrameStats.onFrame();
            RenderProfiler.onFrame();
            RenderFreeze.onFrame();
        });
        NeoForge.EVENT_BUS.addListener(LevelEvent.Unload.class, e -> {
            if (e.getLevel().isClientSide()) RenderFreeze.worldUnloaded();
        });
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, e -> {
            if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
                RenderFreeze.flush(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix());
            }
        });
    }

    public static RenderRules rules() {
        return rules;
    }

    private static void tick() {
        ticks++;
        // Registries are complete by the first tick. After that, the saved rules are compiled again whenever the core
        // rebuilds them (a config change, a new world or dimension, Active rules, Show All).
        if (ticks == 1 || !testing && (BLOCK_RULES.snapshot() != compiledBlocks
            || ENTITY_RULES.snapshot() != compiledEntities || FROZEN_RULES.snapshot() != compiledFrozen)) {
            recompile();
        }
        // Mods register their Flywheel visualizers during client setup, which in a big modpack can still be running at
        // the first ticks; so look again (a few registry lookups) and wrap whatever is new, then apply the rules.
        if (Flywheel.wrap(rules) > 0) recompile();
        if (benchUntil != 0 && System.nanoTime() >= benchUntil) {
            benchUntil = 0;
            String line = FrameStats.stop().line();
            LOGGER.info("Bench: {}", line);
            tell(Component.literal(line));
        }
        if (profileUntil != 0 && System.nanoTime() >= profileUntil) {
            profileUntil = 0;
            RenderProfiler.Report report = RenderProfiler.stop();
            if (profileDone != null) profileDone.accept(report);
            profileDone = null;
        }
    }

    // ------------------------------------------------------------------ Test rules (the bench and /renderfilter)
    // Each of these switches to the test rules, starting from the last ones set (at first: on, the water wheels, no
    // zones), until useSavedRules.

    /** Goes back to the player's saved rules. */
    public static void useSavedRules() {
        testing = false;
        recompile();
    }

    public static boolean isTesting() {
        return testing;
    }

    public static void setEnabled(boolean on) {
        enabled = on;
        testing = true;
        recompile();
    }

    public static void addZone(BlockPos a, BlockPos b) {
        testing = true;
        ZONES.add(new AABB(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
            Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1));
        recompile();
    }

    public static void clearZones() {
        testing = true;
        ZONES.clear();
        recompile();
    }

    /** Adds a block entity type pattern: an id, {@code namespace:*} or {@code *}. */
    public static void addType(String pattern) {
        testing = true;
        BLOCK_TYPES.add(pattern);
        recompile();
    }

    public static void removeType(String pattern) {
        testing = true;
        BLOCK_TYPES.remove(pattern);
        recompile();
    }

    /** Adds an entity type pattern: an id, {@code namespace:*} or {@code *}. */
    public static void addEntityType(String pattern) {
        testing = true;
        ENTITY_TYPES.add(pattern);
        recompile();
    }

    public static void removeEntityType(String pattern) {
        testing = true;
        ENTITY_TYPES.remove(pattern);
        recompile();
    }

    /** Sets both hidden type lists at once, nothing frozen (one rebuild); for the bench. */
    public static void setTypes(List<String> blockPatterns, List<String> entityPatterns) {
        setTypes(blockPatterns, entityPatterns, List.of());
    }

    /** Adds a frozen block entity type pattern (prototype): drawn from a recording in the test zones. */
    public static void addFrozen(String pattern) {
        testing = true;
        FROZEN_TYPES.add(pattern);
        recompile();
    }

    public static void removeFrozen(String pattern) {
        testing = true;
        FROZEN_TYPES.remove(pattern);
        recompile();
    }

    /** Sets the hidden and frozen type lists at once (one rebuild); for the bench and the test. */
    public static void setTypes(List<String> blockPatterns, List<String> entityPatterns, List<String> frozenPatterns) {
        testing = true;
        BLOCK_TYPES.clear();
        BLOCK_TYPES.addAll(blockPatterns);
        ENTITY_TYPES.clear();
        ENTITY_TYPES.addAll(entityPatterns);
        FROZEN_TYPES.clear();
        FROZEN_TYPES.addAll(frozenPatterns);
        recompile();
    }

    /** Which rules apply, and the test rules, to put back after a test. */
    public record Snapshot(boolean testing, boolean enabled, List<String> blockPatterns, List<String> entityPatterns,
                           List<String> frozenPatterns, List<AABB> zones) {}

    public static Snapshot snapshot() {
        return new Snapshot(testing, enabled, List.copyOf(BLOCK_TYPES), List.copyOf(ENTITY_TYPES), List.copyOf(FROZEN_TYPES), List.copyOf(ZONES));
    }

    public static void restore(Snapshot s) {
        testing = s.testing();
        enabled = s.enabled();
        BLOCK_TYPES.clear();
        BLOCK_TYPES.addAll(s.blockPatterns());
        ENTITY_TYPES.clear();
        ENTITY_TYPES.addAll(s.entityPatterns());
        FROZEN_TYPES.clear();
        FROZEN_TYPES.addAll(s.frozenPatterns());
        ZONES.clear();
        ZONES.addAll(s.zones());
        recompile();
    }

    /** Clears the zones without rebuilding anything yet (the caller sets new ones right after). */
    static void clearZonesQuietly() {
        ZONES.clear();
    }

    private static RenderRules compile() {
        if (!testing) {
            compiledBlocks = BLOCK_RULES.snapshot();
            compiledEntities = ENTITY_RULES.snapshot();
            compiledFrozen = FROZEN_RULES.snapshot();
            return RenderRules.from(compiledBlocks, compiledEntities, compiledFrozen);
        }
        // Switched off, the test zones stay (the bench counts objects in them) but hide nothing.
        return enabled ? RenderRules.of(BLOCK_TYPES, ENTITY_TYPES, FROZEN_TYPES, ZONES) : RenderRules.of(List.of(), List.of(), ZONES);
    }

    /** Compiles a new snapshot, wraps any newly listed visualized type, and rebuilds the visuals whose answer changed. */
    private static int recompile() {
        rules = compile();
        RenderFreeze.rulesChanged();
        Flywheel.wrap(rules);
        return Flywheel.refresh(rules);
    }

    /** What freezing did so far: recordings and why, merges, draws. */
    private static String freezeStatus() {
        return "freezing: " + RenderFreeze.size() + " recorded, " + RenderFreeze.ints() * 4 / 1024 + " KiB; recorded " + RenderFreeze.records
            + " times (new " + RenderFreeze.recNew + ", state " + RenderFreeze.recState + ", distance " + RenderFreeze.recBand + ", data "
            + RenderFreeze.recData + "; " + RenderFreeze.recSame + " the same), copies relit " + RenderFreeze.recLight + ", sections merged " + RenderFreeze.merges
            + ", put off: recordings " + RenderFreeze.recDeferred + ", merges " + RenderFreeze.mergesDeferred
            + ", left to the renderer " + RenderFreeze.passed + ", copies of nothing " + RenderFreeze.blanks;
    }

    public static String status() {
        String which = testing
            ? "test rules " + (enabled ? "on" : "off") + "; block entity types " + BLOCK_TYPES + " (" + rules.blockTypes().size()
                + " matched); entity types " + ENTITY_TYPES + " (" + rules.entityTypes().size() + " matched); frozen block entity types " + FROZEN_TYPES
                + " (" + rules.frozen().anywhere().size() + " matched; " + RenderFreeze.size() + " recorded, "
                + RenderFreeze.ints() * 4 / 1024 + " KiB; recorded " + RenderFreeze.records + " times, replayed "
                + RenderFreeze.replays + ", left to the renderer " + RenderFreeze.passed + "; " + (RenderFreeze.gpu ? "uploaded" : "written again")
                + "; recorded because new " + RenderFreeze.recNew + ", state " + RenderFreeze.recState
                + ", distance " + RenderFreeze.recBand + ", data " + RenderFreeze.recData + "; light changed " + RenderFreeze.lightChanges
                + " times, copies relit " + RenderFreeze.recLight + "; sections merged " + RenderFreeze.merges + ", section draws "
                + RenderFreeze.sectionDraws + "); zones " + ZONES.size()
            : "saved rules; " + rules.blockTypes().size() + " block entity types and " + rules.entityTypes().size()
                + " entity types hidden somewhere, " + rules.frozen().anywhere().size() + " block entity types frozen somewhere; "
                + rules.blocks().zones().size() + " + " + rules.entities().zones().size() + " zones with rules; " + freezeStatus();
        return "Render Filter: " + which + "; empty Flywheel visuals " + Flywheel.hiddenVisuals() + " block entities, " + Flywheel.hiddenEntityVisuals()
            + " entities; renderer draws skipped " + rendererSkips + " block entities, " + entitySkips + " entities";
    }

    // ------------------------------------------------------------------ Profiling (also used by the bench)

    /** Profiles for [seconds], then hands the report to [done] on the client thread. */
    public static void profile(int seconds, Consumer<RenderProfiler.Report> done) {
        RenderProfiler.start();
        profileDone = done;
        profileUntil = System.nanoTime() + seconds * 1_000_000_000L;
    }

    /** Writes [report] to renderfilter/profile-<time>.txt in the game folder; returns the path, or null. */
    public static Path save(RenderProfiler.Report report) {
        try {
            Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("renderfilter");
            Files.createDirectories(dir);
            Path file = dir.resolve("profile-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt");
            List<String> lines = new ArrayList<>();
            lines.add("Render Filter profile, " + LocalDateTime.now());
            lines.add(report.header());
            lines.add("Filter: " + status());
            lines.add("");
            lines.addAll(report.table(Integer.MAX_VALUE));
            lines.add("");
            lines.add(RenderProfiler.Report.CAVEAT);
            Files.write(file, lines);
            return file;
        } catch (java.io.IOException e) {
            LOGGER.error("Couldn't save the profile", e);
            return null;
        }
    }

    private static void showProfile(RenderProfiler.Report report) {
        Path file = save(report);
        LOGGER.info("Profile: {}\n{}", report.header(), String.join("\n", report.table(Integer.MAX_VALUE)));
        tell(Component.literal(report.header()).withStyle(ChatFormatting.YELLOW));
        for (String line : report.table(12)) tell(Component.literal(line).withStyle(ChatFormatting.WHITE));
        tell(Component.literal(RenderProfiler.Report.CAVEAT).withStyle(ChatFormatting.GRAY));
        if (file != null) tell(Component.literal("Full table: " + file).withStyle(ChatFormatting.GRAY));
    }

    private static void tell(Component message) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(message, false);
    }

    // ------------------------------------------------------------------ Commands

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("renderfilter")
            .then(Commands.literal("on").executes(c -> say(c, () -> setEnabled(true))))
            .then(Commands.literal("off").executes(c -> say(c, () -> setEnabled(false))))
            .then(Commands.literal("status").executes(c -> say(c, () -> {})))
            .then(Commands.literal("saved").executes(c -> say(c, RenderFilter::useSavedRules)))
            .then(Commands.literal("zone")
                .then(Commands.literal("clear").executes(c -> say(c, RenderFilter::clearZones)))
                .then(Commands.literal("add").then(Commands.argument("from", BlockPosArgument.blockPos())
                    .then(Commands.argument("to", BlockPosArgument.blockPos())
                        .executes(c -> say(c, () -> addZone(pos(c, "from"), pos(c, "to")))))))
                .then(Commands.literal("here").then(Commands.argument("radius", IntegerArgumentType.integer(0, 128))
                    .executes(c -> {
                        BlockPos at = BlockPos.containing(c.getSource().getPosition());
                        int r = IntegerArgumentType.getInteger(c, "radius");
                        return say(c, () -> addZone(at.offset(-r, -r, -r), at.offset(r, r, r)));
                    }))))
            .then(typeCommands("type", BuiltInRegistries.BLOCK_ENTITY_TYPE, RenderFilter::addType, RenderFilter::removeType, BLOCK_TYPES))
            .then(typeCommands("entity", BuiltInRegistries.ENTITY_TYPE, RenderFilter::addEntityType, RenderFilter::removeEntityType, ENTITY_TYPES))
            .then(typeCommands("freeze", BuiltInRegistries.BLOCK_ENTITY_TYPE, RenderFilter::addFrozen, RenderFilter::removeFrozen, FROZEN_TYPES))
            .then(Commands.literal("profile").then(Commands.argument("seconds", IntegerArgumentType.integer(1, 120))
                .executes(c -> {
                    int seconds = IntegerArgumentType.getInteger(c, "seconds");
                    profile(seconds, RenderFilter::showProfile);
                    c.getSource().sendSystemMessage(Component.literal("Profiling rendering for " + seconds + " s; keep the view still"));
                    return 1;
                })))
            .then(Commands.literal("test").executes(c -> {
                if (!AutoTest.start(AutoTest.Options.DEFAULT, "", null)) {
                    c.getSource().sendSystemMessage(Component.literal("A Render Filter test is already running"));
                }
                return 1;
            }).then(Commands.literal("fly").executes(c -> {
                // Around where the player stands, out towards where they look; needs creative flight.
                var player = net.minecraft.client.Minecraft.getInstance().player;
                if (player == null || !AutoTest.fly(AutoTest.FlyOptions.DEFAULT, player.position(), player.getYRot(), "", null)) {
                    c.getSource().sendSystemMessage(Component.literal("A Render Filter test is already running"));
                }
                return 1;
            })))
            .then(Commands.literal("bench").then(Commands.argument("seconds", IntegerArgumentType.integer(1, 300))
                .executes(c -> {
                    int seconds = IntegerArgumentType.getInteger(c, "seconds");
                    FrameStats.start(seconds * 2000);
                    benchUntil = System.nanoTime() + seconds * 1_000_000_000L;
                    c.getSource().sendSystemMessage(Component.literal("Measuring frame times for " + seconds + " s"));
                    return 1;
                }))));
    }

    /** {@code <name> add|remove <pattern>} and {@code <name> clear}; patterns are ids, {@code ns:*} or {@code *}. */
    private static LiteralArgumentBuilder<CommandSourceStack> typeCommands(String name, Registry<?> registry, Consumer<String> add,
                                                                            Consumer<String> remove, Set<String> current) {
        return Commands.literal(name)
            .then(Commands.literal("add").then(Commands.argument("pattern", StringArgumentType.greedyString())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(Stream.concat(Stream.of("*"),
                    Stream.concat(registry.keySet().stream().map(id -> id.getNamespace() + ":*").distinct(),
                        registry.keySet().stream().map(Object::toString))), b))
                .executes(c -> say(c, () -> add.accept(StringArgumentType.getString(c, "pattern").trim())))))
            .then(Commands.literal("remove").then(Commands.argument("pattern", StringArgumentType.greedyString())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(current, b))
                .executes(c -> say(c, () -> remove.accept(StringArgumentType.getString(c, "pattern").trim())))))
            .then(Commands.literal("clear").executes(c -> say(c, () -> List.copyOf(current).forEach(remove))));
    }

    private static BlockPos pos(CommandContext<CommandSourceStack> c, String name) {
        return c.getArgument(name, Coordinates.class).getBlockPos(c.getSource());
    }

    private static int say(CommandContext<CommandSourceStack> c, Runnable change) {
        change.run();
        c.getSource().sendSystemMessage(Component.literal(status()));
        return 1;
    }
}
