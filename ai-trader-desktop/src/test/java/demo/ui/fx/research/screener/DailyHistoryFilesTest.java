package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Stored daily bars survive a restart unchanged; invented security and prices. */
class DailyHistoryFilesTest {
    private static final Listing LISTING = new Listing(new ListingId("i-a@NYSE"), "i-a", "NYSE", "New York", "USD", new BigDecimal("1"));

    private static DailySeries series(List<DailyBar> bars) {
        return new DailySeries("US0000000A11", "i-a", "AAAT", "Älphatest & Söhne", "A0TEST", LISTING, true, LocalDate.of(2021, 1, 2), bars,
                Instant.parse("2031-03-10T21:30:00Z"));
    }

    private static DailyBar bar(String day, String open, String high, String low, String close, String volume) {
        return new DailyBar(LocalDate.parse(day), new BigDecimal(open), new BigDecimal(high), new BigDecimal(low), new BigDecimal(close),
                volume == null ? null : new BigDecimal(volume));
    }

    @Test void aSeriesSurvivesARestartUnchanged(@TempDir Path home) {
        DailySeries series = series(List.of(bar("2031-03-07", "10.1", "10.9", "9.95", "10.5", "1234567"),
                bar("2031-03-10", "10.50", "10.6", "10.0", "10.2", null)));
        new DailyHistoryFiles(home).save(HomeMarket.US.id(), series);
        DailyHistoryFiles restarted = new DailyHistoryFiles(home);
        assertEquals(series, restarted.load("us", "us0000000a11").orElseThrow());
        assertTrue(restarted.load("de", "US0000000A11").isEmpty(), "each market keeps its own series");
        assertTrue(restarted.load("us", "../../etc/passwd").isEmpty());
    }

    @Test void theNewestBarsAreReadWithoutTheOthers(@TempDir Path home) throws Exception {
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < 2_600; i++) {
            String price = String.valueOf(100 + i % 37) + "." + (10 + i % 80);
            bars.add(bar(LocalDate.of(2021, 1, 4).plusDays(i).toString(), price, price, price, price, String.valueOf(1_000_000 + i * 317L)));
        }
        DailyHistoryFiles store = new DailyHistoryFiles(home);
        store.save("us", series(bars));
        DailySeries head = store.load("us", "US0000000A11", 1).orElseThrow();
        assertEquals(List.of(bars.get(2_599)), head.bars());
        assertEquals(LocalDate.of(2021, 1, 2), head.since());
        assertEquals(bars.subList(2_300, 2_600), store.load("us", "US0000000A11", 300).orElseThrow().bars());
        assertEquals(bars, store.load("us", "US0000000A11").orElseThrow().bars());
        assertTrue(Files.size(home.resolve("us/US0000000A11.bars.gz")) < 60_000, "ten years stay small");

        // A damaged file counts as missing, so the series is read again.
        Files.write(home.resolve("us/US0000000A11.bars.gz"), new byte[] {1, 2, 3});
        assertTrue(store.load("us", "US0000000A11").isEmpty());
    }

    @Test void filesOfTheFirstFormatAreReadAndReplaced(@TempDir Path home) throws Exception {
        Files.createDirectories(home.resolve("us"));
        Path old = home.resolve("us/US0000000A11.json");
        Files.writeString(old, """
                {"version":1,"isin":"US0000000A11","instrumentId":"i-a","symbol":"AAAT","name":"Älphatest & Söhne","wkn":"A0TEST","home":true,
                "since":"2021-01-02","checkedAt":"2031-03-10T21:30:00Z",
                "listing":{"id":"i-a@NYSE","exchangeId":"NYSE","venue":"New York","currency":"USD","priceFactor":"1"},
                "bars":[["2031-03-07","10.1","10.9","9.95","10.5","1234567"],["2031-03-10","10.5","10.6","10.0","10.2",null]]}""");
        DailyHistoryFiles store = new DailyHistoryFiles(home);
        DailySeries series = store.load("us", "US0000000A11").orElseThrow();
        assertEquals(series(List.of(bar("2031-03-07", "10.1", "10.9", "9.95", "10.5", "1234567"),
                bar("2031-03-10", "10.5", "10.6", "10.0", "10.2", null))), series);
        assertEquals(1, store.load("us", "US0000000A11", 1).orElseThrow().bars().size());
        store.save("us", series);
        assertFalse(Files.exists(old));
        assertEquals(series, store.load("us", "US0000000A11").orElseThrow());
    }
}
