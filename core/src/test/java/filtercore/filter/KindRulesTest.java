package filtercore.filter;

import filtercore.api.EntryPattern;
import filtercore.TestKinds;
import filtercore.api.FilterKind;
import filtercore.config.FilterMode;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import filtercore.world.WorldKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each kind's rules compiled on its own, from one config. */
class KindRulesTest {

    /** A second kind, as Render Filter will add: registered ids, no source part. */
    private static final FilterKind PLAIN = new FilterKind("plain", false, false);
    private static final FilterKind PARTICLES = TestKinds.PARTICLE;

    @TempDir
    Path dir;

    private final List<Runnable> cleanUp = new ArrayList<>();

    @AfterEach
    void leaveTheWorld() {
        cleanUp.forEach(Runnable::run);
        KindRules.setShowAll(false);
        WorldKey.set(null, null);
    }

    /** A zone over blocks [0, 4) on every axis, hiding [particle] and the plain kind's [plain]. */
    private static Zone zone(String particle, String plain) {
        Zone zone = new Zone();
        zone.setBox(0, 0, 0, 4, 4, 4);
        zone.set(PARTICLES, List.of(particle), List.of());
        zone.set(PLAIN, List.of(plain), List.of());
        return zone;
    }

    @Test
    void eachKindCompilesOnlyItsOwnZoneEntries() {
        Zone zone = zone("create:belt", "mekanism:*");

        KindRules.Snapshot particles = KindRules.compile(PARTICLES, FilterMode.ALL, List.of(), List.of(zone), EntryPattern.TagCheck.NONE);
        KindRules.Snapshot plain = KindRules.compile(PLAIN, FilterMode.ALL, List.of(), List.of(zone), EntryPattern.TagCheck.NONE);

        assertTrue(particles.hides("create:belt", 1, 1, 1));
        assertFalse(particles.hides("mekanism:pipe", 1, 1, 1));
        assertTrue(plain.hides("mekanism:pipe", 1, 1, 1));
        assertFalse(plain.hides("mekanism:pipe", 5, 1, 1), "outside the zone");
        assertFalse(plain.hides("create:belt", 1, 1, 1), "a particle entry, not a plain one");
    }

    @Test
    void zoneWithOnlyAnotherKindsEntriesAddsNoRules() {
        Zone zone = new Zone();
        zone.set(PLAIN, List.of("mekanism:*"), List.of());

        assertFalse(KindRules.compile(PARTICLES, FilterMode.ALL, List.of(), List.of(zone), EntryPattern.TagCheck.NONE).hasRules());
    }

    @Test
    void entryThatIsValidForOneKindOnlyIsMatchedAsWrittenInTheOther() {
        // "*@create:*" means something to particles but isn't a plain entry: like any entry that isn't valid, it then
        // matches only a key with exactly that name.
        KindRules.Snapshot plain = KindRules.compile(PLAIN, FilterMode.ALL, List.of("*@create:*"), List.of(), EntryPattern.TagCheck.NONE);

        assertFalse(plain.hides("create:belt", 0, 0, 0));
        assertTrue(plain.hasRules());
    }

    /** Like Render Filter's block entity kind: "*" hides every block entity, but only in zones. */
    private static final FilterKind ANY_IN_ZONES = new FilterKind("any_in_zones", false, false, true);

    @Test
    void bareStarHidesEverythingOfItsKindInAZone() {
        Zone zone = new Zone();
        zone.setBox(0, 0, 0, 4, 4, 4);
        zone.set(ANY_IN_ZONES, List.of("*"), List.of());

        KindRules.Snapshot rules = KindRules.compile(ANY_IN_ZONES, FilterMode.ALL, List.of(), List.of(zone), EntryPattern.TagCheck.NONE);

        assertTrue(rules.hides("create:water_wheel", 1, 1, 1));
        assertTrue(rules.hides("minecraft:chest", 3, 3, 3));
        assertFalse(rules.hides("minecraft:chest", 5, 1, 1), "outside the zone");
    }

    @Test
    void bareStarIsIgnoredEverywhere() {
        // Only a hand-edited file can put it there; it would hide every block entity in every world.
        KindRules.Snapshot rules = KindRules.compile(ANY_IN_ZONES, FilterMode.ALL, List.of("*", "create:*"), List.of(), EntryPattern.TagCheck.NONE);

        assertFalse(rules.hides("minecraft:chest", 0, 0, 0));
        assertTrue(rules.hides("create:water_wheel", 0, 0, 0), "the other entries still apply");
    }

