package demo.ui.fx.ui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** What the user has made of a table is there again after a restart. */
class ColumnMemoryTest {
    private final ColumnMemory memory = ColumnMemory.get();

    @AfterEach void forget() {
        memory.install(null);
    }

    @Test void orderWidthsColumnsAndSortingSurviveARestart(@TempDir Path folder) {
        Path file = folder.resolve("table-columns.json");
        memory.install(file);
        assertEquals(ColumnMemory.Layout.NONE, memory.of("news"));
        memory.change("news", layout -> layout.withOrder(List.of("Zeit", "Überschrift")).withWidth("Zeit", 88)
                .withShown("Quelle", false).withShown("Rubrik", true).withSort(List.of(new ColumnMemory.Sort("Zeit", true))));
        memory.flush();

        memory.install(file);
        ColumnMemory.Layout again = memory.of("news");
        assertEquals(List.of("Zeit", "Überschrift"), again.order());
        assertEquals(Map.of("Zeit", 88.0), again.widths());
        assertEquals(Set.of("Quelle"), again.hidden());
        assertEquals(Set.of("Rubrik"), again.shown());
        assertEquals(List.of(new ColumnMemory.Sort("Zeit", true)), again.sort());
        assertEquals(ColumnMemory.Layout.NONE, memory.of("orders"), "every table for itself");
    }

    @Test void aTableAsItCameLeavesNothingInTheFile(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("table-columns.json");
        memory.install(file);
        memory.change("news", layout -> layout.withWidth("Zeit", 88));
        memory.change("news", layout -> layout.withWidth("Zeit", 0));
        memory.flush();
        assertFalse(Files.readString(file).contains("news"));
    }

    @Test void anUnreadableFileMeansTheTablesAsTheyCome(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("table-columns.json");
        Files.writeString(file, "{ broken");
        memory.install(file);
        assertEquals(ColumnMemory.Layout.NONE, memory.of("news"));
    }
}
