package filtercore.config;

import filtercore.TestKinds;
import filtercore.api.FilterKind;
import filtercore.api.EntryPattern;
import filtercore.filter.KindRules;
import filtercore.world.WorldKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Loading config/filtercore.json (and, on the first start, particlefilter.json) from disk. Each test gets its own empty folder. */
class PfConfigFileTest {

    private static final FilterKind PARTICLES = TestKinds.PARTICLE;
    private static final PfConfig.Replacer REAL_REPLACER = PfConfig.replacer;

    @TempDir
    Path dir;

    /** Listeners and the tag source a test installed, taken out again after it. */
    private final List<Runnable> cleanUp = new ArrayList<>();

    @AfterEach
    void leaveTheWorld() {
        cleanUp.forEach(Runnable::run);
        PfConfig.replacer = REAL_REPLACER;
        PfConfig.clock = System::nanoTime;
        PfConfig.setTagSource(() -> EntryPattern.TagCheck.NONE);
        WorldKey.set(null, null, null);
    }

    @Test
    void rulesListenersRunOnLoadAndOnEveryRuleChangeButNotForOtherSettings() throws IOException {
        int[] calls = {0};
        cleanUp.add(PfConfig.onRulesChanged(() -> calls[0]++));

        PfConfig.load(dir.resolve("particlefilter.json"));
        assertEquals(1, calls[0], "load");
        PfConfig.setHiddenEverywhere(TestKinds.PARTICLE, "minecraft:smoke", true);
        PfConfig.setMode(FilterMode.ZONES);
        assertEquals(3, calls[0], "rule and mode changes");
        PfConfig.setWindow(new PfConfig.Window(9, 0, 500, 250));
        PfConfig.setWalkInMenu(true);
        assertEquals(3, calls[0], "settings that aren't rules");
    }

    @Test
    void compiledRulesFollowTheConfigOnceListening() throws IOException {
        cleanUp.add(PfConfig.onRulesChanged(KindRules::rebuildAll));
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"hiddenParticles\": [\"minecraft:smoke\"]}");

