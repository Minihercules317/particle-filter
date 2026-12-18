package renderfilter;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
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
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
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
 * Render Filter proof of concept: hides the rendering of chosen block entity and entity types inside zones, on the
 * client only, and profiles what each type costs to render. Rules live in memory and are set with
 * {@code /renderfilter}; nothing is saved.
 */
@Mod(value = "renderfilter", dist = Dist.CLIENT)
public final class RenderFilter {

    public static final Logger LOGGER = LoggerFactory.getLogger("Render Filter");

    /** Hardcoded default: Create's small and large water wheels. */
    public static final List<String> DEFAULT_TYPES = List.of("create:water_wheel", "create:large_water_wheel");

    private static boolean enabled = true;
    private static final Set<String> BLOCK_TYPES = new LinkedHashSet<>(DEFAULT_TYPES);
    private static final Set<String> ENTITY_TYPES = new LinkedHashSet<>();
    private static final List<AABB> ZONES = new ArrayList<>();
    private static volatile RenderRules rules = RenderRules.NONE;

    /** Renderer draws skipped so far (the vanilla paths); debug counts. */
    public static long rendererSkips, entitySkips;

    private static long benchUntil, profileUntil;
    private static Consumer<RenderProfiler.Report> profileDone;
    private static int ticks;

    public RenderFilter() {
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> {
            FrameStats.onFrame();
            RenderProfiler.onFrame();
        });
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, e -> register(e.getDispatcher()));
    }

    public static RenderRules rules() {
        return rules;
    }

    private static void tick() {
        ticks++;
        if (ticks == 1) rules = compile(); // registries are complete by the first tick
        // Mods register their Flywheel visualizers during client setup, which in a big modpack can still be running at
        // the first ticks; so look again (a few registry lookups) and wrap whatever is new, then apply the rules.
        if (FlywheelHook.wrap(rules) > 0) recompile();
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

    // ------------------------------------------------------------------ Changing the rules (also used by the bench)

    public static void setEnabled(boolean on) {
        enabled = on;
        recompile();
    }

    public static void addZone(BlockPos a, BlockPos b) {
        ZONES.add(new AABB(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
            Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1));
        recompile();
    }

    public static void clearZones() {
        ZONES.clear();
        recompile();
    }

    /** Adds a block entity type pattern: an id, {@code namespace:*} or {@code *}. */
    public static void addType(String pattern) {
        BLOCK_TYPES.add(pattern);
        recompile();
    }

    public static void removeType(String pattern) {
        BLOCK_TYPES.remove(pattern);
        recompile();
    }

    /** Adds an entity type pattern: an id, {@code namespace:*} or {@code *}. */
    public static void addEntityType(String pattern) {
        ENTITY_TYPES.add(pattern);
        recompile();
    }

    public static void removeEntityType(String pattern) {
        ENTITY_TYPES.remove(pattern);
        recompile();
    }

    /** Sets both type lists at once (one rebuild); for the bench. */
    public static void setTypes(List<String> blockPatterns, List<String> entityPatterns) {
        BLOCK_TYPES.clear();
        BLOCK_TYPES.addAll(blockPatterns);
        ENTITY_TYPES.clear();
        ENTITY_TYPES.addAll(entityPatterns);
        recompile();
    }

    /** The player's rules, to put back after a test. */
    public record Snapshot(boolean enabled, List<String> blockPatterns, List<String> entityPatterns, List<AABB> zones) {}

    public static Snapshot snapshot() {
        return new Snapshot(enabled, List.copyOf(BLOCK_TYPES), List.copyOf(ENTITY_TYPES), List.copyOf(ZONES));
    }

    public static void restore(Snapshot s) {
        enabled = s.enabled();
        BLOCK_TYPES.clear();
        BLOCK_TYPES.addAll(s.blockPatterns());
        ENTITY_TYPES.clear();
        ENTITY_TYPES.addAll(s.entityPatterns());
        ZONES.clear();
        ZONES.addAll(s.zones());
        recompile();
    }

    /** Clears the zones without rebuilding anything yet (the caller sets new ones right after). */
    static void clearZonesQuietly() {
        ZONES.clear();
    }

    private static RenderRules compile() {
        return RenderRules.compile(enabled, BLOCK_TYPES, ENTITY_TYPES, ZONES);
    }

    /** Compiles a new snapshot, wraps any newly listed visualized type, and rebuilds the visuals whose answer changed. */
    private static int recompile() {
        rules = compile();
        FlywheelHook.wrap(rules);
        return FlywheelHook.refresh(rules);
    }

    public static String status() {
        return "Render Filter " + (enabled ? "on" : "off") + "; block entity types " + BLOCK_TYPES + " (" + rules.blockTypes().size()
            + " matched); entity types " + ENTITY_TYPES + " (" + rules.entityTypes().size() + " matched); zones " + ZONES.size()
            + "; empty Flywheel visuals " + FlywheelHook.hiddenVisuals() + " block entities, " + FlywheelHook.hiddenEntityVisuals()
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
            }))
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
