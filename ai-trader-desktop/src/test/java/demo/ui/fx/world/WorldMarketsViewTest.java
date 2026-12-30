package demo.ui.fx.world;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.world.WorldMarkets;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.world.LeadIndex;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Colours, wording and the price source of the map mode "Kurse"; no toolkit needed. */
class WorldMarketsViewTest {
    private static final LeadIndex DAX = new LeadIndex("DE", "DAX", "DE0008469008", "");
    private static final LocalDate MONDAY = LocalDate.parse("2026-12-28");

    private static WorldMarkets markets() {
        return WorldMarkets.read(List.of(DAX), (index, sessions) -> Optional.of(new WorldMarkets.Series(index, "PKT", List.of(
                new WorldMarkets.DayClose(LocalDate.parse("2026-12-23"), new BigDecimal("20200")),
                new WorldMarkets.DayClose(MONDAY, new BigDecimal("20402.10"))))), 30, null);
    }

    @Test void gainsAreGreenLossesRedAndStrongerMovesStrongerColours() {
        Color up = WorldTexture.moved(1.5);
        Color down = WorldTexture.moved(-1.5);
        assertTrue(up.getGreen() > up.getRed() && down.getRed() > down.getGreen());
        assertTrue(WorldTexture.moved(0.3).getGreen() < up.getGreen());
        // From the full move on the colour no longer changes, and a standstill is neither green nor red.
        assertEquals(WorldTexture.moved(2.0), WorldTexture.moved(7.0));
        Color flat = WorldTexture.moved(0.01);
        assertTrue(Math.abs(flat.getRed() - flat.getGreen()) < 20);
    }

    @Test void theStatusSaysHowManyIndexesMovedAndOfWhichDay() {
        assertEquals("1 von 33 Leitindizes · Stand Mo. 28.12.", WorldText.markets(markets(), MONDAY, 33, false, false));
        // A Sunday shows the last trading day and names it.
        assertEquals("1 von 33 Leitindizes · Stand Mi. 23.12.",
                WorldText.markets(WorldMarkets.read(List.of(DAX), (index, sessions) -> Optional.of(new WorldMarkets.Series(index, "", List.of(
                        new WorldMarkets.DayClose(LocalDate.parse("2026-12-22"), BigDecimal.TEN),
                        new WorldMarkets.DayClose(LocalDate.parse("2026-12-23"), BigDecimal.TEN)))), 30, null),
                        LocalDate.parse("2026-12-27"), 33, false, false));
        assertEquals("Leitindizes werden geladen", WorldText.markets(WorldMarkets.none(), MONDAY, 33, true, false));
        assertEquals("Keine Kurse der Leitindizes", WorldText.markets(WorldMarkets.none(), MONDAY, 33, false, false));
        assertEquals("Die Kurse reichen nicht bis Di. 01.12.", WorldText.markets(markets(), LocalDate.parse("2026-12-01"), 33, false, false));
        assertEquals("Für die Zukunft gibt es keine Kurse", WorldText.markets(markets(), MONDAY.plusDays(3), 33, false, true));
    }

    @Test void aMoveReadsAsLevelAndChangeWithItsDay() {
        WorldMarkets.Move move = markets().move("DE", MONDAY).orElseThrow();
        assertEquals("DAX  20.402,10  +1,00 %", WorldText.move(move));
        assertEquals("Schluss Mo. 28.12. · Vortag 20.200,00", WorldText.moveNote(move));
        // While the exchange trades, the day's figure is no close.
        assertEquals("Stand Mo. 28.12., Handel läuft · Vortag 20.200,00", WorldText.moveNote(move, WorldText.DayState.RUNNING));
        assertEquals("Stand Mo. 28.12. · Vortag 20.200,00", WorldText.moveNote(move, WorldText.DayState.UNKNOWN));
        assertEquals("-0,45 %", WorldText.percent(-0.449));
    }

