package filtercore.scan;

import filtercore.api.FilterKind;
import filtercore.config.CoreConfig;
import filtercore.config.Zone;
import filtercore.world.WorldKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Entries changing mode (Freeze to Hide, say): moving from one kind's lists to another's, everywhere and in a zone. */
class ModeMoveTest {

    private static final FilterKind FREEZE = new FilterKind("test_freeze", false, false), HIDE = new FilterKind("test_hide", false, false);

    @TempDir
    Path dir;

    private Zone zone;

    @BeforeEach
    void startEmpty() {
        CoreConfig.load(dir.resolve("filtercore.json"));
        WorldKey.set("World", "minecraft:overworld");
        zone = CoreConfig.createZone(0, 0, 0, 4, 4, 4);
    }

    @AfterEach
    void leaveTheWorld() {
        WorldKey.set(null, null);
    }

    @Test
    void anEntryStaysSwitchedOnOrOff() {
        CoreConfig.setHiddenEverywhere(FREEZE, "create:belt", true);
        CoreConfig.setHiddenEverywhere(FREEZE, "create:chute", true);
        CoreConfig.setEverywhereOn(FREEZE, "create:chute", false);
        CoreConfig.setHiddenInZone(zone, FREEZE, "create:belt", true);

        Scan.moveEverywhere(FREEZE, "create:belt", HIDE);
        Scan.moveEverywhere(FREEZE, "create:chute", HIDE);
        Scan.moveInZone(zone, FREEZE, "create:belt", HIDE);

        assertEquals(List.of("create:belt"), CoreConfig.hiddenEverywhere(HIDE));
        assertEquals(List.of("create:chute"), CoreConfig.disabledEverywhere(HIDE));
        assertEquals(List.of("create:belt"), zone.on(HIDE));
        assertEquals(List.of(), CoreConfig.hiddenEverywhere(FREEZE));
        assertEquals(List.of(), CoreConfig.disabledEverywhere(FREEZE));
        assertEquals(List.of(), zone.on(FREEZE));
    }

    @Test
    void aSwitchedOffGroupDoesntDropTheEntriesItWouldCover() {
        // Switched on, "create:*" makes "create:belt" needless; switched off it hides nothing, so the belt's rule stays.
        CoreConfig.setHiddenEverywhere(HIDE, "create:belt", true);
        CoreConfig.setHiddenEverywhere(FREEZE, "create:*", true);
        CoreConfig.setEverywhereOn(FREEZE, "create:*", false);
        CoreConfig.setHiddenInZone(zone, HIDE, "create:belt", true);
        CoreConfig.setHiddenInZone(zone, FREEZE, "create:*", true);
        CoreConfig.setZoneEntryOn(zone, FREEZE, "create:*", false);

        Scan.moveEverywhere(FREEZE, "create:*", HIDE);
        Scan.moveInZone(zone, FREEZE, "create:*", HIDE);

        assertEquals(List.of("create:belt"), CoreConfig.hiddenEverywhere(HIDE));
        assertEquals(List.of("create:*"), CoreConfig.disabledEverywhere(HIDE));
        assertEquals(List.of("create:belt"), zone.on(HIDE));
        assertEquals(List.of("create:*"), zone.off(HIDE));
    }
}