    @Test
    void everyKindFollowsTheConfigAndHoldToShowAll() throws IOException {
        cleanUp.add(CoreConfig.onRulesChanged(KindRules::rebuildAll));
        CoreConfig.load(dir.resolve("particlefilter.json"));
        KindRules plain = KindRules.of(PLAIN);
        KindRules particles = KindRules.of(PARTICLES);
        CoreConfig.setHiddenEverywhere(PLAIN, "create:*", true);
        CoreConfig.setHiddenEverywhere(PARTICLES, "minecraft:smoke", true);

        assertTrue(plain.hides("create:belt", "create:belt", 0, 0, 0));
        assertFalse(plain.hides("minecraft:smoke", "minecraft:smoke", 0, 0, 0));
        assertTrue(particles.hides("minecraft:smoke", "minecraft:smoke", 0, 0, 0));
        assertFalse(particles.hides("create:belt", "create:belt", 0, 0, 0));

        KindRules.setShowAll(true);
        assertFalse(plain.hasRules());
        assertFalse(particles.hasRules());
        KindRules.setShowAll(false);
        assertTrue(plain.hides("create:belt", "create:belt", 0, 0, 0));

        CoreConfig.setHiddenEverywhere(PLAIN, "create:*", false);
        assertFalse(plain.hasRules());
    }

    @Test
    void sameKindGivesTheSameRulesAndAnIdIsOneKind() {
        assertSame(KindRules.of(PLAIN), KindRules.of(new FilterKind("plain", false, false)));
        assertThrows(IllegalArgumentException.class, () -> KindRules.of(new FilterKind("plain", true, false)));
    }

    @Test
    void rulesAskedForLateAreCompiledAtOnce() throws IOException {
        CoreConfig.load(dir.resolve("particlefilter.json"));
        CoreConfig.setHiddenEverywhere(new FilterKind("late", false, false), "create:*", true);

        assertTrue(KindRules.of(new FilterKind("late", false, false)).hides("create:belt", "create:belt", 0, 0, 0));
    }

    @Test
    void aKindKeepsItsCompiledRulesWhenAChangeLeavesThemAsTheyWere() throws IOException {
        // Render Filter drops every frozen copy when it gets new rules, so other changes mustn't make any.
        cleanUp.add(CoreConfig.onRulesChanged(KindRules::rebuildAll));
        CoreConfig.load(dir.resolve("filtercore.json"));
        WorldKey.set("World", "minecraft:overworld");
        Zone zone = CoreConfig.createZone(0, 0, 0, 4, 4, 4);
        CoreConfig.setHiddenInZone(zone, PLAIN, "create:*", true);
        CoreConfig.setHiddenEverywhere(PLAIN, "mekanism:*", true);
        KindRules plain = KindRules.of(PLAIN);
        KindRules.Snapshot before = plain.snapshot();

        CoreConfig.setHiddenEverywhere(PARTICLES, "minecraft:smoke", true);
        assertSame(before, plain.snapshot(), "another kind's rule");
        zone.name = "Renamed";
        CoreConfig.changed();
        assertSame(before, plain.snapshot(), "a zone's name");

        zone.setBox(0, 0, 0, 7, 4, 4);
        CoreConfig.changed();
        assertNotSame(before, plain.snapshot(), "a zone's size");
        assertTrue(plain.hides("create:belt", "create:belt", 6, 1, 1));
    }

    @Test
    void changedTagsAlwaysMakeNewRules() throws IOException {
        // The entries read the same, but "#tag" ones may answer differently.
        cleanUp.add(CoreConfig.onRulesChanged(KindRules::rebuildAll));
        CoreConfig.load(dir.resolve("filtercore.json"));
        CoreConfig.setHiddenEverywhere(PARTICLES, "*@#c:ores", true);
        KindRules.Snapshot before = KindRules.of(PARTICLES).snapshot();
        EntryPattern.TagCheck tagsBefore = KindRules.tags();

        KindRules.tagsChanged();

        assertNotSame(before, KindRules.of(PARTICLES).snapshot());
        assertNotSame(tagsBefore, KindRules.tags());
    }
}
