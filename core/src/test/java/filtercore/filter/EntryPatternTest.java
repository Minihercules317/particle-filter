package filtercore.filter;

import filtercore.TestKinds;
import filtercore.api.FilterKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading rule entries and matching them against keys: particles, and a kind that takes fewer parts. */
class EntryPatternTest {

    private static final String TERRAIN = "net.minecraft.client.particle.TerrainParticle";
    /** Pretends only geore:ruby_ore and minecraft:iron_ore are in c:ores. */
    private static final EntryPattern.TagCheck ORES = (block, tag) ->
        tag.equals("c:ores") && (block.equals("geore:ruby_ore") || block.equals("minecraft:iron_ore"));

    private static boolean matches(String entry, String key) {
        EntryPattern pattern = EntryPattern.parse(TestKinds.PARTICLE, entry);
        assertTrue(pattern != null, "not a valid entry: " + entry);
        return pattern.matches(key, ORES);
    }

    // ---- reading entries ----

    @Test
    void plainIdsAndClassNamesAreExact() {
        assertTrue(EntryPattern.parse(TestKinds.PARTICLE, "minecraft:smoke").isExact());
        assertTrue(EntryPattern.parse(TestKinds.PARTICLE, TERRAIN).isExact());
        assertTrue(EntryPattern.parse(TestKinds.PARTICLE, "minecraft:block@minecraft:stone").isExact());
    }

    @Test
    void wildcardsAndTagsAreNotExact() {
        assertFalse(EntryPattern.parse(TestKinds.PARTICLE, "geore:*").isExact());
        assertFalse(EntryPattern.parse(TestKinds.PARTICLE, "*@minecraft:stone").isExact());
        assertFalse(EntryPattern.parse(TestKinds.PARTICLE, "minecraft:block@geore:*").isExact());
        assertFalse(EntryPattern.parse(TestKinds.PARTICLE, "minecraft:block@#c:ores").isExact());
    }

    @Test
    void missingNamespacesBecomeMinecraft() {
        assertEquals("minecraft:smoke", EntryPattern.parse(TestKinds.PARTICLE, "smoke").toString());
        assertEquals("*@minecraft:stone", EntryPattern.parse(TestKinds.PARTICLE, "*@stone").toString());
        assertEquals("*@#minecraft:logs", EntryPattern.parse(TestKinds.PARTICLE, "*@#logs").toString());
        assertEquals(TERRAIN, EntryPattern.parse(TestKinds.PARTICLE, TERRAIN).toString()); // class names keep their dots
    }

    @Test
    void surroundingSpacesAreIgnored() {
        assertEquals("geore:*", EntryPattern.parse(TestKinds.PARTICLE, "  geore:*  ").toString());
    }