        PfConfig.load(file);
        assertTrue(KindRules.of(TestKinds.PARTICLE).hides("minecraft:smoke", "minecraft:smoke", 0, 0, 0));
        PfConfig.setMode(FilterMode.ZONES);
        assertFalse(KindRules.of(TestKinds.PARTICLE).hides("minecraft:smoke", "minecraft:smoke", 0, 0, 0), "Everywhere paused");
        PfConfig.setMode(FilterMode.ALL);
        PfConfig.setHiddenEverywhere(TestKinds.PARTICLE, "minecraft:smoke", false);
        assertFalse(KindRules.of(TestKinds.PARTICLE).hides("minecraft:smoke", "minecraft:smoke", 0, 0, 0), "deleted");
    }

    @Test
    void hidingATagDropsTheEntriesItCoversByTheInstalledTags() throws IOException {
        PfConfig.setTagSource(() -> (block, tag) -> block.equals("minecraft:iron_ore") && tag.equals("c:ores"));
        PfConfig.load(dir.resolve("particlefilter.json"));
        PfConfig.setHiddenEverywhere(TestKinds.PARTICLE, "*@minecraft:iron_ore", true);
        PfConfig.setHiddenEverywhere(TestKinds.PARTICLE, "*@minecraft:stone", true);

        PfConfig.setHiddenEverywhere(TestKinds.PARTICLE, "*@#c:ores", true);

        assertEquals(List.of("*@minecraft:stone", "*@#c:ores"), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
    }

    private List<Path> files() throws IOException {
        return files(dir);
    }

    /** The entries of [folder], sorted; closes the directory stream. */
    private static List<Path> files(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.sorted().toList();
        }
    }

    @Test
    void missingFileIsCreatedWithDefaults() throws IOException {
        Path file = dir.resolve("particlefilter.json");

        PfConfig.load(file);

        assertEquals(List.of(file), files());
        assertEquals(List.of(), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
    }

    @Test
    void goodFileIsLoadedWithoutABackup() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"hiddenParticles\": [\"minecraft:smoke\"]}");

        PfConfig.load(file);

        assertEquals(List.of("minecraft:smoke"), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
        assertEquals(List.of(file), files());
    }

    @Test
    void trailingCommaLoadsAndIsSavedWithoutTheNull() throws IOException {
        // Used to crash the game on every launch: load() saved the null back, then compiling the rules threw.
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"hiddenParticles\": [\"minecraft:smoke\",], \"zones\": [null]}");

        PfConfig.load(file);

        assertEquals(List.of("minecraft:smoke"), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
        assertEquals(List.of(file), files()); // read fine, so no broken-file copy
        assertFalse(Files.readString(file).contains("null"));
        PfConfig.load(file);
        assertEquals(List.of("minecraft:smoke"), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
    }

    @Test
    void blockHiddenByABroaderEverywhereRuleIsFoundWhateverTheActiveRules() throws IOException {
        // Toggle block asks this; with Active rules on Zones only, the compiled rules hold no everywhere rules.
        EntryPattern.TagCheck ores = (block, tag) -> tag.equals("c:ores") && block.equals("minecraft:iron_ore");
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"hiddenParticles\": [\"*@#c:ores\"], \"disabledParticles\": [\"*@minecraft:*\"], \"mode\": \"ZONES\"}");

        PfConfig.load(file);

        assertEquals("*@#c:ores", PfConfig.everywhereRuleCovering(TestKinds.PARTICLE, "*@minecraft:iron_ore", ores));
        assertNull(PfConfig.everywhereRuleCovering(TestKinds.PARTICLE, "*@minecraft:stone", ores), "switched-off rules don't count");
        assertNull(PfConfig.everywhereRuleCovering(TestKinds.PARTICLE, "*@#c:ores", ores), "an entry doesn't cover itself");
    }

    @Test
    void unknownMembersSurviveALoadAndASave() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"addedLater\": {\"a\": 1}, \"zones\": [{\"id\": \"z\", \"locked\": true}]}");
        PfConfig.load(file);

        PfConfig.setMode(FilterMode.ZONES);
        PfConfig.zoneById("z").name = "Renamed";
        PfConfig.changed();

        String saved = Files.readString(file);
        assertTrue(saved.contains("\"addedLater\": {"), saved);
        assertTrue(saved.contains("\"locked\": true"), saved);
        assertTrue(saved.contains("\"name\": \"Renamed\""), saved);
        assertTrue(saved.contains("\"mode\": \"ZONES\""), saved);
    }

    @Test
    void zoneEditedByHandIsToldBeforeTheRulesAndSaved() throws IOException {
        // The zone editor tells the scan to stop fitting a zone the player sized by hand.
        Path file = dir.resolve("particlefilter.json");
        PfConfig.load(file);
        WorldKey.set("World", "minecraft:overworld", null);
        Zone zone = PfConfig.createZone(0, 0, 0, 4, 4, 4);
        List<String> calls = new ArrayList<>();
        cleanUp.add(PfConfig.onZoneEditedByHand(z -> calls.add("edited " + z.name)));
        cleanUp.add(PfConfig.onRulesChanged(() -> calls.add("rules")));

        zone.width = 7;
        PfConfig.zoneEditedByHand(zone);

        assertEquals(List.of("edited " + zone.name, "rules"), calls);
        assertTrue(Files.readString(file).contains("\"width\": 7"));
    }

    @Test
    void unsavedChangeIsWrittenByFlushNotBefore() throws IOException {
        // Typing a zone name or dragging a slider applies at once but writes the file once, when the screen closes.
        Path file = dir.resolve("particlefilter.json");
        PfConfig.load(file);

        PfConfig.unsaved(() -> PfConfig.setWindow(new PfConfig.Window(9, 0, 500, 250)));
        assertEquals(9, PfConfig.window().x());
        assertFalse(Files.readString(file).contains("\"x\": 9"), "written before the flush");

        PfConfig.flush();
        assertTrue(Files.readString(file).contains("\"x\": 9"), "the flush didn't write it");
    }

    /** A replacer that fails as a file held open on Windows does, [failures] times in a row, then works. */
    private static PfConfig.Replacer lockedFor(int failures, int[] calls) {
        return (temp, target) -> {
            if (++calls[0] <= failures) throw new AccessDeniedException(target.toString());
            REAL_REPLACER.replace(temp, target);
        };
    }

    @Test
    void aSaveWaitsOutAFileHeldOpenForAMoment() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        PfConfig.load(file);
        int[] calls = {0};
        PfConfig.replacer = lockedFor(PfConfig.REPLACE_ATTEMPTS - 1, calls);

        PfConfig.setHiddenEverywhere(PARTICLES, "minecraft:smoke", true);

        assertTrue(Files.readString(file).contains("minecraft:smoke"), "not saved");
        assertEquals(PfConfig.REPLACE_ATTEMPTS, calls[0], "attempts");
        assertFalse(PfConfig.isSaveFailing());
    }

    @Test
    void aSaveThatKeepsFailingIsTriedAgainLaterAndToldOnce() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        PfConfig.load(file);
        long[] now = {0};
        PfConfig.clock = () -> now[0];
        int[] told = {0};
        cleanUp.add(PfConfig.onSaveFailed(() -> told[0]++));
        int[] calls = {0};
        PfConfig.replacer = lockedFor(Integer.MAX_VALUE, calls);

        PfConfig.setHiddenEverywhere(PARTICLES, "minecraft:smoke", true);
        PfConfig.setHiddenEverywhere(PARTICLES, "minecraft:flame", true);
        assertTrue(PfConfig.isSaveFailing());
        assertEquals(1, told[0], "told once, not for every failed save");
        assertFalse(Files.readString(file).contains("minecraft:smoke"), "the file changed");
        assertTrue(PfConfig.hiddenEverywhere(PARTICLES).contains("minecraft:smoke"), "the change still applies");

        PfConfig.replacer = REAL_REPLACER;
        PfConfig.flush();
        assertFalse(Files.readString(file).contains("minecraft:smoke"), "retried before the wait was over");
        now[0] += PfConfig.RETRY_NANOS;
        PfConfig.flush();
        assertTrue(Files.readString(file).contains("minecraft:smoke") && Files.readString(file).contains("minecraft:flame"), "not saved once it worked again");
        assertFalse(PfConfig.isSaveFailing());

        PfConfig.replacer = lockedFor(Integer.MAX_VALUE, calls);
        PfConfig.setHiddenEverywhere(PARTICLES, "minecraft:heart", true);
        assertEquals(2, told[0], "not told when it failed again after working");
    }

    @Test
    void zonesMoveFromAWorldsOldKeyToItsNewOne() throws IOException {
        // Singleplayer zones used to be keyed by the world's name; they move to its save folder's name.
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, """
            {"zones": [{"id": "a", "world": "My World"}, {"id": "b", "world": "play.example.net"}, {"id": "c", "world": "My World"}]}
            """);
        PfConfig.load(file);

        assertEquals(2, PfConfig.moveZones("My World", "My World (1)"));

        assertEquals(List.of("My World (1)", "play.example.net", "My World (1)"), PfConfig.zones().stream().map(z -> z.world).toList());
        assertTrue(Files.readString(file).contains("My World (1)"), "not saved");
        assertEquals(0, PfConfig.moveZones("My World", "My World (1)"));
    }

    @Test
    void joiningASaveWithAnOldKeyMovesItsZones() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"zones\": [{\"id\": \"a\", \"world\": \"My World\"}]}");
        PfConfig.load(file);

        PfConfig.onWorldChange(WorldKey.set("My World (1)", "minecraft:overworld", "My World"));

        assertEquals(List.of("My World (1)"), PfConfig.zones().stream().map(z -> z.world).toList());
    }

    @Test
    void zonesHereAreThoseOfTheCurrentWorldAndDimension() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, """
            {"zones": [
              {"id": "a", "world": "w", "dimension": "minecraft:overworld"},
              {"id": "b", "world": "w", "dimension": "minecraft:the_nether"},
              {"id": "c", "world": "other", "dimension": "minecraft:overworld"}
            ]}
            """);
        PfConfig.load(file);

        assertEquals(List.of(), PfConfig.zonesHere(), "outside a world");
        WorldKey.set("w", "minecraft:overworld", null);
        assertEquals(List.of("a"), PfConfig.zonesHere().stream().map(z -> z.id).toList());
        WorldKey.set("w", "minecraft:the_nether", null);
        assertEquals(List.of("b"), PfConfig.zonesHere().stream().map(z -> z.id).toList());
    }

    @Test
    void newZonesTakeTheCurrentWorldAndTheNextFreeName() throws IOException {
        PfConfig.load(dir.resolve("particlefilter.json"));

        assertNull(PfConfig.createZone(0, 0, 0, 3, 3, 3), "outside a world");
        WorldKey.set("w", "minecraft:the_end", null);
        Zone first = PfConfig.createZone(0, 0, 0, 3, 3, 3);
        Zone second = PfConfig.createZone(10, 0, 0, 3, 3, 3);

        assertEquals("w", first.world);
        assertEquals("minecraft:the_end", first.dimension);
        assertEquals(List.of("Zone 1", "Zone 2"), List.of(first.name, second.name));
        assertEquals(List.of(first, second), PfConfig.zonesHere());
    }

    @Test
    void saveLeavesAnUnrelatedTmpFileAloneAndCleansUpItsOwn() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"hiddenParticles\": [\"minecraft:smoke\"]}");
        Path unrelated = dir.resolve("particlefilter.json.tmp");
        Files.writeString(unrelated, "not ours");

        PfConfig.load(file); // saves the normalized file

        assertEquals("not ours", Files.readString(unrelated));
        assertEquals(List.of(file, unrelated), files(), "the generated temporary file should be gone");
        assertTrue(Files.readString(file).contains("minecraft:smoke"));
    }

    @Test
    void brokenFileIsKeptBeforeDefaultsAreSaved() throws IOException {
        // A typo from editing the file by hand: the missing ] makes it unreadable.
        Path file = dir.resolve("particlefilter.json");
        String broken = "{\"hiddenParticles\": [\"minecraft:smoke\", \"minecraft:flame\"}";
        Files.writeString(file, broken);

        PfConfig.load(file);

        assertEquals(List.of(), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
        List<Path> backups = files().stream().filter(p -> !p.equals(file)).toList();
        assertEquals(1, backups.size(), "expected one copy of the broken file next to it, found " + files());
        assertEquals(broken, Files.readString(backups.get(0)));
    }

    // ---- symlinks ----

    private static void link(Path link, Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | IOException e) {
            assumeTrue(false, "symbolic links not available: " + e);
        }
    }

    @Test
    void saveWritesThroughASymlinkChainAndLeavesTheLinksAlone() throws IOException {
        Path realDir = Files.createDirectory(dir.resolve("real"));
        Path linkDir = Files.createDirectory(dir.resolve("links"));
        Path real = realDir.resolve("settings.json");
        Files.writeString(real, "{\"hiddenParticles\": [\"minecraft:smoke\"]}");
        Path inner = linkDir.resolve("inner.json");
        Path outer = linkDir.resolve("particlefilter.json");
        link(inner, real);
        link(outer, inner.getFileName()); // relative link to another link

        PfConfig.load(outer);
        PfConfig.setWindow(new PfConfig.Window(11, 0, 500, 250));

        assertTrue(Files.isSymbolicLink(outer));
        assertTrue(Files.isSymbolicLink(inner));
        assertEquals(inner.getFileName(), Files.readSymbolicLink(outer));
        assertEquals(real, Files.readSymbolicLink(inner));
        String saved = Files.readString(real);
        assertTrue(saved.contains("minecraft:smoke") && saved.contains("11"), saved);
        assertEquals(List.of(real), files(realDir), "no temporary file should be left beside the target");
        assertEquals(List.of(inner, outer), files(linkDir));
    }

    @Test
    void danglingSymlinkIsNotFollowedOrReplaced() throws IOException {
        Path missing = dir.resolve("missing.json");
        Path file = dir.resolve("particlefilter.json");
        link(file, missing);

        PfConfig.load(file);

        assertTrue(Files.isSymbolicLink(file));
        assertEquals(missing, Files.readSymbolicLink(file));
        assertTrue(Files.notExists(missing), "the link's target should not be created");
        assertEquals(List.of(file), files());
    }

    // ---- files that can't be written or recovered (POSIX permissions; skipped when running as root) ----

    private static void setPermissions(Path path, String perms) throws IOException {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(perms));
        } catch (UnsupportedOperationException e) {
            assumeTrue(false, "POSIX permissions not available");
        }
    }

    @Test
    void readOnlyFileIsNotReplacedEvenInAWritableFolder() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        String original = "{\"hiddenParticles\": [\"minecraft:smoke\"]}";
        Files.writeString(file, original);
        setPermissions(file, "r--r--r--");
        assumeTrue(!Files.isWritable(file), "files are writable regardless of permissions (root?)");

        PfConfig.load(file);

        assertEquals(List.of("minecraft:smoke"), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
        assertEquals(original, Files.readString(file));
        assertEquals(List.of(file), files());
    }

    @Test
    void saveKeepsTheExistingFilesPermissions() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"hiddenParticles\": [\"minecraft:smoke\"]}");
        setPermissions(file, "rw-rw-r--");

        PfConfig.load(file);
        PfConfig.setWindow(new PfConfig.Window(14, 0, 500, 250));

        assertEquals(PosixFilePermissions.fromString("rw-rw-r--"), Files.getPosixFilePermissions(file));
        assertTrue(Files.readString(file).contains("14"));
        assertEquals(List.of(file), files());
    }

    @Test
    void emptyAclIsRefusedRatherThanAppliedOrReplacedWithDefaults() {
        Path file = dir.resolve("particlefilter.json");
        IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> PfConfig.applicableAcl(file, List.of()));
        assertTrue(e.getMessage().contains("empty"));
    }

    @Test
    void saveOnAVolumeWithoutAclSupportStillKeepsPermissions() throws IOException {
        // Regression guard for the FileStore check: on a POSIX volume the ACL path must be skipped, not fail the save.
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{}");
        assumeTrue(!Files.getFileStore(file).supportsFileAttributeView(java.nio.file.attribute.AclFileAttributeView.class),
                "volume has ACL support");
        setPermissions(file, "rw-r-----");

        PfConfig.load(file);
        PfConfig.setWindow(new PfConfig.Window(15, 0, 500, 250));

        assertEquals(PosixFilePermissions.fromString("rw-r-----"), Files.getPosixFilePermissions(file));
        assertTrue(Files.readString(file).contains("15"));
    }

    @Test
    void newFileIsStillCreatedPrivately() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        assumeTrue(Files.getFileAttributeView(dir, java.nio.file.attribute.PosixFileAttributeView.class) != null,
                "POSIX permissions not available");

        PfConfig.load(file);

        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file));
    }

    @Test
    void unreadableAndUnbackedUpFileIsNeverOverwrittenUntilTheNextLoad() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        String broken = "{\"hiddenParticles\": [\"minecraft:smoke\"";
        Files.writeString(file, broken);
        // The file can be read but nothing can be created next to it, so the backup fails.
        setPermissions(dir, "r-xr-xr-x");
        try {
            assumeTrue(!Files.isWritable(dir), "folders are writable regardless of permissions (root?)");

            PfConfig.load(file);
            assertEquals(List.of(), PfConfig.hiddenEverywhere(TestKinds.PARTICLE), "defaults are used in memory");

            setPermissions(dir, "rwxr-xr-x"); // writing would work now, but the loaded config must not be saved
            PfConfig.setWindow(new PfConfig.Window(12, 0, 500, 250));
            PfConfig.setHiddenEverywhere(TestKinds.PARTICLE, "minecraft:flame", true);
            assertEquals(12, PfConfig.window().x());
            assertEquals(broken, Files.readString(file));
            assertEquals(List.of(file), files());

            // Loading again once the file is fixed saves normally.
            Files.writeString(file, "{}");
            PfConfig.load(file);
            PfConfig.setWindow(new PfConfig.Window(13, 0, 500, 250));
            assertTrue(Files.readString(file).contains("13"));
        } finally {
            setPermissions(dir, "rwxr-xr-x");
        }
    }

    // ---- hiding groups ----

    @Test
    void hidingAGroupDropsTheEntriesItCovers() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, """
            {"hiddenParticles": ["geore:sparkle", "minecraft:smoke", "minecraft:block@geore:ruby_ore"],
             "disabledParticles": ["geore:glint"]}
            """);
        PfConfig.load(file);

        PfConfig.setHiddenEverywhere(TestKinds.PARTICLE, "geore:*", true);
        PfConfig.setHiddenEverywhere(TestKinds.PARTICLE, "*@geore:*", true);

        assertEquals(List.of("minecraft:smoke", "geore:*", "*@geore:*"), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
        assertEquals(List.of(), PfConfig.disabledEverywhere(TestKinds.PARTICLE));
    }

    @Test
    void hidingASwitchedOffEntrySwitchesItBackOn() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"disabledParticles\": [\"geore:*\"]}");
        PfConfig.load(file);

        PfConfig.setHiddenEverywhere(TestKinds.PARTICLE, "geore:*", true);

        assertEquals(List.of("geore:*"), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
        assertEquals(List.of(), PfConfig.disabledEverywhere(TestKinds.PARTICLE));
    }

    @Test
    void showingAGroupDeletesWhatItOwns() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"hiddenParticles\": [\"geore:*\", \"minecraft:smoke\"], \"disabledParticles\": [\"geore:glint\"]}");
        PfConfig.load(file);

        PfConfig.showEverywhere(TestKinds.PARTICLE, e -> e.startsWith("geore:"));

        assertEquals(List.of("minecraft:smoke"), PfConfig.hiddenEverywhere(TestKinds.PARTICLE));
        assertEquals(List.of(), PfConfig.disabledEverywhere(TestKinds.PARTICLE));
    }

    // ---- kinds ----

    private static final FilterKind PLAIN = new FilterKind("plain", false, false);

    @Test
    void eachKindIsHiddenAndShownOnItsOwn() throws IOException {
        Path file = dir.resolve("particlefilter.json");
        Files.writeString(file, "{\"hiddenParticles\": [\"create:belt\"]}");
        PfConfig.load(file);
        WorldKey.set("World", "minecraft:overworld", null);
        Zone zone = PfConfig.createZone(0, 0, 0, 4, 4, 4);
        PfConfig.setHiddenInZone(zone, PARTICLES, "create:belt", true);

        PfConfig.setHiddenEverywhere(PLAIN, "create:belt", true);
        PfConfig.setHiddenEverywhere(PLAIN, "create:*", true);
        PfConfig.setHiddenInZone(zone, PLAIN, "create:belt", true);
        PfConfig.setHiddenInZone(zone, PLAIN, "create:*", true);
        PfConfig.setZoneEntryOn(zone, PLAIN, "create:*", false);

        assertEquals(List.of("create:*"), PfConfig.hiddenEverywhere(PLAIN), "the group drops what it covers in its kind");
        assertEquals(List.of("create:belt"), PfConfig.hiddenEverywhere(PARTICLES), "but not in another kind");
        assertTrue(PfConfig.isHiddenInZone(zone, PARTICLES, "create:belt"));
        assertEquals(List.of("create:*"), zone.off(PLAIN));
        assertEquals(List.of(), zone.on(PLAIN));

        PfConfig.load(file);
        Zone read = PfConfig.zones().get(0);
        assertEquals(List.of("create:*"), PfConfig.hiddenEverywhere(PLAIN), "read back");
        assertEquals(List.of("create:*"), read.off(PLAIN));
        assertEquals(List.of("create:belt"), read.on(PARTICLES));

        PfConfig.showEverywhere(PLAIN, e -> true);
        PfConfig.showInZone(read, PLAIN, e -> true);
        assertEquals(List.of(), PfConfig.hiddenEverywhere(PLAIN));
        assertEquals(List.of("create:belt"), PfConfig.hiddenEverywhere(PARTICLES));
        assertFalse(Files.readString(file).contains("plain"), "nothing left of the kind is saved");
    }

    // ---- Filter Core's own file, read from Particle Filter's on the first start ----

    /** Particle Filter 1.3.0's file, before the core had one of its own. */
    private static final String PARTICLE_FILTER_JSON = """
        {"hiddenParticles": ["minecraft:smoke"], "zones": [{"id": "a", "name": "Furnaces", "world": "w",
          "dimension": "minecraft:overworld", "x": 1, "y": 2, "z": 3, "width": 4, "height": 5, "length": 6,
          "particles": ["minecraft:flame"]}], "mode": "ZONES", "window": {"x": 10, "y": 20, "width": 500, "height": 250},
          "scanSeconds": 7}""";

    @Test
    void theFirstStartReadsParticleFilterJsonAndLeavesItAsItWas() throws IOException {
        Path old = dir.resolve("particlefilter.json");
        Path core = dir.resolve("filtercore.json");
        Files.writeString(old, PARTICLE_FILTER_JSON);

        PfConfig.load(core, old);

        assertEquals(List.of("minecraft:smoke"), PfConfig.hiddenEverywhere(PARTICLES));
        assertEquals(List.of("Furnaces"), PfConfig.zones().stream().map(z -> z.name).toList());
        assertEquals(List.of("minecraft:flame"), PfConfig.zones().get(0).on(PARTICLES));
        assertEquals(FilterMode.ZONES, PfConfig.mode());
        assertEquals(new PfConfig.Window(10, 20, 500, 250), PfConfig.window());
        assertEquals(PARTICLE_FILTER_JSON, Files.readString(old), "Particle Filter 1.3.0 still reads its own file");
        String saved = Files.readString(core);
        assertTrue(saved.contains("\"minecraft:flame\""), saved);
        assertTrue(saved.contains("\"scanSeconds\": 7"), "a module's settings move along: " + saved);
    }

    @Test
    void changesAfterTheMoveGoToFiltercoreJsonOnly() throws IOException {
        Path old = dir.resolve("particlefilter.json");
        Path core = dir.resolve("filtercore.json");
        Files.writeString(old, PARTICLE_FILTER_JSON);
        PfConfig.load(core, old);

        PfConfig.setHiddenEverywhere(PARTICLES, "minecraft:lava", true);

        assertEquals(PARTICLE_FILTER_JSON, Files.readString(old));
        assertTrue(Files.readString(core).contains("\"minecraft:lava\""));
    }

    @Test
    void onceFiltercoreJsonExistsParticleFilterJsonIsNotRead() throws IOException {
        Path old = dir.resolve("particlefilter.json");
        Path core = dir.resolve("filtercore.json");
        Files.writeString(old, PARTICLE_FILTER_JSON);
        Files.writeString(core, "{\"hiddenParticles\": [\"minecraft:lava\"]}");

        PfConfig.load(core, old);

        assertEquals(List.of("minecraft:lava"), PfConfig.hiddenEverywhere(PARTICLES));
        assertEquals(List.of(), PfConfig.zones());
        assertEquals(PARTICLE_FILTER_JSON, Files.readString(old));
    }

    @Test
    void anUnreadableParticleFilterJsonIsLeftAsItWasAndTheCoreStartsEmpty() throws IOException {
        Path old = dir.resolve("particlefilter.json");
        Path core = dir.resolve("filtercore.json");
        Files.writeString(old, "{\"zones\": [");

        PfConfig.load(core, old);

        assertEquals(List.of(), PfConfig.zones());
        assertEquals("{\"zones\": [", Files.readString(old));
        assertTrue(Files.exists(core), "the core's own file is written, so the next start doesn't read the old one");
    }

    @Test
    void withNeitherFileTheCoreStartsEmptyAndWritesOnlyItsOwn() {
        Path old = dir.resolve("particlefilter.json");
        Path core = dir.resolve("filtercore.json");

        PfConfig.load(core, old);

        assertEquals(List.of(), PfConfig.zones());
        assertTrue(Files.exists(core));
        assertFalse(Files.exists(old));
    }

    @Test
    void zoneOnlyEntryCantBeHiddenEverywhere() {
        PfConfig.load(dir.resolve("filtercore.json"));
        FilterKind anyInZones = new FilterKind("any_in_zones", false, false, true);
        PfConfig.setHiddenEverywhere(anyInZones, "*", true);
        PfConfig.setEverywhereOn(anyInZones, "*", false);

        assertTrue(PfConfig.hiddenEverywhere(anyInZones).isEmpty());
        assertTrue(PfConfig.disabledEverywhere(anyInZones).isEmpty());
        PfConfig.setHiddenEverywhere(anyInZones, "create:*", true);
        assertEquals(List.of("create:*"), PfConfig.hiddenEverywhere(anyInZones));
    }
}
