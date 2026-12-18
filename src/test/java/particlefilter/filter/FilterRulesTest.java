package particlefilter.filter;

import org.junit.jupiter.api.Test;
import particlefilter.config.FilterMode;
import particlefilter.config.Zone;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Compiling the saved rules into what particle spawning checks. */
class FilterRulesTest {

    private static final String SMOKE = "minecraft:smoke";
    private static final String FLAME = "minecraft:flame";

    /** A zone over blocks [0, 4) on every axis hiding [particles]. */
    private static Zone zone(String... particles) {
        Zone zone = new Zone();
        zone.setBox(0, 0, 0, 4, 4, 4);
        zone.set(ParticlePattern.KIND, List.of(particles), List.of());
        return zone;
    }

    /** Pretends only minecraft:iron_ore is in c:ores, so tag rules run without the game. */
    private static final EntryPattern.TagCheck ORES = (block, tag) -> tag.equals("c:ores") && block.equals("minecraft:iron_ore");

    private static KindRules.Snapshot compile(FilterMode mode, List<String> everywhere, Zone... zones) {
        return FilterRules.compile(mode, everywhere, List.of(zones), ORES);
    }

    // ---- particles everywhere and in zones ----

    @Test
    void particleHiddenEverywhereIsHiddenAnywhere() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(SMOKE));

        assertTrue(rules.hides(SMOKE, 1000, -50, 1e6));
        assertFalse(rules.hides(FLAME, 0, 0, 0));
    }

    @Test
    void zoneParticleIsHiddenOnlyInsideTheZone() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(), zone(FLAME));

        assertTrue(rules.hides(FLAME, 2, 2, 2));
        assertFalse(rules.hides(FLAME, 5, 2, 2));
        assertFalse(rules.hides(SMOKE, 2, 2, 2));
    }

    // ---- particles made from a block ----

    private static final String DUST_STONE = ParticleKey.withBlock("minecraft:block", "minecraft:stone");
    private static final String DUST_DIRT = ParticleKey.withBlock("minecraft:block", "minecraft:dirt");

    @Test
    void ruleForOneBlockHidesOnlyThatBlocksParticles() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(DUST_STONE));

        assertTrue(rules.hides(DUST_STONE, 0, 0, 0));
        assertFalse(rules.hides(DUST_DIRT, 0, 0, 0));
        assertFalse(rules.hides("minecraft:block", 0, 0, 0));
    }

    @Test
    void ruleForTheParticleHidesItFromEveryBlock() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of("minecraft:block"));

        assertTrue(rules.hides(DUST_STONE, 0, 0, 0));
        assertTrue(rules.hides(DUST_DIRT, 0, 0, 0));
    }

    @Test
    void zoneRuleForOneBlockStaysInsideTheZone() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(), zone(DUST_STONE));

        assertTrue(rules.hides(DUST_STONE, 2, 2, 2));
        assertFalse(rules.hides(DUST_STONE, 5, 2, 2));
        assertFalse(rules.hides(DUST_DIRT, 2, 2, 2));
    }

    @Test
    void zoneRuleForTheParticleCoversEveryBlockInsideIt() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(), zone("minecraft:block"));

        assertTrue(rules.hides(DUST_DIRT, 2, 2, 2));
        assertFalse(rules.hides(DUST_DIRT, 5, 2, 2));
    }

    @Test
    void zoneEdgesMatchZoneContains() {
        // The compiled box and Zone.contains (used for outlines and the menu) must agree on every edge.
        Zone zone = zone(FLAME);
        zone.setBox(-3, 60, 7, 5, 2, 4);
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(), zone);
        double[] xs = {-3.001, -3, -0.5, 1.999, 2};
        double[] ys = {59.999, 60, 61.999, 62};
        double[] zs = {6.999, 7, 10.999, 11};

        for (double x : xs) for (double y : ys) for (double z : zs) {
            assertEquals(zone.contains(x, y, z), rules.hides(FLAME, x, y, z), "at " + x + ", " + y + ", " + z);
        }
    }

    @Test
    void zoneWithNothingSwitchedOnIsLeftOut() {
        Zone off = zone();
        off.set(ParticlePattern.KIND, List.of(), List.of(FLAME));

        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(), off);

        assertEquals(List.of(), rules.zones());
        assertFalse(rules.hasRules());
    }

    @Test
    void laterChangesToTheConfigDoNotLeakIn() {
        // Particles may spawn off the client thread while the menu edits the config, so the snapshot copies.
        List<String> everywhere = new ArrayList<>(List.of(SMOKE));
        Zone zone = zone(FLAME);
        KindRules.Snapshot rules = compile(FilterMode.ALL, everywhere, zone);

        everywhere.add(FLAME);
        zone.on(ParticlePattern.KIND).add(SMOKE);

        assertFalse(rules.hides(FLAME, 100, 100, 100));
        assertFalse(rules.everywhere().exact().contains(FLAME));
        assertEquals(Set.of(FLAME), rules.zones().get(0).rules().exact());
    }

    // ---- groups: wildcards and tags ----

    private static final String TERRAIN = "net.minecraft.client.particle.TerrainParticle";

    @Test
    void modWildcardHidesEveryParticleOfThatMod() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of("geore:*"));

        assertTrue(rules.hides("geore:sparkle", 0, 0, 0));
        assertFalse(rules.hides(SMOKE, 0, 0, 0));
        assertFalse(rules.hides("minecraft:block@geore:ruby_ore", 0, 0, 0));
    }

    @Test
    void everythingFromAModsBlocks() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of("*@geore:*"));

        assertTrue(rules.hides("minecraft:block@geore:ruby_ore", 0, 0, 0));
        assertTrue(rules.hides(TERRAIN + "@geore:ruby_ore", 0, 0, 0));
        assertFalse(rules.hides(TERRAIN + "@minecraft:stone", 0, 0, 0));
        assertTrue(rules.everywhere().hidesEverythingFrom("geore:ruby_ore", ORES));
        assertFalse(rules.everywhere().hidesEverythingFrom("minecraft:stone", ORES));
    }

    @Test
    void oneParticleFromATagsBlocks() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of("minecraft:block@#c:ores"));

        assertTrue(rules.hides("minecraft:block@minecraft:iron_ore", 0, 0, 0));
        assertFalse(rules.hides(TERRAIN + "@minecraft:iron_ore", 0, 0, 0));
        assertFalse(rules.hides("minecraft:block@minecraft:stone", 0, 0, 0));
        assertFalse(rules.everywhere().hidesEverythingFrom("minecraft:iron_ore", ORES), "only one particle from it is hidden");
    }

    @Test
    void groupInAZoneStaysInsideTheZone() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(), zone("*@#c:ores"));

        assertTrue(rules.hides(TERRAIN + "@minecraft:iron_ore", 2, 2, 2));
        assertFalse(rules.hides(TERRAIN + "@minecraft:iron_ore", 5, 2, 2));
        assertFalse(rules.everywhere().hidesEverythingFrom("minecraft:iron_ore", ORES), "zones never skip breaking particles");
    }

    @Test
    void entriesAreReadWithMissingNamespacesAndSpaces() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(" smoke ", "*@stone"));

        assertTrue(rules.hides(SMOKE, 0, 0, 0));
        assertTrue(rules.hides(TERRAIN + "@minecraft:stone", 0, 0, 0));
    }

    @Test
    void invalidEntryOnlyMatchesItsExactName() {
        // As before groups existed, so a hand-edited oddity keeps doing what it did.
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of("Weird Name"));

        assertEquals(Set.of("Weird Name"), rules.everywhere().exact());
        assertTrue(rules.hides("Weird Name", 0, 0, 0));
        assertFalse(rules.hides(SMOKE, 0, 0, 0));
    }

    @Test
    void invalidEntryMatchesAsTheCompiledRulesDo() {
        // The Scan and Hidden pages ask entryMatches; it must agree with what spawning checks, block copies included.
        String entry = "Weird Name";
        KindRules.Snapshot rules = compile(FilterMode.ALL, List.of(entry));

        for (String key : List.of(entry, entry + "@minecraft:stone", SMOKE, SMOKE + "@minecraft:stone", "Weird")) {
            assertEquals(rules.hides(key, 0, 0, 0), ParticlePattern.entryMatches(entry, key, ORES), key);
        }
        assertTrue(ParticlePattern.entryMatches(entry, entry + "@minecraft:stone", ORES));

        String withBlock = "Weird@not a block"; // invalid, yet still matches a key written exactly like it
        KindRules.Snapshot blockRules = compile(FilterMode.ALL, List.of(withBlock));
        for (String key : List.of(withBlock, "Weird", "Weird@minecraft:stone")) {
            assertEquals(blockRules.hides(key, 0, 0, 0), ParticlePattern.entryMatches(withBlock, key, ORES), key);
        }
        assertTrue(ParticlePattern.entryMatches(withBlock, withBlock, ORES));
    }

    // ---- Active rules ----

    private static final List<String> EVERYWHERE = List.of(SMOKE, "*@minecraft:stone");
    private static final String STONE_DEBRIS = TERRAIN + "@minecraft:stone";

    @Test
    void allKeepsEveryRule() {
        KindRules.Snapshot rules = compile(FilterMode.ALL, EVERYWHERE, zone(FLAME));

        assertTrue(rules.hides(SMOKE, 100, 100, 100));
        assertTrue(rules.hides(STONE_DEBRIS, 100, 100, 100));
        assertTrue(rules.hides(FLAME, 1, 1, 1));
    }

    @Test
    void everywhereOnlyPausesZones() {
        KindRules.Snapshot rules = compile(FilterMode.EVERYWHERE, EVERYWHERE, zone(FLAME));

        assertTrue(rules.hides(SMOKE, 100, 100, 100));
        assertTrue(rules.everywhere().hidesEverythingFrom("minecraft:stone", ORES));
        assertFalse(rules.hides(FLAME, 1, 1, 1));
    }

    @Test
    void zonesOnlyPausesEverywhereIncludingBlockGroups() {
        KindRules.Snapshot rules = compile(FilterMode.ZONES, EVERYWHERE, zone(FLAME));

        assertFalse(rules.hides(SMOKE, 100, 100, 100));
        assertFalse(rules.hides(STONE_DEBRIS, 100, 100, 100));
        assertFalse(rules.everywhere().hidesEverythingFrom("minecraft:stone", ORES));
        assertTrue(rules.hides(FLAME, 1, 1, 1));
    }

    @Test
    void noneHidesNothing() {
        // Also what holding the Show All Particles key compiles.
        KindRules.Snapshot rules = compile(FilterMode.NONE, EVERYWHERE, zone(FLAME));

        assertFalse(rules.hasRules());
        assertFalse(rules.everywhere().hidesEverythingFrom("minecraft:stone", ORES));
    }
}
