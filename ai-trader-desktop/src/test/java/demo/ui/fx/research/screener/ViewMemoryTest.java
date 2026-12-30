package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.port.Subscription;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ViewMemoryTest {
    @Test void aWindowKeepsItsChoiceAndANewOneBeginsWithTheLastOfAny(@TempDir Path folder) {
        ViewMemory memory = new ViewMemory(folder.resolve("views.json"), Runnable::run);
        memory.window("one").put("market", "sp500");
        memory.window("two").put("market", "dax");
        assertEquals(Optional.of("sp500"), memory.window("one").get("market"));
        assertEquals(Optional.of("dax"), memory.window("two").get("market"));
        assertEquals(Optional.of("dax"), memory.window("three").get("market"));

        ViewMemory after = new ViewMemory(folder.resolve("views.json"), Runnable::run);
        assertEquals(Optional.of("sp500"), after.window("one").get("market"));
        assertEquals(Optional.of("dax"), after.window("three").get("market"));
    }

    @Test void aWindowFindsItsOwnChoicesAfterARestartAlthoughItsIdIsAnotherOne(@TempDir Path folder) {
        Path file = folder.resolve("views.json");
        ViewMemory memory = new ViewMemory(file, Runnable::run);
        memory.window("sectors-3").keep("row", "ENERGY");
        memory.window("sectors-8").keep("row", "HEALTH");
        memory.window("market_map-9").keep("row", "UTILITIES");

        ViewMemory after = new ViewMemory(file, Runnable::run);
        assertEquals(Optional.of("HEALTH"), after.window("sectors-100001").own("row"), "the window of this kind that was used last");
        assertEquals(Optional.of("ENERGY"), after.window("sectors-100002").own("row"));
        assertEquals(Optional.empty(), after.window("sectors-100003").own("row"), "there were two only");
        assertEquals(Optional.of("UTILITIES"), after.window("market_map-100004:tab").own("row"));

        ViewMemory again = new ViewMemory(file, Runnable::run);
        assertEquals(Optional.of("HEALTH"), again.window("sectors-100001").own("row"), "with the same windows the ids are the same");
        assertEquals(Optional.of("ENERGY"), again.window("sectors-100002").own("row"));
    }

    @Test void theTabsOfAWindowShareTheirChoicesAndHearOfThem() {
        ViewMemory memory = new ViewMemory(null, Runnable::run);
        assertSame(memory.window("overview"), memory.window("overview:sectors"));
        AtomicInteger heard = new AtomicInteger();
        Subscription listening = memory.window("overview:sectors").onChange(heard::incrementAndGet);
        memory.window("overview:map").put("market", "dax");
        memory.window("overview:map").put("market", "dax");
        memory.window("other").put("market", "sp500");
        assertEquals(1, heard.get(), "only another choice, and only in this window");
        listening.close();
        memory.window("overview").put("market", "tecdax");
        assertEquals(1, heard.get());
    }

    @Test void whatAWindowKeepsForItselfIsNoStartForOthers() {
        ViewMemory memory = new ViewMemory(null, Runnable::run);
        memory.window("one").keep("sector", "ENERGY");
        assertEquals(Optional.of("ENERGY"), memory.window("one").own("sector"));
        assertEquals(Optional.empty(), memory.window("two").get("sector"));
        assertEquals(Optional.empty(), memory.window("two").own("sector"));
        memory.window("one").keep("sector", null);
        assertEquals(Optional.empty(), memory.window("one").own("sector"));
    }

    @Test void windowsLongGoneMakeRoom() {
        ViewMemory memory = new ViewMemory(null, Runnable::run);
        memory.window("kept").put("market", "dax");
        for (int i = 0; i < 300; i++) memory.window("window-" + i).put("market", "market-" + i);
        assertEquals(Optional.empty(), memory.window("kept").own("market"));
        assertEquals(Optional.of("market-299"), memory.window("window-299").own("market"));
        assertEquals(Optional.of("market-299"), memory.window("kept").get("market"), "it begins like a new one");
    }
}
