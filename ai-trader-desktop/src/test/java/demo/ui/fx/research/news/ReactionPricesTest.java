package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.news.reaction.NewsReactions.Prices.Place;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** At which exchange the prices behind the news are read, and how few questions that takes. The broker is a list of invented securities. */
class ReactionPricesTest {
    private static final String GERMAN = "DE000DEMO015", AMERICAN = "US000DEMO018", INDEX = "US6488151084", INDICATION = "DE000GVESPX0";
    private static final Map<String, String> VENUES = Map.of("XTR", "Xetra", "FRA", "Frankfurt", "TDG", "Tradegate", "GTX", "gettex", "STG", "Stuttgart", "LSX", "LS Exchange",
            "DUS", "Düsseldorf", "NYS", "New York", "IX", "Index");

    private final Map<String, Instrument> securities = new TreeMap<>();
    /** The exchanges the broker was asked about, one question each. */
    private final List<String> asked = new ArrayList<>();
    private DailySeries kept;

    private final MarketOverview broker = new MarketOverview(new InstrumentSearchPort() {
        @Override public List<Instrument> search(String query) {
            return List.of();
        }

        /** As the real one: the id is the ISIN, and the field for it stays empty. */
        @Override public Optional<Instrument> resolve(String id) {
            return Optional.ofNullable(securities.get(id));
        }
    }, security -> security.exchangeIds().stream().map(exchange -> {
        asked.add(exchange);
        return listing(security.id(), exchange);
    }).toList(), null, null, List::of);

    private final ReactionPrices prices = new ReactionPrices(broker, ListingPreference.first(),
            new Companies(List.<String[]>of(new String[] {GERMAN, "Mustermotoren AG", "autos", "DE", "DE", "1", "Mustermotoren"}), Industries.bundled()), () -> new DailyHistory() {
        @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
            throw new AssertionError("nothing is loaded for this");
        }

        @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
            return Optional.ofNullable(kept).filter(series -> series.isin().equals(isin));
        }
    });

    private static Listing listing(String security, String exchange) {
        return new Listing(new ListingId(security + "." + exchange), security, exchange, VENUES.getOrDefault(exchange, exchange), exchange.equals("NYS") ? "USD" : "EUR",
                BigDecimal.ONE);
    }

    private void lists(String id, String type, String... exchanges) {
        securities.put(id, new Instrument(id, "Erfunden " + id, "", "EUR", "", "", BigDecimal.ONE, List.of(exchanges), "", type));
    }

    private static String venue(Optional<Place> place) {
        return place.map(found -> found.listing().venue()).orElse("");
    }

    @Test void aGermanShareIsMeasuredAtXetraAndOnlyItsHomeIsAskedFor() {
        lists(GERMAN, "Aktie", "FRA", "STG", "XTR", "TDG", "DUS", "GTX", "LSX");
        Optional<Place> home = prices.home(GERMAN);
        assertEquals("Xetra", venue(home));
        assertEquals(List.of("FRA", "XTR"), asked);

        // In the evening one of the busiest places that are still open answers.
        asked.clear();
        assertEquals("Tradegate", venue(prices.beside(GERMAN, home.orElseThrow())));
        assertEquals(List.of("TDG", "LSX", "GTX"), asked.stream().sorted(java.util.Comparator.comparing(List.of("TDG", "LSX", "GTX", "STG", "FRA", "DUS")::indexOf)).toList());
    }

    @Test void whatIsKeptOfAShareSaysItWithoutAQuestion() {
        kept = new DailySeries(GERMAN, GERMAN, "MUM", "Mustermotoren AG", "DEMO01", listing(GERMAN, "XTR"), true, LocalDate.of(2026, 1, 2), List.of(), Instant.EPOCH);
        assertEquals("Xetra", venue(prices.home(GERMAN)));
        assertEquals(List.of(), asked);

        // Read at Frankfurt before the program knew the code of Xetra: the broker is asked again.
        kept = new DailySeries(GERMAN, GERMAN, "MUM", "Mustermotoren AG", "DEMO01", listing(GERMAN, "FRA"), true, LocalDate.of(2026, 1, 2), List.of(), Instant.EPOCH);
        lists(GERMAN, "Aktie", "FRA", "XTR");
        assertEquals("Xetra", venue(prices.home(GERMAN)));
    }

    @Test void anAmericanShareNobodyListsIsMeasuredInNewYorkAndInGermanyBefore() {
        lists(AMERICAN, "Aktie", "TDG", "NYS", "XTR", "FRA");
        Optional<Place> home = prices.home(AMERICAN);
        assertEquals("New York", venue(home));
        assertEquals(List.of("NYS"), asked);
        assertEquals("Tradegate", venue(prices.beside(AMERICAN, home.orElseThrow())));
    }

    @Test void aWarrantIsMeasuredWhereTheUserLooksAtIt() {
        lists("DEMO-W1", "Optionsschein", "STG", "FRA");
        Optional<Place> home = prices.home("DEMO-W1");
        assertEquals("Stuttgart", venue(home));
        assertTrue(prices.beside("DEMO-W1", home.orElseThrow()).isEmpty());
        assertTrue(prices.home("DEMO-W2").isEmpty(), "nobody knows it");
    }

    @Test void aBigIndexHasAnIndicationOutsideItsHours() {
        lists(INDEX, "Index", "IX");
        lists(INDICATION, "Index", "IX");
        Place home = prices.home(INDEX).orElseThrow();
        assertEquals(INDEX, home.instrument().isin(), "its hours are those of its country");
        Place beside = prices.beside(INDEX, home).orElseThrow();
        assertEquals(INDICATION, beside.listing().instrumentId());
        assertTrue(beside.instrument() == null, "the hours of the bank, not of a German index");
    }
}
