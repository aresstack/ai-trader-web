package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.trading.data.SheetUnderlyings;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductLink.State;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/** A broker as it is live: a security's id is its ISIN, no field says so, and its search does not repeat it. */
class ProductLookupTest {
    private static final Instant READ = Instant.parse("2026-03-02T09:30:00Z");
    private static final String SHARE = "DE000TESTAG4";
    private static final String US_SHARE = "US000TESTUS0";
    private static final String WARRANT = "DE000BEISP12";

    private final Map<String, Instrument> filed = new HashMap<>();
    private final Map<String, Map<String, String>> pages = new HashMap<>();
    private final Map<String, List<Listing>> venues = new HashMap<>();
    private final List<String> read = new ArrayList<>();
    /** What else the program knows of a security. */
    private UnaryOperator<Instrument> master = UnaryOperator.identity();
    private Set<String> companies = Set.of();

    private final InstrumentSearchPort search = new InstrumentSearchPort() {
        @Override public List<Instrument> search(String query) {
            return filed.values().stream().filter(found -> found.name().contains(query) || found.wkn().equals(query)).toList();
        }

        @Override public Optional<Instrument> resolve(String instrumentId) {
            return Optional.ofNullable(filed.get(instrumentId));
        }
    };

    private void file(String id, String wkn, String name, String type) {
        filed.put(id, new Instrument(id, name, "", "EUR", "", wkn, null, List.of(), "", type));
    }

    private static Listing venue(String id, String exchange, String currency) {
        return new Listing(new ListingId(id + "." + exchange), id, exchange, exchange, currency, BigDecimal.ONE);
    }

