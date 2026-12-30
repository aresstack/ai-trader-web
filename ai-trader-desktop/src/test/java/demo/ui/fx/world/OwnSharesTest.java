package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.WorldImpact.Own;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnSharesTest {
    private static final String CHIPS = "XX0000DEMOA9", AIRLINE = "XX0000DEMOB7", OUTSIDE = "US0378331005";
    private final Industries industries = Industries.bundled();
    private final Companies companies = new Companies(List.of(
            new String[] {CHIPS, "Demo Chips", "halbleiter", "US", "US", "1", "Demo Chips"},
            new String[] {AIRLINE, "Demo Airline", "airlines", "DE", "DE", "2", "Demo Airline"}), industries);
    private final List<AccountPosition> positions = new ArrayList<>();
    private final List<Watchlist> watchlists = new ArrayList<>();
    private final Map<String, Instrument> behind = new HashMap<>();
    private final List<Consumer<ProductLink>> listeners = new ArrayList<>();
    private final Map<String, String> branches = new HashMap<>();
    private final OwnShares own = new OwnShares(companies, () -> positions, () -> watchlists, this::links, isin -> branches.getOrDefault(isin, ""));
    private final ProductLinks links = new ProductLinks() {
        @Override public ProductLink find(Instrument instrument) {
            Instrument share = behind.get(instrument.id());
            return share == null ? ProductLink.searching(instrument) : ProductLink.searching(instrument).to(share, Optional.empty());
        }
        @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
        @Override public Subscription onChange(Consumer<ProductLink> listener) { listeners.add(listener); return () -> listeners.remove(listener); }
        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
        @Override public void choose(Instrument product, Instrument underlying) { }
    };

    private ProductLinks links() {
        return links;
    }

    private static AccountPosition position(String id, String quantity) {
        return new AccountPosition(id, new BigDecimal(quantity), BigDecimal.ONE, BigDecimal.TEN);
    }

    private static WatchlistEntry entry(String id, String name, String isin) {
        return new WatchlistEntry(name, new Listing(new ListingId(id + "@X"), id, "X", "Demo", "EUR", BigDecimal.ONE), isin);
    }

    private List<String> told() {
        return own.list().stream().map(share -> share.company().name() + ": " + share.where()).toList();
    }

    @Test void depotComesFirstAndAShareInBothIsNamedOnce() {
        positions.add(position(AIRLINE, "3"));
        watchlists.add(new Watchlist("w", "Meine", List.of(entry("D1", "Chips", CHIPS), entry("D2", "Airline", AIRLINE))));

        assertEquals(List.of("Demo Airline: Depot und Watchlist", "Demo Chips: Watchlist"), told());
    }

    @Test void aWarrantCountsAsTheShareBehindItAsSoonAsThatIsKnown() {
        List<String> news = new ArrayList<>();
        own.onChange(() -> news.add("changed"));
        positions.add(position("DEMO-CALL", "100"));

        assertEquals(List.of(), told(), "nobody knows yet what the product refers to");
        behind.put("DEMO-CALL", new Instrument("D1", "Demo Chips", "", "USD", CHIPS, "", null, List.of()));
        listeners.forEach(listener -> listener.accept(null));

        assertEquals(List.of("Demo Chips: Depot"), told());
        assertEquals(List.of("changed"), news);
        assertEquals(1, listeners.size(), "followed once, however often it is asked");
    }

    @Test void listsOfAnIndexSoldPositionsAndFundsStayOut() {
        positions.add(position(CHIPS, "0"));
        watchlists.add(new Watchlist("i", "Demo-Index", List.of(entry("D1", "Chips", CHIPS)), new IndexWatchlistLink("XX0000INDEX1", "Demo-Index", Instant.EPOCH, Instant.EPOCH)));
        watchlists.add(new Watchlist("w", "Meine", List.of(entry("F", "Ein Fonds", "IE00B4L5Y983"))));

        assertEquals(List.of(), told());
    }

    @Test void aShareOutsideTheListIsPlacedByItsIndustry() {
        branches.put(OUTSIDE, "Computerhardware");
        watchlists.add(new Watchlist("w", "Meine", List.of(entry("O", "Outside Inc", OUTSIDE))));

        List<Own> shares = own.list();
        assertEquals(1, shares.size());
        assertEquals("Outside Inc", shares.get(0).company().name());
        assertEquals("computer", shares.get(0).company().main());
        assertTrue(shares.get(0).company().american());
    }

    @Test void theShareInFocusIsFoundTheSameWay() {
        assertEquals("Demo Chips", own.share(new Instrument("D1", "", "", "", CHIPS, "", null, List.of())).orElseThrow().name());
        assertEquals(Optional.empty(), own.share(null));
        assertEquals(Optional.empty(), own.share(new Instrument("IDX", "Demo-Index", "", "", OUTSIDE, "", null, List.of(), "", "Index")));
    }
}
