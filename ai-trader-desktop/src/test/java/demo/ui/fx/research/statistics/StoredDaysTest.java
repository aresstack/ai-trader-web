package demo.ui.fx.research.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.trading.DataQuality;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which days are used for what, and when the broker is asked for an index; all prices invented. */
class StoredDaysTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T07:00:00Z"), ZoneOffset.UTC);
    /** The last day that is over at every market. */
    private static final LocalDate LAST = LocalDate.of(2026, 12, 29);
    private static final HomeMarket EURO = IndexUniverses.defaults().stream().filter(index -> index.code().equals("estoxx50")).findFirst().orElseThrow().market();

    /** Keeps series by market and ISIN and notes what the broker is asked for. */
    private static final class Stored implements DailyHistory {
        final Map<String, DailySeries> kept = new HashMap<>();
        final List<String> asked = new ArrayList<>();

        void keep(HomeMarket market, String isin, boolean home, int days, LocalDate last, String currency) {
            List<DailyBar> bars = new ArrayList<>();
            for (LocalDate day = last; bars.size() < days; day = day.minusDays(1)) {
                if (day.getDayOfWeek().getValue() < 6) bars.add(new DailyBar(day, null, null, null, BigDecimal.valueOf(100), BigDecimal.TEN));
            }
            kept.put(market.id() + isin, new DailySeries(isin, isin, "", "Demo " + isin, "",
                    new Listing(new ListingId("L" + isin), isin, "X", "Demo-Börse", currency, null), home, bars.get(bars.size() - 1).session(), bars, CLOCK.instant()));
        }

        @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
            asked.add(market.id() + " " + isin + " " + name);
            keep(market, isin, false, sessions, LAST, "");
            return stored(isin, market);
        }

        @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
            return Optional.ofNullable(kept.get(market.id() + isin));
        }
    }

    private final Stored history = new Stored();
    private final ResearchServices services = new ResearchServices();

    private StoredDays days() {
        IndexCatalog catalog = new IndexCatalog(CLOCK.instant(), "Test", "", List.of(
                new MarketIndex("EU0009658145", "EURO STOXX 50 Index (Kurs) (EUR)", "", "", 50, null, List.of())));
        services.provide(DailyHistory.class, history);
        services.provide(IndexUniverses.class, new IndexUniverses(() -> catalog, isin -> Optional.empty()));
        return new StoredDays(services, new StoredDividends(services, null), () -> catalog, CLOCK, false);
    }

    @Test void everyMarketHasItsIndexAndTheBrokerIsAskedOnlyForMissingDays() {
        StoredDays days = days();
        PriceHistory index = days.index(HomeMarket.US, 270).orElseThrow();
        assertEquals("S&P 500", index.name());
        assertEquals(LAST, LocalDate.ofEpochDay(index.day(index.size() - 1)));
        assertEquals("DAX", days.index(HomeMarket.GERMANY, 270).orElseThrow().name());
        assertEquals("EURO STOXX 50", days.index(EURO, 270).orElseThrow().name());
        assertEquals(List.of("index US6488151084 S&P 500", "index DE0008469008 DAX", "index EU0009658145 EURO STOXX 50"), history.asked);

        days.index(HomeMarket.US, 270).orElseThrow();
        assertEquals(3, history.asked.size(), "still there");
        // The globe has read a few weeks only, and in the other case nobody has looked for some days.
        history.keep(Subject.INDEXES, "US6488151084", false, 40, LAST, "");
        history.keep(Subject.INDEXES, "DE0008469008", false, 300, LAST.minusDays(5), "");
        days.index(HomeMarket.US, 270).orElseThrow();
        days.index(HomeMarket.GERMANY, 270).orElseThrow();
        assertEquals(5, history.asked.size());
        assertTrue(days.index(Subject.INDEXES, 270).isEmpty(), "an index follows no other one");
    }

    @Test void aShareIsReadAtItsHomeAndNeverFromTheBroker() {
        StoredDays days = days();
        assertTrue(days.home("DE000DEMO001").isEmpty());
        history.keep(EURO, "DE000DEMO001", true, 30, LAST, "EUR");
        assertEquals(EURO, days.home("DE000DEMO001").orElseThrow());
        history.keep(HomeMarket.GERMANY, "DE000DEMO001", true, 30, LAST, "EUR");
        assertEquals(HomeMarket.GERMANY, days.home("DE000DEMO001").orElseThrow());
        // Read at a foreign venue for want of a home listing: the home counts more.
        history.keep(HomeMarket.US, "DE000DEMO001", false, 30, LAST, "EUR");
        assertEquals(HomeMarket.GERMANY, days.home("DE000DEMO001").orElseThrow());
        assertEquals(30, days.days("DE000DEMO001", HomeMarket.GERMANY, 100).orElseThrow().size());
        assertTrue(days.days("DE000DEMO002", HomeMarket.GERMANY, 100).isEmpty());
        assertTrue(history.asked.isEmpty());
    }

    @Test void theRunningDayIsLeftOut() {
        history.keep(HomeMarket.GERMANY, "DE000DEMO001", true, 30, LocalDate.of(2026, 12, 30), "EUR");
        PriceHistory found = days().days("DE000DEMO001", HomeMarket.GERMANY, 100).orElseThrow();
        assertEquals(LAST, LocalDate.ofEpochDay(found.day(found.size() - 1)));
    }

    @Test void aDividendInDollarsIsTakenOutOfAPriceInEuros() {
        EventCalendar calendar = new EventCalendar(CLOCK);
        LocalDate day = LocalDate.of(2026, 12, 14);
        calendar.record(List.of(new MarketEvent(EventKind.EX_DIVIDEND, EventSubject.ofIsin("US0000DEMO01"), EventTiming.us(day, MarketPhase.UNKNOWN),
                EventStatus.CONFIRMED, EventSource.of("Test", CLOCK.instant()), "", new EventDetails.Dividend(new BigDecimal("2.00"), "USD"))));
        services.provide(EventCalendar.class, calendar);
        StoredDividends dividends = new StoredDividends(services, null);
        assertTrue(dividends.of("US0000DEMO01", "EUR").isEmpty(), "no rate, no guess");
        assertEquals(List.of(new PriceHistory.Dividend(day, 2, true)), dividends.of("US0000DEMO01", "USD"));

        services.provide(CurrencyRates.class, new CurrencyRates() {
            @Override public Optional<ExchangeRate> rate(String from, String to) {
                return Optional.empty();
            }

            @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate asked) {
                return asked.equals(day) ? Optional.of(new ExchangeRate(from, to, new BigDecimal("0.8"),
                        ExchangeRate.Kind.REFERENCE, asked, null, "Test", DataQuality.DELAYED)) : Optional.empty();
            }

            @Override public String missing(String from, String to) {
                return "";
            }

            @Override public Subscription onChange(Runnable listener) {
                return () -> { };
            }
        });
        assertEquals(List.of(new PriceHistory.Dividend(day, 1.6, true)), dividends.of("US0000DEMO01", "EUR"));
    }
}
