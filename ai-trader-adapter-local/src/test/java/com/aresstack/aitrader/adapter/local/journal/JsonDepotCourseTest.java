package com.aresstack.aitrader.adapter.local.journal;

import com.aresstack.aitrader.application.depot.DepotCourse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonDepotCourseTest {
    @TempDir Path folder;

    @Test void theDaysOfEachDepotAndTheIndexAreThereAfterARestart() {
        Path file = folder.resolve("verlauf.json");
        List<DepotCourse.Day> days = List.of(new DepotCourse.Day(LocalDate.of(2026, 3, 2), 1000, null, "a"), new DepotCourse.Day(LocalDate.of(2026, 3, 3), 1012.5, 12.5, "a"));
        JsonDepotCourse first = new JsonDepotCourse(file);
        assertEquals("", first.index());
        first.save("DEMO-1", days);
        first.index("DEMO00000000");
        JsonDepotCourse again = new JsonDepotCourse(file);
        assertEquals(days, again.days("DEMO-1"));
        assertEquals(List.of(), again.days("DEMO-2"));
        assertEquals("DEMO00000000", again.index());
    }
}
