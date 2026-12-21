package particlefilter.scan;

import filtercore.api.Core;
import filtercore.api.FilterKind;
import filtercore.api.Scanner;
import filtercore.api.ScanResult;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import particlefilter.filter.ParticleKey;
import particlefilter.filter.ParticlePattern;
import particlefilter.filter.SpawnObservers;
import particlefilter.gui.RuleNames;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * The particle kind's part of the Scan page: records which particles spawn near the scanned block, and where, both
 * those that appeared and those the rules hid. Typed particles are keyed by particle type id, particles created without
 * a type by class name, and particles made from a block name the block after "@" ({@link ParticleKey}). A particle's
 * weight is how many spawned.
 */
public final class ParticleScanner implements Scanner {

    public static final ParticleScanner INSTANCE = new ParticleScanner();

    private static final Logger LOGGER = LoggerFactory.getLogger("Particle Filter");

    private final SpawnRecorder recorder = new SpawnRecorder();

    private ParticleScanner() {}

    @Override
    public FilterKind kind() {
        return ParticlePattern.KIND;
    }

    @Override
    public void start(Vec3 at, int radius) {
        recorder.start(at, radius);
    }

    @Override
    public void stop() {
        recorder.stop();
    }

    @Override
    public List<ScanResult> finish() {
        recorder.stop();
        List<ScanResult> list = new ArrayList<>();
        for (SpawnRecorder.Recorded r : recorder.collect()) {
            SpawnRecorder.Spawns all = r.all();
            int hiddenCount = r.hidden() == null ? 0 : r.hidden().count();
            list.add(new ScanResult(ParticlePattern.KIND, r.particle(), all.count(), hiddenCount, all.count(), all.box(), all.nearest(),
                blocks(all), blocks(r.shown())));
        }
        list.sort(Comparator.comparingInt(ScanResult::count).reversed());
        list.forEach(r -> LOGGER.info("Scan: {} x {}{}, {} hidden", r.count(), r.key(), ParticleKey.isTyped(r.key()) ? "" : " (untyped)", r.hiddenCount()));
        return list;
    }

    private static Map<BlockPos, Integer> blocks(SpawnRecorder.Spawns spawns) {
        return spawns == null ? Map.of() : Map.copyOf(spawns.blockCounts());
    }

    /** Records spawns while a scan runs; {@code ParticleFilter.init} adds it to {@link SpawnObservers}. */
    public SpawnObservers.Observer observer() {
        return observer;
    }

    private final SpawnObservers.Observer observer = new SpawnObservers.Observer() {
        @Override
        public boolean isObserving() {
            return recorder.isRunning();
        }

        @Override
        public void spawned(String key, boolean typed, double x, double y, double z, boolean hidden) {
            recorder.record(key, x, y, z, hidden);
        }
    };

    /** Particle Filter's texts: {@code particlefilter.scan.*}, and {@code particlefilter.grow*} for Grow to fit. */
    @Override
    public String key(String name) {
        return name.startsWith("grow") && !name.startsWith("grow_") ? "particlefilter." + name : "particlefilter.scan." + name;
    }

    @Override
    public String name(String key) {
        return ParticleKey.displayName(key);
    }

    @Override
    public String sourceName(String source) {
        return RuleNames.blockName(source);
    }

    @Override
    public String entryName(String entry) {
        return RuleNames.of(entry);
    }

    @Override
    public int color(String key) {
        return ParticleKey.isTyped(key) ? Core.COLOR_TYPED : Core.COLOR_UNTYPED;
    }

    @Override
    public String measure(int count, double weight) {
        return "×" + count;
    }

    /** The particle's id and kind, how many appeared and were hidden, where, and which rules hid them. */
    @Override
    public Component tooltip(ScanResult result) {
        String particle = result.key();
        int appeared = result.count() - result.hiddenCount();
        String where = boxText(result.spawns());
        var tip = Component.empty().append(Component.translatable(ParticleKey.isTyped(particle) ? "particlefilter.particle.typed.tooltip"
            : "particlefilter.particle.untyped.tooltip", particle)).append("\n");
        if (result.hiddenCount() == 0) return tip.append(Component.translatable("particlefilter.scan.row_appeared", appeared, where));
        tip.append(result.allHidden() ? Component.translatable("particlefilter.scan.row_hidden", result.count(), where)
            : Component.translatable("particlefilter.scan.row_mixed", appeared, result.hiddenCount(), where));
        List<String> by = Core.hiddenBy(ParticlePattern.KIND, particle, result.spawnBlocks().keySet(),
            Component.translatable("particlefilter.scan.col_everywhere").getString());
        String rules = by.isEmpty() ? Component.translatable("particlefilter.scan.hidden_by_changed").getString() : String.join(", ", by);
        return tip.append("\n").append(Component.translatable("particlefilter.scan.hidden_by", rules));
    }

    private static String boxText(AABB box) {
        return (int) Math.floor(box.minX) + ", " + (int) Math.floor(box.minY) + ", " + (int) Math.floor(box.minZ) + " → "
            + (int) Math.floor(box.maxX) + ", " + (int) Math.floor(box.maxY) + ", " + (int) Math.floor(box.maxZ);
    }
}