    @Test
    void invalidEntriesAreRejected() {
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, ""));
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, "   "));
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, "*"), "would hide every particle");
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, "*@"));
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, "*@*"));
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, "minecraft:sm*ke"));
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, "#c:ores"), "a tag is only for blocks");
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, "Minecraft:Smoke"));
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, "*@geore:ore*"));
    }

    @Test
    void partsAreReadable() {
        EntryPattern pattern = EntryPattern.parse(TestKinds.PARTICLE, "geore:*@#c:ores");
        assertEquals("geore", pattern.idNamespace());
        assertEquals("c:ores", pattern.sourceTag());
        assertNull(pattern.sourceNamespace());
        assertTrue(EntryPattern.parse(TestKinds.PARTICLE, "*@geore:*").anyId());
        assertEquals("geore", EntryPattern.parse(TestKinds.PARTICLE, "*@geore:*").sourceNamespace());
    }

    // ---- matching ----

    @Test
    void exactEntryMatchesOnlyThatParticle() {
        assertTrue(matches("minecraft:smoke", "minecraft:smoke"));
        assertFalse(matches("minecraft:smoke", "minecraft:large_smoke"));
    }

    @Test
    void particleWithoutBlockPartMatchesItFromAnyBlock() {
        assertTrue(matches("minecraft:block", "minecraft:block@minecraft:stone"));
        assertTrue(matches("minecraft:block", "minecraft:block"));
        assertTrue(matches(TERRAIN, TERRAIN + "@geore:ruby_ore"));
    }

    @Test
    void modWildcardMatchesEveryParticleOfThatMod() {
        assertTrue(matches("geore:*", "geore:sparkle"));
        assertTrue(matches("geore:*", "geore:sparkle@minecraft:stone"));
        assertFalse(matches("geore:*", "minecraft:block@geore:ruby_ore"), "made from a GeOre block, but not a GeOre particle");
        assertFalse(matches("geore:*", "georex:sparkle"), "another mod whose name starts the same");
        assertFalse(matches("minecraft:*", TERRAIN), "class names have no mod");
    }

    @Test
    void anyParticleFromABlockOrModsBlocks() {
        assertTrue(matches("*@geore:*", "minecraft:block@geore:ruby_ore"));
        assertTrue(matches("*@geore:*", TERRAIN + "@geore:ruby_ore"));
        assertFalse(matches("*@geore:*", "minecraft:block@minecraft:stone"));
        assertFalse(matches("*@geore:*", "geore:sparkle"), "not made from a block");
        assertTrue(matches("*@minecraft:stone", TERRAIN + "@minecraft:stone"));
        assertFalse(matches("*@minecraft:stone", TERRAIN + "@minecraft:stone_bricks"));
    }

    @Test
    void oneParticleFromOneModsBlocks() {
        assertTrue(matches("minecraft:block@geore:*", "minecraft:block@geore:ruby_ore"));
        assertFalse(matches("minecraft:block@geore:*", TERRAIN + "@geore:ruby_ore"));
    }

    @Test
    void tagsMatchTheBlocksInThem() {
        assertTrue(matches("*@#c:ores", TERRAIN + "@geore:ruby_ore"));
        assertTrue(matches("*@#c:ores", "minecraft:block@minecraft:iron_ore"));
        assertFalse(matches("*@#c:ores", TERRAIN + "@minecraft:stone"));
        assertFalse(matches("*@#c:ores", "minecraft:smoke"));
    }

    @Test
    void modParticlesFromAnotherModsBlocks() {
        assertTrue(matches("minecraft:*@geore:*", "minecraft:block@geore:ruby_ore"));
        assertFalse(matches("minecraft:*@geore:*", TERRAIN + "@geore:ruby_ore"));
    }

    // ---- one entry covering another ----

    private static boolean covers(String rule, String entry) {
        return EntryPattern.covers(TestKinds.PARTICLE, rule, entry, ORES);
    }

    @Test
    void modWildcardCoversItsParticles() {
        assertTrue(covers("geore:*", "geore:sparkle"));
        assertTrue(covers("geore:*", "geore:sparkle@minecraft:stone"));
        assertTrue(covers("geore:*", "geore:*@minecraft:stone"));
        assertFalse(covers("geore:*", "minecraft:block@geore:ruby_ore"));
        assertFalse(covers("geore:*", "*@geore:*"));
        assertFalse(covers("geore:sparkle", "geore:*"), "narrower never covers wider");
    }

    @Test
    void particleCoversItFromEveryBlock() {
        assertTrue(covers("minecraft:block", "minecraft:block@minecraft:stone"));
        assertTrue(covers("minecraft:block", "minecraft:block@geore:*"));
        assertTrue(covers("minecraft:block", "minecraft:block@#c:ores"));
        assertFalse(covers("minecraft:block@minecraft:stone", "minecraft:block"));
    }

    @Test
    void anythingFromBlocksCoversEachParticleFromThem() {
        assertTrue(covers("*@geore:*", "minecraft:block@geore:ruby_ore"));
        assertTrue(covers("*@geore:*", "minecraft:block@geore:*"));
        assertTrue(covers("*@geore:*", "*@geore:ruby_ore"));
        assertFalse(covers("*@geore:*", "minecraft:block@minecraft:stone"));
        assertFalse(covers("*@geore:*", "geore:sparkle"), "not made from a block");
        assertFalse(covers("*@geore:*", "*@#c:ores"), "a tag may hold other mods' blocks");
    }

    @Test
    void tagCoversTheBlocksInIt() {
        assertTrue(covers("*@#c:ores", "*@geore:ruby_ore"));
        assertTrue(covers("*@#c:ores", "minecraft:block@minecraft:iron_ore"));
        assertFalse(covers("*@#c:ores", "*@minecraft:stone"));
        assertFalse(covers("*@#c:ores", "*@geore:*"));
    }

    @Test
    void entriesCoverThemselvesEvenWhenNotValid() {
        assertTrue(covers("minecraft:smoke", "minecraft:smoke"));
        assertTrue(covers("Weird Name", "Weird Name"));
        assertFalse(covers("Weird Name", "minecraft:smoke"));
    }

    // ---- a kind without a source part or class names ----

    /** Like Render Filter's block entity kind: registered ids only, nothing after "@". */
    private static final FilterKind PLAIN = new FilterKind("plain", false, false);

    @Test
    void kindWithoutASourcePartRejectsOne() {
        assertNull(EntryPattern.parse(PLAIN, "create:belt@minecraft:stone"));
        assertNull(EntryPattern.parse(PLAIN, "*@create:*"));
        assertNull(EntryPattern.parse(PLAIN, "*"), "would hide everything of the kind");
        assertEquals("create:*", EntryPattern.parse(PLAIN, "create:*").toString());
        assertEquals("minecraft:chest", EntryPattern.parse(PLAIN, "chest").toString());
    }

    // ---- a kind taking "*" in zones ----

    /** Like Render Filter's block entity kind: "*" hides every block entity, but only in zones. */
    private static final FilterKind ANY_IN_ZONES = new FilterKind("any_in_zones", false, false, true);

    @Test
    void kindTakingAnyInZonesReadsABareStar() {
        EntryPattern any = EntryPattern.parse(ANY_IN_ZONES, "*");

        assertEquals("*", any.toString());
        assertTrue(any.isZoneOnly());
        assertFalse(any.isExact());
        assertTrue(any.matches("create:water_wheel", EntryPattern.TagCheck.NONE));
        assertTrue(EntryPattern.covers(ANY_IN_ZONES, "*", "create:*", EntryPattern.TagCheck.NONE));
        assertTrue(EntryPattern.covers(ANY_IN_ZONES, "*", "minecraft:chest", EntryPattern.TagCheck.NONE));
        assertFalse(EntryPattern.covers(ANY_IN_ZONES, "create:*", "*", EntryPattern.TagCheck.NONE));
        assertFalse(EntryPattern.parse(ANY_IN_ZONES, "create:*").isZoneOnly());
        assertNull(EntryPattern.parse(ANY_IN_ZONES, "*@create:*"), "still no source part");
    }

    @Test
    void onlyAKindTakingItInZonesReadsABareStar() {
        assertNull(EntryPattern.parse(PLAIN, "*"));
        assertNull(EntryPattern.parse(TestKinds.PARTICLE, "*"));
        assertFalse(EntryPattern.parse(TestKinds.PARTICLE, "*@geore:*").isZoneOnly(), "with a source, \"*\" works everywhere");
    }

    @Test
    void kindWithoutClassNamesReadsDottedNamesAsIds() {
        assertEquals("minecraft:a.b", EntryPattern.parse(PLAIN, "a.b").toString());
        assertNull(EntryPattern.parse(PLAIN, TERRAIN), "upper case isn't an id");
        assertEquals(TERRAIN, EntryPattern.parse(TestKinds.PARTICLE, TERRAIN).toString());
    }

    @Test
    void plainKindMatchesAndCoversByIdAlone() {
        assertTrue(EntryPattern.entryMatches(PLAIN, "create:*", "create:belt", ORES));
        assertFalse(EntryPattern.entryMatches(PLAIN, "create:*", "mekanism:pipe", ORES));
        assertTrue(EntryPattern.covers(PLAIN, "create:*", "create:belt", ORES));
        assertFalse(EntryPattern.covers(PLAIN, "create:belt", "create:*", ORES));
    }

    @Test
    void keysSplitAtTheirSource() {
        assertEquals("minecraft:block", EntryPattern.idOf("minecraft:block@minecraft:stone"));
        assertEquals("minecraft:stone", EntryPattern.sourceOf("minecraft:block@minecraft:stone"));
        assertEquals("minecraft:smoke", EntryPattern.idOf("minecraft:smoke"));
        assertNull(EntryPattern.sourceOf("minecraft:smoke"));
    }

    @Test
    void everythingFromASourceFillsInItsNamespaceOrKeepsItAsWritten() {
        assertEquals("*@minecraft:stone", EntryPattern.everythingFrom(" stone "));
        assertEquals("*@#c:ores", EntryPattern.everythingFrom("#c:ores"));
        assertEquals("*@Minecraft:Stone", EntryPattern.everythingFrom("Minecraft:Stone"));
    }
}