    private TradingData data() {
        TradingData none = TradingData.unavailable(TradingMode.DEMO, "");
        SheetUnderlyings underlyings = new SheetUnderlyings(search, "Test");
        return (TradingData) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {TradingData.class}, (proxy, method, arguments) -> {
            if (!(arguments != null && arguments[0] instanceof InstrumentRef asked)) return method.invoke(none, arguments);
            Optional<Instrument> known = search.resolve(asked.instrumentId()).or(() -> search.resolve(asked.isin()));
            Optional<ProductSheet> page = Optional.ofNullable(pages.get(asked.isin()))
                    .map(fields -> new ProductSheet(asked, fields, "Test", "", READ));
            return switch (method.getName()) {
                case "instrument" -> known;
                case "listings" -> venues.getOrDefault(asked.instrumentId(), List.of());
                case "productSheet" -> {
                    read.add(asked.isin());
                    yield page;
                }
                case "underlying" -> underlyings.resolve(asked, known, page);
                default -> throw new AssertionError(method.getName());
            };
        });
    }

    /** Terms as far as this test needs them: kind, currency and strike. */
    private static DerivativeAnalysis analysis() {
        return (DerivativeAnalysis) Proxy.newProxyInstance(ProductLookupTest.class.getClassLoader(), new Class<?>[] {DerivativeAnalysis.class}, (proxy, method, arguments) -> {
            ProductSheet page = (ProductSheet) arguments[0];
            ProductType type = page.field("Typ").equals("Call") ? ProductType.CLASSIC_CALL : ProductType.UNKNOWN;
            return new DerivativeTerms(page.product(), type, Optional.empty(), page.field("Währung Basiswert"), "EUR",
                    type == ProductType.UNKNOWN ? null : new BigDecimal("90"), null, null, null, null, null, null, false, false, "", null, "Test", READ);
        });
    }

    private ProductLink look(ProductLink link) {
        return new ProductLookup(data(), analysis(), ListingPreference.first(), master, companies::contains).look(link);
    }

    private ProductLink look(String id) {
        return look(ProductLink.searching(ProductLinks.instrument(new InstrumentRef(id, "", "", ""))));
    }

    @Test void theBrokersCategoryTellsAShareWithoutReadingAPage() {
        file(SHARE, "TESTAG", "Beispiel SE", "Aktie");
        ProductLink link = look(SHARE);
        assertEquals(State.ITSELF, link.state());
        assertEquals(SHARE, link.instrument().isin(), "completed by what the broker knows");
        assertEquals("Beispiel SE", link.instrument().name());
        assertEquals(List.of(), read);
    }

    @Test void thePageNamesTheUnderlyingByItsIsin() {
        file(SHARE, "TESTAG", "Beispiel SE", "Aktie");
        file(WARRANT, "BEISP1", "Test Call Beispiel SE 90 EUR", "Optionsschein");
        pages.put(WARRANT, Map.of("Typ", "Call", "Basiswert", "Beispiel", "ISIN Basiswert", SHARE, "Letzter Handelstag", "18.06.26", "Währung Basiswert", "EUR"));
        venues.put(SHARE, List.of(venue(SHARE, "XETRA", "EUR")));

        ProductLink link = look(WARRANT);
        assertEquals(State.KNOWN, link.state());
        assertEquals("Beispiel SE", link.subject().name());
        assertEquals(SHARE, link.subject().isin());
        assertEquals("XETRA", link.listing().orElseThrow().exchangeId());
        assertEquals(Optional.of(LocalDate.of(2026, 6, 18)), link.lastDay());
        assertEquals("ISIN:" + SHARE, link.terms().orElseThrow().underlying().orElseThrow().value());
        assertEquals(Optional.of(READ), link.asOf());
    }

    /** Ratings and company figures are found by the ISIN; a broker that keeps it elsewhere must not leave them empty. */
    @Test void theShareIsCompletedLikeAnyOtherTheUserChooses() {
        file("DEMO-S", "TESTAG", "Beispiel SE", "Aktie");
        file(WARRANT, "BEISP1", "Test Call Beispiel SE 90 EUR", "Optionsschein");
        pages.put(WARRANT, Map.of("Typ", "Call", "Basiswert", "Beispiel SE", "Währung Basiswert", "EUR"));
        venues.put("DEMO-S", List.of(venue("DEMO-S", "XETRA", "EUR")));
        assertEquals("", look(WARRANT).subject().isin());
        master = share -> new Instrument(share.id(), share.name(), "", "EUR", SHARE, share.wkn(), null, List.of("XETRA"), "", share.type());
        ProductLink link = look(WARRANT);
        assertEquals(SHARE, link.subject().isin());
        assertEquals(List.of("XETRA"), link.subject().exchangeIds());
        assertEquals("XETRA", link.listing().orElseThrow().exchangeId());
    }

    @Test void theVenueQuotesInTheCurrencyOfTheStrike() {
        file(US_SHARE, "TESTUS", "Example Corp", "Aktie");
        file(WARRANT, "BEISP1", "Test Call Example Corp", "Optionsschein");
        pages.put(WARRANT, Map.of("Typ", "Call", "ISIN Basiswert", US_SHARE, "Währung Basiswert", "USD", "Emittent", "Test"));
        venues.put(US_SHARE, List.of(venue(US_SHARE, "XETRA", "EUR"), venue(US_SHARE, "NASDAQ", "USD")));
        assertEquals("NASDAQ", look(WARRANT).listing().orElseThrow().exchangeId());
        venues.put(US_SHARE, List.of(venue(US_SHARE, "XETRA", "EUR")));
        assertEquals("XETRA", look(WARRANT).listing().orElseThrow().exchangeId(), "better one in another currency than none");
    }

    @Test void anIsinNamesTheUnderlyingEvenWhenTheBrokerDoesNotHaveIt() {
        file(WARRANT, "BEISP1", "Test Call Example Corp", "Optionsschein");
        pages.put(WARRANT, Map.of("Typ", "Call", "Basiswert", "Example Corp", "ISIN Basiswert", US_SHARE));
        ProductLink link = look(WARRANT);
        assertEquals(State.KNOWN, link.state());
        assertEquals(US_SHARE, link.subject().isin());
        assertEquals("Example Corp", link.subject().name());
        assertEquals(Optional.empty(), link.listing());
    }

    @Test void severalSharesOfOneNameAreLeftToTheUser() {
        file(WARRANT, "BEISP1", "Test Call Zwilling", "Optionsschein");
        file("A", "", "Zwilling AG Stämme", "Aktie");
        file("B", "", "Zwilling AG Vorzüge", "Aktie");
        pages.put(WARRANT, Map.of("Typ", "Call", "Basiswert", "Zwilling AG"));
        ProductLink link = look(WARRANT);
        assertEquals(State.AMBIGUOUS, link.state());
        assertEquals(2, link.candidates().size());
        assertEquals(ProductType.CLASSIC_CALL, link.type(), "its terms are known all the same");
        assertEquals("A", look(link.decided(filed.get("A"))).subject().id());
    }

    @Test void nobodyKnowsTheUnderlying() {
        file(WARRANT, "BEISP1", "Test Call", "Optionsschein");
        assertEquals(State.UNKNOWN, look(WARRANT).state());
        assertTrue(look(WARRANT).product());
        assertEquals(State.UNKNOWN, look("nirgends").state(), "a security the broker does not find is no share yet");
    }

    @Test void aSecurityNobodyCallsAProductStandsForItself() {
        file(SHARE, "TESTAG", "Beispiel SE", "");
        assertEquals(State.ITSELF, look(SHARE).state());
        file(WARRANT, "BEISP1", "Test Call", "");
        pages.put(WARRANT, Map.of("Typ", "Call"));
        assertEquals(State.UNKNOWN, look(WARRANT).state());
        assertTrue(look(WARRANT).product(), "its page calls it a call");
    }

    @Test void aCompanyOfAKnownMarketIsNoProductEvenIfTheBrokerDoesNotHaveIt() {
        companies = Set.of(US_SHARE);
        assertEquals(State.ITSELF, look(US_SHARE).state());
        assertEquals(List.of(), read);
        assertEquals(State.UNKNOWN, look(SHARE).state());
        assertEquals(List.of(SHARE), read, "anything else may be a product the broker does not have");
    }

    @Test void aKnownUnderlyingStaysWhenThePageCannotBeRead() {
        file(WARRANT, "BEISP1", "Test Call Beispiel SE", "Optionsschein");
        file(SHARE, "TESTAG", "Beispiel SE", "Aktie");
        pages.put(WARRANT, Map.of("Typ", "Call", "ISIN Basiswert", SHARE, "Währung Basiswert", "EUR"));
        venues.put(SHARE, List.of(venue(SHARE, "XETRA", "EUR")));
        ProductLink known = look(WARRANT);
        pages.clear();
        venues.clear();
        assertEquals(known, look(known));
    }
}
