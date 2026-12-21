package rftest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import renderfilter.AutoTest;
import renderfilter.FlywheelHook;
import renderfilter.FrameStats;
import renderfilter.RenderFilter;
import renderfilter.RenderFreeze;
import renderfilter.RenderProfiler;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * The mixed scene: rows of block entities and entities from vanilla, Create and Mekanism, far from the water wheels.
 * Checks that the profiler sees every type, that hiding works for every type on whichever path draws it (Flywheel or
 * the vanilla renderer dispatchers) and only inside the zone, and that hidden objects keep working; then measures what
 * each type costs, by the profiler and by hiding it (A/B), so the two can be compared.
 */
final class Mixed {

    static final int X0 = 1000, Y = 64, Z0 = 0, COPIES = 16, SPACING = 2, ROW = 2;

    /** One row of the scene: a type id, whether it is an entity, and how to place one copy at [pos]. */
    record Station(String id, boolean entity, BiConsumer<ServerLevel, BlockPos> place) {}

    static final List<Station> STATIONS = List.of(
        // Tall ones at the far (north) end, so they don't cover the rest from the camera.
        block("mekanismgenerators:wind_generator", (l, p) -> l.setBlock(p, facing(byId("mekanismgenerators:wind_generator"), Direction.SOUTH), 3)),
        // Create's small water wheel: the known-heavy reference (the wheel bench measures each one by hiding it, on
        // Create's CPU renderer), so the profiler's ranking can be checked against an independent measurement.
        block("create:water_wheel", (l, p) -> l.setBlock(p, AllBlocks.WATER_WHEEL.getDefaultState().setValue(DirectionalBlock.FACING, Direction.EAST), 3)),
        block("minecraft:chest", (l, p) -> l.setBlock(p, Blocks.CHEST.defaultBlockState(), 3)),
        block("minecraft:sign", Mixed::sign),
        block("minecraft:banner", Mixed::banner),
        block("minecraft:beacon", (l, p) -> {
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) l.setBlock(p.offset(dx, -1, dz), Blocks.IRON_BLOCK.defaultBlockState(), 3);
            l.setBlock(p, Blocks.BEACON.defaultBlockState(), 3);
        }),
        block("minecraft:enchanting_table", (l, p) -> l.setBlock(p, Blocks.ENCHANTING_TABLE.defaultBlockState(), 3)),
        block("minecraft:shulker_box", (l, p) -> l.setBlock(p, Blocks.PURPLE_SHULKER_BOX.defaultBlockState(), 3)),
        block("minecraft:bell", (l, p) -> l.setBlock(p, Blocks.BELL.defaultBlockState(), 3)),
        block("minecraft:skull", (l, p) -> l.setBlock(p, Blocks.DRAGON_HEAD.defaultBlockState(), 3)),
        block("minecraft:decorated_pot", (l, p) -> l.setBlock(p, Blocks.DECORATED_POT.defaultBlockState(), 3)),
        // A lectern with a book next to one without: one type whose renderer draws into its buffers for one and nothing
        // for the other, like Mekanism's cables with and without energy. Frozen, the empty one is a copy of nothing.
        block("minecraft:lectern", (l, p) -> {
            l.setBlock(p, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.HAS_BOOK, true), 3);
            l.setBlock(p.south(), Blocks.LECTERN.defaultBlockState(), 3);
        }),
        // A continuous line of shafts turned by a creative motor (placed with the row, below).
        block("create:simple_kinetic", (l, p) -> {
            BlockState shaft = AllBlocks.SHAFT.getDefaultState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
            l.setBlock(p, shaft, 3);
            l.setBlock(p.east(), shaft, 3);
        }),
        block("create:mechanical_press", (l, p) -> l.setBlock(p, AllBlocks.MECHANICAL_PRESS.getDefaultState(), 3)),
        block("create:encased_fan", (l, p) -> l.setBlock(p, AllBlocks.ENCASED_FAN.getDefaultState().setValue(DirectionalBlock.FACING, Direction.UP), 3)),
        // Mekanism: a creative energy cube next to a basic one. (The basic one stays empty: placed with setBlock, the
        // cubes' side config isn't set up, so the creative one doesn't push energy. The full creative cube draws its core;
        // the empty basic one draws nothing, but its renderer is still called and cancelled, which is what's tested.)
        block("mekanism:creative_energy_cube", (l, p) -> {
            l.setBlock(p, facing(byId("mekanism:creative_energy_cube"), Direction.SOUTH), 3);
            l.setBlock(p.south(), facing(byId("mekanism:basic_energy_cube"), Direction.SOUTH), 3);
        }),
        block("mekanism:basic_energy_cube", (l, p) -> {}), // placed with the creative cube, one block south
        // Create contraption: creative motor (in the floor) -> mechanical bearing -> one plank, assembled when turned.
        entity("create:stationary_contraption", (l, p) -> {
            l.setBlock(p.below(), AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING, Direction.UP), 3);
            l.setBlock(p, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(DirectionalBlock.FACING, Direction.UP), 3);
            l.setBlock(p.above(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        }),
        entity("minecraft:cow", (l, p) -> mob(l, p, EntityType.COW)),
        entity("minecraft:sheep", (l, p) -> mob(l, p, EntityType.SHEEP)),
        entity("minecraft:villager", (l, p) -> mob(l, p, EntityType.VILLAGER)),
        entity("minecraft:armor_stand", (l, p) -> {
            ArmorStand stand = new ArmorStand(l, p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
            stand.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            stand.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
            stand.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
            l.addFreshEntity(stand);
        }),
        entity("minecraft:item_frame", (l, p) -> {
            ItemFrame frame = new ItemFrame(l, p, Direction.UP);
            frame.setItem(new ItemStack(Items.DIAMOND_SWORD));
            l.addFreshEntity(frame);
        }),
        entity("minecraft:item", (l, p) -> {
            ItemEntity item = new ItemEntity(l, p.getX() + 0.5, p.getY() + 0.3, p.getZ() + 0.5, new ItemStack(Items.DIAMOND));
            item.setNoGravity(true);
            item.setNeverPickUp();
            item.setUnlimitedLifetime();
            item.setDeltaMovement(Vec3.ZERO);
            l.addFreshEntity(item);
        }),
        entity("minecraft:chest_minecart", (l, p) -> {
            MinecartChest cart = new MinecartChest(l, p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            cart.setNoGravity(true);
            l.addFreshEntity(cart);
        }));

    /** The zone: the first half of every row (copies 0..7). */
    static final BlockPos ZONE_A = new BlockPos(X0 - 3, Y - 4, Z0 - 4), ZONE_B = new BlockPos(X0 + COPIES / 2 * SPACING - 1, Y + 10, Z0 + STATIONS.size() * ROW + 4);
    /** A zone around everything, for the measurements. */
    static final BlockPos ALL_A = new BlockPos(X0 - 4, Y - 4, Z0 - 4), ALL_B = new BlockPos(X0 + COPIES * SPACING + 4, Y + 10, Z0 + STATIONS.size() * ROW + 4);

    private Mixed() {}

    private static Station block(String id, BiConsumer<ServerLevel, BlockPos> place) {
        return new Station(id, false, place);
    }

    private static Station entity(String id, BiConsumer<ServerLevel, BlockPos> place) {
        return new Station(id, true, place);
    }

    static BlockPos at(int row, int copy) {
        return new BlockPos(X0 + copy * SPACING, Y, Z0 + row * ROW);
    }

    // ------------------------------------------------------------------ Building

    static void build() {
        Game.server(level -> {
            for (int x = ALL_A.getX(); x <= ALL_B.getX(); x++) {
                for (int z = ALL_A.getZ(); z <= ALL_B.getZ(); z++) level.setBlock(new BlockPos(x, Y - 1, z), Blocks.STONE.defaultBlockState(), 2);
            }
            for (int row = 0; row < STATIONS.size(); row++) {
                Station s = STATIONS.get(row);
                for (int copy = 0; copy < COPIES; copy++) s.place().accept(level, at(row, copy));
                if (s.id().equals("create:simple_kinetic")) {
                    level.setBlock(at(row, 0).west(), AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING, Direction.EAST), 3);
                }
            }
        });
        teleport();
        Game.ticks(200); // chunks, meshes, visuals, contraptions assembled
    }

    static void teleport() {
        Game.server(level -> {
            ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            // Straight above the middle, looking down, north at the top of the screen.
            player.teleportTo(level, X0 + COPIES * SPACING / 2.0, Y + 36, Z0 + STATIONS.size() * ROW / 2.0, 180, 90);
        });
    }

    private static int rowOf(String id) {
        for (int i = 0; i < STATIONS.size(); i++) if (STATIONS.get(i).id().equals(id)) return i;
        throw new IllegalArgumentException(id);
    }

    private static Block byId(String id) {
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
        if (block == Blocks.AIR) throw new IllegalStateException("Block " + id + " isn't registered (is Mekanism loaded?)");
        return block;
    }

    /** [block]'s default state facing [dir], whatever its facing property is called. */
    private static BlockState facing(Block block, Direction dir) {
        BlockState state = block.defaultBlockState();
        for (Property<?> property : state.getProperties()) {
            if (property instanceof DirectionProperty facing && facing.getPossibleValues().contains(dir)) return state.setValue(facing, dir);
        }
        return state;
    }

    private static void sign(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            SignText text = new SignText().setMessage(0, Component.literal("Render Filter")).setMessage(1, Component.literal("bench sign"))
                .setMessage(2, Component.literal("with four lines")).setMessage(3, Component.literal("of text " + pos.getX()));
            sign.setText(text, true);
            sign.setChanged();
            level.sendBlockUpdated(pos, sign.getBlockState(), sign.getBlockState(), 3);
        }
    }

    private static void banner(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.WHITE_BANNER.defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof BannerBlockEntity banner) {
            var patterns = level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
            BannerPatternLayers layers = new BannerPatternLayers.Builder()
                .add(patterns.getOrThrow(BannerPatterns.STRIPE_TOP), DyeColor.RED)
                .add(patterns.getOrThrow(BannerPatterns.CROSS), DyeColor.BLUE)
                .add(patterns.getOrThrow(BannerPatterns.BORDER), DyeColor.BLACK)
                .add(patterns.getOrThrow(BannerPatterns.FLOWER), DyeColor.YELLOW).build();
            ItemStack stack = new ItemStack(Items.WHITE_BANNER);
            stack.set(DataComponents.BANNER_PATTERNS, layers);
            banner.applyComponentsFromItemStack(stack);
            banner.setChanged();
            level.sendBlockUpdated(pos, banner.getBlockState(), banner.getBlockState(), 3);
        }
    }

    private static void mob(ServerLevel level, BlockPos pos, EntityType<? extends Mob> type) {
        Mob mob = type.create(level);
        if (mob == null) return;
        mob.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 180, 0);
        mob.setNoAi(true);
        mob.setSilent(true);
        mob.setPersistenceRequired();
        level.addFreshEntity(mob);
    }

    // ------------------------------------------------------------------ Client-side census

    static Object type(Station s) {
        ResourceLocation id = ResourceLocation.parse(s.id());
        return s.entity() ? BuiltInRegistries.ENTITY_TYPE.get(id) : BuiltInRegistries.BLOCK_ENTITY_TYPE.get(id);
    }

    /** How many of [s]'s objects the client has loaded, inside or outside the current zones. Client thread. */
    static int count(Station s, boolean inZone) {
        Object type = type(s);
        int n = 0;
        if (s.entity()) {
            for (Entity e : Game.MC.level.entitiesForRendering()) {
                if (e.getType() == type && RenderFilter.rules().inZone(e.getX(), e.getY(), e.getZ()) == inZone) n++;
            }
            return n;
        }
        for (int cx = ALL_A.getX() >> 4; cx <= ALL_B.getX() >> 4; cx++) {
            for (int cz = ALL_A.getZ() >> 4; cz <= ALL_B.getZ() >> 4; cz++) {
                LevelChunk chunk = Game.MC.level.getChunkSource().getChunk(cx, cz, false);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be.getType() == type && RenderFilter.rules().inZone(be.getBlockPos()) == inZone) n++;
                }
            }
        }
        return n;
    }

    static List<String> blockIds() {
        return STATIONS.stream().filter(s -> !s.entity()).map(Station::id).toList();
    }

    static List<String> entityIds() {
        return STATIONS.stream().filter(Station::entity).map(Station::id).toList();
    }

    static RenderProfiler.Report profile(int seconds) {
        CompletableFuture<RenderProfiler.Report> done = new CompletableFuture<>();
        Game.run(() -> RenderFilter.profile(seconds, done::complete));
        try {
            return done.get(seconds + 60L, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("The profile didn't finish", e);
        }
    }

    static void logProfile(String label, RenderProfiler.Report r) {
        Bench.info("Profile (" + label + "): " + r.header());
        for (String line : r.table(40)) Bench.info("    " + line);
        Game.run(() -> RenderFilter.save(r));
    }

    // ------------------------------------------------------------------ Checks

    static void checks() {
        teleport();
        Game.ticks(100);
        RenderFilter.clearZones();
        RenderFilter.setTypes(List.of(), List.of());
        RenderFilter.setEnabled(true);
        Game.ticks(40);
        String path = Bench.SHADERS ? "shaders" : Bench.backend();
        Bench.info("");
        Bench.info("Mixed scene (" + path + "): " + STATIONS.size() + " rows of " + COPIES);
        for (Station s : STATIONS) {
            int n = Game.get(() -> count(s, true) + count(s, false));
            Bench.check("mixed setup: " + s.id() + " is loaded on the client (" + n + ")", n > 0);
        }
        Game.screenshot("m1-mixed-" + path + "-filter-off");

        RenderProfiler.Report off = profile(5);
        logProfile("mixed, " + path + ", nothing hidden", off);
        for (Station s : STATIONS) {
            RenderProfiler.Row row = off.row(s.id());
            boolean seen = row != null && (row.calls() > 0 || row.flywheelVisuals() > 0);
            Bench.check("profiler sees " + s.id() + (row == null ? " (no row)" : String.format(Locale.ROOT,
                " (%.3f ms/frame, %.1f calls/frame, Flywheel visuals %d)", row.totalMs(), row.calls(), row.flywheelVisuals())), seen);
        }

        RenderFilter.addZone(ZONE_A, ZONE_B);
        RenderFilter.setTypes(blockIds(), entityIds());
        Game.ticks(60);
        Game.screenshot("m2-mixed-" + path + "-filter-on");
        hiddenChecks("listed types, " + path, profile(5));
        functionChecks(path);

        // Patterns: '*' for both kinds hides every type in the zone, the same way.
        RenderFilter.setTypes(List.of("*"), List.of("*"));
        Game.ticks(60);
        hiddenChecks("'*' patterns, " + path, profile(4));
        Game.screenshot("m3-mixed-" + path + "-star");

        if (!Bench.SHADERS) {
            // The same with Flywheel off: Create's and the contraption's renderers take over and must be cancelled too.
            RenderFilter.setTypes(blockIds(), entityIds());
            Bench.setBackend("off");
            Game.ticks(40);
            hiddenChecks("listed types, flywheel:off", profile(5));
            Game.screenshot("m4-mixed-backend-off-filter-on");
            functionChecks("flywheel:off");
            // Ranking: with Create on its CPU renderer, a water wheel is known to cost far more than anything else here
            // (measured by hiding in the wheel bench), so the profiler should put it first.
            RenderFilter.setEnabled(false);
            Game.ticks(20);
            RenderProfiler.Report cpu = profile(5);
            logProfile("mixed, flywheel:off, nothing hidden", cpu);
            String top = cpu.rows().isEmpty() ? "none" : cpu.rows().get(0).id();
            Bench.check("profiler ranks the known-heavy type (Create's water wheel on its CPU renderer) first with Flywheel off (top: " + top + ")",
                top.equals("create:water_wheel"));
            Bench.setBackend("DEFAULT");
        }

        RenderFilter.setEnabled(false);
        Game.ticks(40);
        RenderProfiler.Report after = profile(3);
        double skipped = after.rows().stream().mapToDouble(RenderProfiler.Row::skipped).sum();
        Bench.check("filter off: nothing is skipped and no Flywheel visual is empty (skipped " + skipped + ", empty "
            + (FlywheelHook.hiddenVisuals() + FlywheelHook.hiddenEntityVisuals()) + ")",
            skipped == 0 && FlywheelHook.hiddenVisuals() + FlywheelHook.hiddenEntityVisuals() == 0);
        RenderFilter.clearZones();
        RenderFilter.setTypes(RenderFilter.DEFAULT_TYPES, List.of());
        RenderFilter.setEnabled(true);
    }

    /** Every station is hidden inside the zone and still drawn outside it, on whichever path draws it. */
    private static void hiddenChecks(String label, RenderProfiler.Report r) {
        logProfile("mixed, " + label, r);
        for (Station s : STATIONS) {
            int in = Game.get(() -> count(s, true)), out = Game.get(() -> count(s, false));
            RenderProfiler.Row row = r.row(s.id());
            if (row != null && row.flywheelVisuals() >= 0) {
                int hidden = Game.get(() -> FlywheelHook.hiddenVisuals(type(s)));
                Bench.check(label + ": Flywheel " + s.id() + ": " + hidden + " of " + in + " in the zone have an empty visual, "
                    + out + " outside keep theirs", hidden == in && in > 0 && row.flywheelVisuals() - hidden == out && out > 0);
            } else {
                Bench.check(label + ": renderer " + s.id() + (row == null ? ": no row" : String.format(Locale.ROOT,
                        ": %.1f calls/frame skipped in the zone (%d there), %.1f calls/frame drawn outside (%d there)",
                        row.skipped(), in, row.calls(), out)),
                    row != null && row.skipped() > 0 && row.calls() > 0);
            }
        }
    }

    /** Hidden objects keep working: on the server, and on the client where they still tick. */
    private static void functionChecks(String path) {
        // Client: a hidden enchanting table still animates its book (its client tick runs).
        BlockPos table = at(rowOf("minecraft:enchanting_table"), 0);
        int t0 = Game.get(() -> Game.MC.level.getBlockEntity(table) instanceof EnchantingTableBlockEntity e ? e.time : -1);
        Game.ticks(20);
        int t1 = Game.get(() -> Game.MC.level.getBlockEntity(table) instanceof EnchantingTableBlockEntity e ? e.time : -1);
        Bench.check("client [" + path + "]: a hidden enchanting table still ticks (time " + t0 + " -> " + t1 + ")", t0 >= 0 && t1 > t0);

        // Client: a hidden cow is still there and ticking.
        Vec3 cowAt = Vec3.atBottomCenterOf(at(rowOf("minecraft:cow"), 0));
        int[] cow = Game.get(() -> tickOf(EntityType.COW, cowAt));
        Game.ticks(20);
        int[] cow2 = Game.get(() -> tickOf(EntityType.COW, cowAt));
        Bench.check("client [" + path + "]: a hidden cow is loaded and ticking (tickCount " + cow[0] + " -> " + cow2[0] + ")", cow[0] >= 0 && cow2[0] > cow[0]);

        // Server + client: a hidden Create contraption keeps turning.
        BlockPos bearing = at(rowOf("create:stationary_contraption"), 0);
        float a0 = Game.serverGet(l -> l.getBlockEntity(bearing) instanceof MechanicalBearingBlockEntity b ? b.getInterpolatedAngle(0) : Float.NaN);
        Game.ticks(10);
        float a1 = Game.serverGet(l -> l.getBlockEntity(bearing) instanceof MechanicalBearingBlockEntity b ? b.getInterpolatedAngle(0) : Float.NaN);
        boolean clientHas = Game.get(() -> !Game.MC.level.getEntities((Entity) null, new net.minecraft.world.phys.AABB(bearing).inflate(1.5),
            e -> e.getType() == BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse("create:stationary_contraption"))).isEmpty());
        Bench.check(String.format(Locale.ROOT, "server [%s]: a hidden contraption keeps turning (bearing angle %.1f -> %.1f), and the client still has its entity (%s)",
            path, a0, a1, clientHas), !Float.isNaN(a0) && a0 != a1 && clientHas);

        // Server: the hidden shafts keep their speed.
        BlockPos shaft = at(rowOf("create:simple_kinetic"), 0);
        float speed = Game.serverGet(l -> l.getBlockEntity(shaft) instanceof KineticBlockEntity k ? k.getSpeed() : Float.NaN);
        Bench.check("server [" + path + "]: hidden shafts turn (" + speed + " RPM)", !Float.isNaN(speed) && speed != 0);

        // Server: a hidden beacon (vanilla, not Create) still gives its effect. Only this one, inside the zone, gets one.
        BlockPos beacon = at(rowOf("minecraft:beacon"), 0);
        Game.server(l -> {
            if (l.getBlockEntity(beacon) instanceof BeaconBlockEntity b) {
                CompoundTag tag = b.saveWithoutMetadata(l.registryAccess());
                tag.putString("primary_effect", "minecraft:speed");
                b.loadWithComponents(tag, l.registryAccess());
            }
            l.getServer().getPlayerList().getPlayers().get(0).removeEffect(MobEffects.MOVEMENT_SPEED);
        });
        Game.ticks(100); // beacons apply their effect every 80 ticks
        boolean speed2 = Game.serverGet(l -> l.getServer().getPlayerList().getPlayers().get(0).hasEffect(MobEffects.MOVEMENT_SPEED));
        Bench.check("server [" + path + "]: a hidden beacon still gives the player its effect", speed2);
    }

    /** {tickCount} of the [type] entity nearest [at], or {-1}. */
    private static int[] tickOf(EntityType<?> type, Vec3 at) {
        Entity best = null;
        for (Entity e : Game.MC.level.entitiesForRendering()) {
            if (e.getType() == type && (best == null || e.distanceToSqr(at) < best.distanceToSqr(at))) best = e;
        }
        return new int[] {best == null || best.isRemoved() || best.distanceToSqr(at) > 4 ? -1 : best.tickCount};
    }

    // ------------------------------------------------------------------ Frame times

    /**
     * Profiles the scene, then measures by A/B what hiding saves: everything at once, then each type alone (the
     * profiler's top renderer types and every Flywheel-drawn type), so each saving can be set against what the
     * profiler attributed to it. Finally the same view with nothing in it.
     */
    static void perf() {
        int blocks = Integer.getInteger("rfbench.mixedBlocks", 4);
        int seconds = Integer.getInteger("rfbench.blockSeconds", 8);
        teleport();
        RenderFilter.clearZones();
        RenderFilter.addZone(ALL_A, ALL_B);
        RenderFilter.setTypes(List.of(), List.of());
        RenderFilter.setEnabled(true);
        String path = Bench.SHADERS ? "shaders" : Bench.backend();
        Bench.info("");
        Bench.info("Mixed scene frame times (" + path + "): zone around everything; A/B blocks of " + seconds + " s, " + blocks + " per comparison, order off,on,on,off");
        Game.sleep(8000); // warm up
        RenderProfiler.Report base = profile(10);
        logProfile("mixed perf, " + path + ", nothing hidden", base);

        Result all = ab("every station type", blocks, seconds, () -> RenderFilter.setTypes(blockIds(), entityIds()));
        double attributed = 0;
        for (Station s : STATIONS) {
            RenderProfiler.Row row = base.row(s.id());
            if (row != null) attributed += row.totalMs();
        }
        Bench.info(String.format(Locale.ROOT, "  -> profiler attributed %.2f ms/frame to these types; hiding them saved %.2f ms/frame", attributed, all.savedMs()));

        List<String> picks = new ArrayList<>();
        for (RenderProfiler.Row row : base.rows()) {
            boolean station = STATIONS.stream().anyMatch(s -> s.id().equals(row.id()));
            if (!station) continue;
            if (row.flywheelVisuals() > 0 || picks.stream().filter(p -> base.row(p).flywheelVisuals() < 0).count() < 8) picks.add(row.id());
        }
        // Mekanism's energy cube draws its core later in the frame (a deferred "lazy" renderer), which the profiler
        // can't see; measure it anyway to show that blind spot.
        if (!picks.contains("mekanism:creative_energy_cube")) picks.add("mekanism:creative_energy_cube");
        for (String id : picks) {
            Station s = STATIONS.stream().filter(st -> st.id().equals(id)).findFirst().orElseThrow();
            RenderProfiler.Row row = base.row(id);
            Result r = ab(id, blocks, seconds, () -> RenderFilter.setTypes(s.entity() ? List.of() : List.of(id), s.entity() ? List.of(id) : List.of()));
            Bench.info(String.format(Locale.ROOT, "  -> %s: profiler %.3f ms/frame (main %.3f + shadow %.3f, %.1f calls/frame, Flywheel visuals %d); hiding saved %.3f ms/frame",
                id, row.totalMs(), row.mainMs(), row.shadowMs(), row.calls(), row.flywheelVisuals(), r.savedMs()));
        }

        // The same view with nothing in it: the most hiding could give back.
        RenderFilter.setEnabled(false);
        Game.server(level -> {
            for (int x = ALL_A.getX(); x <= ALL_B.getX(); x++) {
                for (int z = ALL_A.getZ(); z <= ALL_B.getZ(); z++) {
                    for (int y = Y - 2; y <= Y + 8; y++) if (y != Y - 1) level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2 | 16);
                    level.setBlock(new BlockPos(x, Y - 1, z), Blocks.STONE.defaultBlockState(), 2 | 16);
                }
            }
            level.getEntities((Entity) null, new net.minecraft.world.phys.AABB(ALL_A.getX(), Y - 4, ALL_A.getZ(), ALL_B.getX() + 1, Y + 12, ALL_B.getZ() + 1),
                e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        });
        Game.ticks(100);
        Game.sleep(4000);
        Bench.info(String.format(Locale.ROOT, "  %-10s nothing in the scene: %s", path, measure(seconds).line()));
        RenderFilter.clearZones();
        RenderFilter.setTypes(RenderFilter.DEFAULT_TYPES, List.of());
        RenderFilter.setEnabled(true);
    }

    // ------------------------------------------------------------------ Frozen but visible (prototype)

    /**
     * Freezing (prototype, {@code renderfilter.RenderFreeze}): every station's block entity type frozen in a zone around
     * everything. Checks that frozen objects are still drawn, from recordings made once (not every frame), and recorded
     * again when the server sends new data; then measures what freezing saves against what hiding saves, for every
     * station block type at once and for the most expensive ones alone.
     */
    static void freeze() {
        int blocks = Integer.getInteger("rfbench.mixedBlocks", 4);
        int seconds = Integer.getInteger("rfbench.blockSeconds", 8);
        int top = Integer.getInteger("rfbench.freezeTop", 5);
        teleport();
        Game.ticks(100);
        RenderFilter.clearZones();
        RenderFilter.addZone(ALL_A, ALL_B);
        RenderFilter.setTypes(List.of(), List.of());
        RenderFilter.setEnabled(true);
        Game.ticks(40);
        String path = Bench.SHADERS ? "shaders" : Bench.backend();
        Bench.info("");
        Bench.info("Freeze (prototype), mixed scene (" + path + "): every station block entity type frozen in a zone around everything");
        Game.screenshot("f1-freeze-" + path + "-off");
        RenderProfiler.Report shown = profile(5);

        RenderFilter.setTypes(List.of(), List.of(), blockIds());
        Game.ticks(60);
        long rec0 = RenderFreeze.records, rep0 = RenderFreeze.replays;
        Game.ticks(60);
        long rec1 = RenderFreeze.records, rep1 = RenderFreeze.replays;
        Bench.info("  " + Game.get(RenderFilter::status));
        Bench.check("freeze: no new recordings while nothing changes (" + (rec1 - rec0) + " in 3 s)", rec1 == rec0);
        Bench.check("freeze: frozen objects drawn from recordings (" + (rep1 - rep0) + " replays in 3 s)", rep1 > rep0);
        // An empty lectern draws nothing, while one with a book draws into its buffers: its frozen copy is of nothing
        // and its renderer is skipped. Mekanism's energy cube never draws into its buffers (it hands its core to its own
        // pass later in the frame), so its empty recordings are left to its renderer, and it stays visible.
        long blanks0 = RenderFreeze.blanks;
        Game.ticks(20);
        long blanks = RenderFreeze.blanks - blanks0;
        Bench.check("freeze: the empty lecterns' copies are of nothing, their renderer skipped (" + blanks + " in 1 s)",
            blanks > 0 && RenderFreeze.drawsIntoBuffers(BlockEntityType.LECTERN));
        Bench.check("freeze: Mekanism's energy cube, which draws later in the frame, is left to its renderer",
            !RenderFreeze.drawsIntoBuffers(BuiltInRegistries.BLOCK_ENTITY_TYPE.get(ResourceLocation.parse("mekanism:creative_energy_cube"))));
        Game.screenshot("f2-freeze-" + path + "-on");
        RenderProfiler.Report frozen = profile(5);
        logProfile("freeze, " + path + ", station block types frozen", frozen);
        for (Station s : STATIONS) {
            if (s.entity()) continue;
            RenderProfiler.Row before = shown.row(s.id()), after = frozen.row(s.id());
            if (before == null || before.calls() == 0) continue; // drawn by Flywheel, or draws nothing here: not frozen
            boolean drawn = after != null && after.calls() > 0 && after.skipped() == 0;
            Bench.check(String.format(Locale.ROOT, "freeze: %s still drawn (%.1f -> %.1f calls/frame, renderer %.3f -> %.3f ms/frame)", s.id(),
                before.calls(), after == null ? 0 : after.calls(), before.totalMs(), after == null ? 0 : after.totalMs()), drawn);
        }

        // New data from the server (a sign's text) makes that sign record again.
        long rec2 = RenderFreeze.records;
        BlockPos signAt = at(rowOf("minecraft:sign"), 3);
        Game.server(level -> {
            if (level.getBlockEntity(signAt) instanceof SignBlockEntity sign) {
                sign.setText(new SignText().setMessage(0, Component.literal("changed")), true);
                sign.setChanged();
                level.sendBlockUpdated(signAt, sign.getBlockState(), sign.getBlockState(), 3);
            }
        });
        Game.ticks(20);
        long again = RenderFreeze.records - rec2;
        Bench.check("freeze: a sign is recorded again after the server sends new text (" + again + " recordings)", again >= 1 && again <= 4);
        Game.screenshot("f3-freeze-" + path + "-sign-changed");

        // Frame times: freezing against hiding, everything at once, then the most expensive types alone.
        RenderFilter.setTypes(List.of(), List.of());
        Game.sleep(8000); // warm up
        Result allFrozen = ab("freeze: every station block type", blocks, seconds, () -> RenderFilter.setTypes(List.of(), List.of(), blockIds()));
        Result allHidden = ab("hide: every station block type", blocks, seconds, () -> RenderFilter.setTypes(blockIds(), List.of()));
        Bench.info(String.format(Locale.ROOT, "  -> every station block type: freezing saved %.3f ms/frame, hiding %.3f", allFrozen.savedMs(), allHidden.savedMs()));
        List<RenderProfiler.Row> picks = shown.rows().stream()
            .filter(r -> r.kind().equals("block") && r.calls() > 0 && blockIds().contains(r.id())).limit(top).toList();
        for (RenderProfiler.Row row : picks) {
            String id = row.id();
            Result f = ab("freeze: " + id, blocks, seconds, () -> RenderFilter.setTypes(List.of(), List.of(), List.of(id)));
            Result h = ab("hide: " + id, blocks, seconds, () -> RenderFilter.setTypes(List.of(id), List.of()));
            RenderProfiler.Row replay = frozen.row(id);
            Bench.info(String.format(Locale.ROOT, "  -> %s: profiler %.3f ms/frame drawn, %.3f replayed; freezing saved %.3f ms/frame, hiding %.3f",
                id, row.totalMs(), replay == null ? 0 : replay.totalMs(), f.savedMs(), h.savedMs()));
        }
        RenderFilter.clearZones();
        RenderFilter.setTypes(RenderFilter.DEFAULT_TYPES, List.of());
        RenderFilter.setEnabled(true);
    }

    /**
     * Frame times while flying over the scene ({@link AutoTest#flyNow}: an orbit looking at it, and out 160 blocks and
     * back), nothing listed against every block entity frozen and against everything hidden. Freezing must not make
     * flying slower than drawing everything as usual: the owner saw it do so in their world (2026-12-19).
     */
    static void fly() {
        Game.server(level -> {
            ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            // Spectators fly through blocks, so the server never pushes the camera back.
            player.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        });
        teleport();
        Game.ticks(100);
        Vec3 center = new Vec3(X0 + COPIES * SPACING / 2.0, Y, Z0 + STATIONS.size() * ROW / 2.0);
        AutoTest.FlyOptions o = new AutoTest.FlyOptions(30, 12, 11, 160, 22, Integer.getInteger("rfbench.mixedBlocks", 4), 4);
        AutoTest.FlyResult result;
        try {
            result = AutoTest.flyNow(o, center, 0, "bench, mixed scene");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        Bench.info(result.summary() + " Report: " + result.file());
        for (AutoTest.FlyComparison c : result.comparisons()) {
            Bench.info(String.format(Locale.ROOT, "  fly %-44s %-36s off %.3f ms, on %.3f ms (%+.3f), noise %.3f, p99 %.2f -> %.2f",
                c.path(), c.what(), c.offMs(), c.onMs(), c.onMs() - c.offMs(), c.noiseMs(), c.offP99(), c.onP99()));
            for (AutoTest.FlyLap lap : c.laps()) if (lap.on() && c.what().startsWith("frozen")) Bench.info("    lap: " + lap.freezing());
            if (c.what().startsWith("frozen")) {
                double change = c.onMs() - c.offMs();
                String path = c.path().split(",")[0];
                Bench.check(String.format(Locale.ROOT, "fly: freezing every block entity doesn't slow flying (%s: %+.3f ms/frame, noise %.3f)",
                    path, change, c.noiseMs()), change <= c.noiseMs() + 0.05);
                Bench.check(String.format(Locale.ROOT, "fly: freezing doesn't add stutter (%s: p99 %.2f -> %.2f ms)", path, c.offP99(), c.onP99()),
                    c.onP99() <= c.offP99() * 1.1);
                if (path.startsWith("orbit")) {
                    // Circling the same objects, the copies are made by the second lap: nothing new to merge, beside
                    // server data that changes nothing drawn (383 sections a lap here before 2026-12-19's fix).
                    long merges = c.laps().stream().filter(AutoTest.FlyLap::on).reduce((a, b) -> b).orElseThrow().merges();
                    Bench.check("fly: orbiting again merges only what changed (" + merges + " sections in the last lap)", merges <= 40);
                }
            }
        }
        Game.server(level -> level.getServer().getPlayerList().getPlayers().get(0).setGameMode(net.minecraft.world.level.GameType.CREATIVE));
        teleport();
    }

    record Result(double offMs, double onMs) {
        double savedMs() {
            return offMs - onMs;
        }
    }

    /** ABBA blocks of "nothing listed" against [hide]; returns mean frame ms of each. */
    private static Result ab(String label, int blocks, int seconds, Runnable hide) {
        List<FrameStats.Result> off = new ArrayList<>(), on = new ArrayList<>();
        for (int i = 0; i < blocks; i++) {
            boolean filter = (i % 4 == 1 || i % 4 == 2);
            if (filter) hide.run();
            else RenderFilter.setTypes(List.of(), List.of());
            Game.sleep(2000);
            FrameStats.Result r = measure(seconds);
            (filter ? on : off).add(r);
            Bench.info(String.format(Locale.ROOT, "  %-34s %-3s %s", label, filter ? "on" : "off", r.line()));
        }
        RenderFilter.setTypes(List.of(), List.of());
        double offMs = off.stream().mapToDouble(FrameStats.Result::meanMs).average().orElse(Double.NaN);
        double onMs = on.stream().mapToDouble(FrameStats.Result::meanMs).average().orElse(Double.NaN);
        Bench.info(String.format(Locale.ROOT, "%-36s hidden off %.3f ms (%.0f FPS) -> on %.3f ms (%.0f FPS): %+.3f ms/frame; block ms off %s on %s",
            label, offMs, 1000 / offMs, onMs, 1000 / onMs, onMs - offMs, msList(off), msList(on)));
        return new Result(offMs, onMs);
    }

    private static String msList(List<FrameStats.Result> rs) {
        return rs.stream().map(r -> String.format(Locale.ROOT, "%.3f", r.meanMs())).toList().toString();
    }

    private static FrameStats.Result measure(int seconds) {
        Game.run(() -> FrameStats.start(seconds * 4000));
        Game.sleep(seconds * 1000L);
        return Game.get(FrameStats::stop);
    }
}
