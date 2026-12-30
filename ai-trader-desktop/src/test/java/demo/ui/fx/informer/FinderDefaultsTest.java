package demo.ui.fx.informer;

import com.aresstack.aitrader.domain.finder.FinderKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FinderDefaultsTest {
    @Test void storesCriteriaPerFinderAndTypeAndReloadsThem(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("finder-defaults.json");
        FinderDefaults defaults = FinderDefaults.get();
        defaults.install(file);
        try {
            assertTrue(defaults.defaults(FinderKind.WARRANTS, "").isEmpty());
            defaults.save(FinderKind.WARRANTS, "", Map.of("ID_GROUP_ISSUER", "54283", "GEARING_VALUE", " 10 ", "EMPTY", ""), "Musterbank · Hebel ab 10");
            defaults.save(FinderKind.CERTIFICATES, "HEBEL", Map.of("PRESELECTION", "BULL"), "");
            assertEquals("54283", defaults.defaults(FinderKind.WARRANTS, "").get("ID_GROUP_ISSUER"));
            assertEquals("10", defaults.defaults(FinderKind.WARRANTS, "").get("GEARING_VALUE"), "values are trimmed");
            assertFalse(defaults.defaults(FinderKind.WARRANTS, "").containsKey("EMPTY"), "blank values are not stored");
            assertTrue(defaults.defaults(FinderKind.CERTIFICATES, "DISCOUNT").isEmpty(), "defaults are per product type");
            assertEquals("Zertifikate · Hebel", FinderDefaults.describe("CERTIFICATES/HEBEL"));
            assertEquals("Optionsscheine", FinderDefaults.describe("WARRANTS/"));
            assertTrue(Files.readString(file).contains("\"WARRANTS/\""));
            assertEquals(defaults.all(), FinderDefaults.load(file), "round trip");
            defaults.install(file);
            assertEquals("Optionsscheine: Musterbank · Hebel ab 10", defaults.line("WARRANTS/"), "in words, also after a restart");
            assertEquals("Zertifikate · Hebel: 1 Kriterium", defaults.line("CERTIFICATES/HEBEL"), "kept by an earlier version, without words");
            defaults.clear(FinderKind.WARRANTS, "");
            assertTrue(defaults.defaults(FinderKind.WARRANTS, "").isEmpty());
            assertEquals(1, FinderDefaults.load(file).size());
            Files.writeString(file, "broken");
            assertTrue(FinderDefaults.load(file).isEmpty(), "a damaged file means no defaults, not a crash");
        } finally {
            defaults.clearAll();
            defaults.install(directory.resolve("unused.json"));
        }
    }
}