    @Test void theShownMomentNamesItsDistanceFromNow() {
        Instant now = Instant.parse("2026-12-28T16:00:00Z");
        ZoneId berlin = ZoneId.of("Europe/Berlin");
        assertEquals("jetzt", WorldText.shown(now, now, berlin, true));
        assertEquals("Di. 22.12. 17:00 · 6 Tage zurück", WorldText.shown(now.minusSeconds(6 * 86_400), now, berlin, false));
        assertEquals("Mo. 28.12. 22:00 · 5 h voraus", WorldText.shown(now.plusSeconds(5 * 3600), now, berlin, false));
    }

    @Test void theSharedHistoryDeliversAnIndexesClosesAndItsAbsenceIsAFailure() {
        Listing listing = new Listing(new ListingId("L"), "I", "XXX", "Index", "PKT", BigDecimal.ONE);
        DailyHistory history = (isin, name, market, sessions) -> {
            assertEquals("index", market.id());
            return isin.equals(DAX.isin()) ? Optional.of(new DailySeries(isin, "I", "DAX", name, "", listing, false, MONDAY.minusDays(40),
                    List.of(new DailyBar(MONDAY, null, null, null, new BigDecimal("20402.10"), null)), Instant.EPOCH)) : Optional.empty();
        };

        Clock clock = Clock.systemUTC();
        WorldMarkets.Series series = new HistoryWorldMarkets(() -> Optional.of(history), clock).closes(DAX, 30).orElseThrow();
        assertEquals(List.of(new WorldMarkets.DayClose(MONDAY, new BigDecimal("20402.10"))), series.closes());
        assertEquals("PKT", series.currency());
        assertTrue(new HistoryWorldMarkets(() -> Optional.of(history), clock).closes(new LeadIndex("FR", "CAC 40", "FR0003500008", ""), 30).isEmpty());
        assertThrows(IllegalStateException.class, () -> new HistoryWorldMarkets(Optional::empty, clock).closes(DAX, 30));
    }

    @Test void anIndexTheBrokerCannotPriceIsAskedForLessAndLessOftenAndKeepsItsStoredCloses() {
        Instant[] now = {Instant.parse("2026-12-29T08:00:00Z")};
        Clock clock = new Clock() {
            @Override public ZoneId getZone() {
                return ZoneId.of("UTC");
            }

            @Override public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override public Instant instant() {
                return now[0];
            }
        };
        int[] asked = {0};
        List<DailySeries> stored = new ArrayList<>();
        DailyHistory history = new DailyHistory() {
            @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
                asked[0]++;
                throw new IllegalStateException("Suchtreffer vorhanden, aber keine Instrumentdetails verfügbar.");
            }

            @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
                return stored.stream().findFirst();
            }
        };
        HistoryWorldMarkets markets = new HistoryWorldMarkets(() -> Optional.of(history), clock);
        for (int read = 0; read < 5; read++) assertThrows(IllegalStateException.class, () -> markets.closes(DAX, 30));
        assertEquals(1, asked[0], "asked once, not with every read");
        now[0] = now[0].plusSeconds(5 * 60);
        assertThrows(IllegalStateException.class, () -> markets.closes(DAX, 30));
        assertEquals(2, asked[0], "asked again after a few minutes");
        now[0] = now[0].plusSeconds(5 * 60);
        assertThrows(IllegalStateException.class, () -> markets.closes(DAX, 30));
        assertEquals(2, asked[0], "then after a longer while");
        // What was read on another day is shown all the same.
        Listing listing = new Listing(new ListingId("L"), "I", "XXX", "Index", "PKT", BigDecimal.ONE);
        stored.add(new DailySeries(DAX.isin(), "I", "DAX", DAX.name(), "", listing, false, MONDAY.minusDays(40),
                List.of(new DailyBar(MONDAY, null, null, null, new BigDecimal("20402.10"), null)), Instant.EPOCH));
        assertEquals(1, markets.closes(DAX, 30).orElseThrow().closes().size());
        assertEquals(2, asked[0]);
    }
}
