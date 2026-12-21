package filtercore.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sections of config/particlefilter.json: each module's own settings. */
class CoreConfigSectionTest {

    /** A module's settings, as a section of the file. */
    static final class Budget implements CoreConfig.SectionValues {
        Integer limit = 10;
        List<String> names = new ArrayList<>();

        @Override
        public void normalize() {
            if (limit == null || limit < 0) limit = 10;
            if (names == null) names = new ArrayList<>();
        }
    }

    /** Saved as its own object, under its id. */
    private CoreConfig.Section<Budget> nested;
    /** Saved at the top level, as the scan's settings are, where 1.3.0 reads them. */
    private CoreConfig.Section<Budget> flat;

    /** Sections stay for the whole game once added, so each test adds its own and takes them out after. */
    @BeforeEach
    void addSections() {
        nested = CoreConfig.section("budget_test", Budget.class, false);
        flat = CoreConfig.section("flat_budget_test", Budget.class, true);
    }

    @AfterEach
    void removeSections() {
        CoreConfig.removeSection(nested);
        CoreConfig.removeSection(flat);
    }

    @Test
    void sectionIsReadFromAndSavedToItsOwnObject() {
        CoreConfig.Data data = CoreConfig.parse("{\"budget_test\": {\"limit\": 4, \"names\": [\"a\"], \"addedLater\": 1}}");

        Budget budget = data.section(nested);
        assertEquals(4, budget.limit);
        assertEquals(List.of("a"), budget.names);
        budget.limit = 5;
        JsonObject saved = JsonParser.parseString(CoreConfig.toJson(data)).getAsJsonObject();

        assertEquals("{\"limit\":5,\"names\":[\"a\"],\"addedLater\":1}", saved.get("budget_test").toString(),
            "the section's own unknown members are kept too");
    }

    @Test
    void sectionAddedAfterLoadingReadsWhatWasKept() {
        // A module may add its section after the file is loaded; until then its object is kept as written.
        CoreConfig.Data data = CoreConfig.parse("{\"late_test\": {\"limit\": 4, \"addedLater\": 1}}");
        assertEquals("{\"limit\":4,\"addedLater\":1}",
            JsonParser.parseString(CoreConfig.toJson(data)).getAsJsonObject().get("late_test").toString());

        CoreConfig.Section<Budget> late = CoreConfig.section("late_test", Budget.class, false);
        try {
            assertEquals(4, data.section(late).limit);
            data.section(late).limit = 7;
            assertEquals("{\"limit\":7,\"names\":[],\"addedLater\":1}",
                JsonParser.parseString(CoreConfig.toJson(data)).getAsJsonObject().get("late_test").toString());
        } finally {
            CoreConfig.removeSection(late);
        }
    }

    @Test
    void sectionMissingFromTheFileGetsItsDefaultsAndIsSaved() {
        CoreConfig.Data data = CoreConfig.parse("{}");

        assertEquals(10, data.section(nested).limit);
        assertTrue(CoreConfig.toJson(data).contains("\"budget_test\""));
    }

    @Test
    void sectionThatCantBeReadGetsItsDefaults() {
        assertEquals(10, CoreConfig.parse("{\"budget_test\": {\"limit\": -3}}").section(nested).limit, "put back in range");
        assertEquals(10, CoreConfig.parse("{\"budget_test\": {\"limit\": \"lots\"}}").section(nested).limit, "wrong type");
        assertEquals(10, CoreConfig.parse("{\"budget_test\": [1, 2]}").section(nested).limit, "not an object");
    }

    @Test
    void flatSectionIsReadFromAndSavedToTheTopLevel() {
        CoreConfig.Data data = CoreConfig.parse("{\"limit\": 3, \"addedLater\": 1}");

        assertEquals(3, data.section(flat).limit);
        data.section(flat).limit = 6;
        JsonObject saved = JsonParser.parseString(CoreConfig.toJson(data)).getAsJsonObject();

        assertEquals("6", saved.get("limit").toString());
        assertEquals("1", saved.get("addedLater").toString());
        assertFalse(saved.has("flat_budget_test"));
    }

    @Test
    void sectionIdNamesOneSection() {
        assertSame(nested, CoreConfig.section("budget_test", Budget.class, false));
        assertThrows(IllegalArgumentException.class, () -> CoreConfig.section("budget_test", Budget.class, true));
        assertThrows(IllegalArgumentException.class, () -> CoreConfig.section("zones", Budget.class, false), "a member of the core's own");
    }

    /** A flat section can't take members the core saves itself. */
    static final class Clash implements CoreConfig.SectionValues {
        List<String> zones;
    }

    @Test
    void flatSectionCantTakeTheCoresMembers() {
        assertThrows(IllegalArgumentException.class, () -> CoreConfig.section("clash_test", Clash.class, true));
    }
}
