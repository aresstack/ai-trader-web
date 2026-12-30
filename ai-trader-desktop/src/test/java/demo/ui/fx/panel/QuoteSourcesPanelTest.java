package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.exchanges.KnownPrice;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataAggregation;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequest;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceGrade;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;
import com.aresstack.aitrader.domain.trading.marketdata.PriceUse;
import com.aresstack.aitrader.domain.trading.marketdata.ProviderAccess;
import com.aresstack.aitrader.domain.trading.marketdata.SourceRating;
import com.aresstack.aitrader.domain.trading.marketdata.ThresholdCheck;
import com.aresstack.aitrader.domain.trading.marketdata.UsePolicy;
import com.aresstack.aitrader.domain.trading.marketdata.VenueCoverage;
import demo.ui.fx.settings.MemoryPreferences;
import demo.ui.fx.ui.FitColumn;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static demo.ui.fx.panel.QuoteBench.ABROAD;
import static demo.ui.fx.panel.QuoteBench.LOCAL;
import static demo.ui.fx.panel.QuoteBench.MORNING;
import static demo.ui.fx.panel.QuoteBench.SHARE;
import static demo.ui.fx.panel.QuoteBench.XETRA;
import static demo.ui.fx.panel.QuoteBench.await;
import static demo.ui.fx.panel.QuoteBench.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Whether a price can be trusted, on an invented market: the answers in sentences, what the others say, and the way to another venue and to the share behind a warrant. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class QuoteSourcesPanelTest {
    static {
        MemoryPreferences.use();
    }

    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Schein Call", "", "EUR", "DE000DEMOW01", "DEMOW1", BigDecimal.ONE, List.of(), "", "Optionsschein",
            "Demo Bank");
    private static final Listing ISSUER = new Listing(new ListingId("DEMO-W.LT"), "DEMO-W", "LT", "Demo Bank Direkthandel", "EUR", BigDecimal.ONE),
            BOARD = new Listing(new ListingId("DEMO-W.STU"), "DEMO-W", "STW", "Demo Stuttgart", "EUR", BigDecimal.ONE);
    private static final ExchangeRate DOLLAR = new ExchangeRate("USD", "EUR", new BigDecimal("0.8"), ExchangeRate.Kind.QUOTED, LocalDate.of(2026, 1, 14), MORNING, "Beispiel", DataQuality.FIXTURE);

    private QuoteBench bench;

    @BeforeEach void open() throws Exception {
        bench = QuoteBench.open(QuoteBench.fees(Map.of()));
        bench.venues.put(WARRANT.id(), List.of(BOARD, ISSUER));
        bench.services.provide(ProductLinks.class, links());
        bench.services.provide(CurrencyRates.class, dollars());
        bench.show(PanelKind.QUOTE_SOURCES, state -> new QuoteSourcesPanel(state, bench.context, bench.workspace, elsewhere()), 640, 380);
    }

    @AfterEach void close() throws Exception {
        bench.close();
    }

    @Test void aPriceIsExplainedAndComparedWithTheOthers() throws Exception {
        assertEquals("Noch kein Wert gewählt.", onFx(() -> bench.empty().text()));
        select(SHARE, XETRA);
        assertTrue(bench.feeds.isEmpty(), "nobody is asked without a connection");
        onFx(() -> { ((Button) bench.empty().lookup(".empty-action")).fire(); return null; });
        await("connected", () -> bench.feeds.containsKey("ETR"));
        assertEquals("Kurse werden geladen …", onFx(() -> bench.empty().text()));
        bench.quote(XETRA, "101.90", "101.95");
        bench.quote(LOCAL, "101.80", "102.00");
        bench.quote(ABROAD, "124.90", "125.00");
        await("the price", () -> bench.text("#origin-price").equals("101,95 €"));
        assertEquals("Demo Xetra", onFx(() -> bench.text("#origin-venue")));
        assertEquals("Von der Börse, für die Demo erfunden. Zu diesem Preis wurde dort zuletzt gehandelt.", onFx(() -> bench.text("#origin-from")));
        assertEquals("Gerade eben, in Echtzeit.", onFx(() -> bench.text("#origin-age")));
        assertEquals("Er war für diesen Wert schon eingestellt, zum Beispiel in der Watchlist.", onFx(() -> bench.text("#origin-why")).strip());
        await("all venues", () -> bench.text("#origin-agreement").equals("Ja, 1 von 2 anderen aktuellen Kursen liegt 0,05\u00a0% daneben."));
        assertEquals("", onFx(() -> bench.text("#origin-behind")), "nothing else moves a share");
        await("the other source", () -> cells("source").contains("Demo Dienst"));
        assertEquals("−1,91 %", onFx(() -> cells("away").get(cells("source").indexOf("Demo New York"))), "125 dollars are 100 euro");
        assertEquals("weicht ab", onFx(() -> cells("remark").get(cells("source").indexOf("Demo New York"))));
        assertEquals("nicht handelbar, andere Quelle", onFx(() -> cells("remark").get(cells("source").indexOf("Demo Dienst"))));
        assertEquals("Demo Xetra", onFx(() -> table().getSelectionModel().getSelectedItem().source()), "the one on screen is marked");
        bench.shot("sources-share.png");

        // A click takes the other venue, here at once and in the other windows, too.
        click("Demo Stuttgart");
        assertEquals("Demo Stuttgart", onFx(() -> bench.text("#origin-venue")));
        assertEquals("102,00 €", onFx(() -> bench.text("#origin-price")));
        WorkspaceCommand.SelectListing taken = (WorkspaceCommand.SelectListing) bench.commands.getLast();
        assertEquals(LOCAL, taken.listing());
        int said = bench.commands.size();
        click("Demo Dienst");
        assertEquals(said, bench.commands.size(), "nobody can trade there");
        assertEquals("Demo Stuttgart", onFx(() -> table().getSelectionModel().getSelectedItem().source()));
    }

    @Test void aWarrantLeadsToItsShare() throws Exception {
        bench.connect();
        select(WARRANT, ISSUER);
        await("everybody is asked", () -> bench.feeds.keySet().containsAll(List.of("LT", "STW", "ETR")));
        bench.feeds.get("LT").accept(offer(ISSUER, "1.24", "1.25"));
        bench.feeds.get("STW").accept(offer(BOARD, "1.22", "1.27"));
        bench.quote(XETRA, "101.90", "101.95");
        await("the price", () -> bench.text("#origin-price").equals("1,24 €"));
        assertEquals("Vom Emittenten, für die Demo erfunden. So viel zahlt er dir für ein Stück.", onFx(() -> bench.text("#origin-from")));
        await("the share", () -> bench.text("#origin-behind").strip().equals("101,95\u00a0€ bei Demo Xetra, gerade eben. Der Emittent rechnet mit 101,99\u00a0€."));
        await("the exchange", () -> bench.text("#origin-agreement").equals("Ja, Demo Stuttgart liegt 1,61\u00a0% daneben."));
        assertEquals("Demo Beispiel", onFx(() -> bench.text("#origin-share")));
        assertEquals(List.of("Demo Bank Direkthandel", "Demo Stuttgart"), onFx(() -> cells("source")), "what is said about the share is no price of the warrant");
        bench.shot("sources-warrant.png");
        onFx(() -> { bench.find("#origin-share", Hyperlink.class).fire(); return null; });
        WorkspaceCommand.OpenInstrumentPanel same = (WorkspaceCommand.OpenInstrumentPanel) bench.commands.getLast();
        assertEquals(PanelKind.QUOTE_SOURCES, same.kind());
        assertEquals(SHARE, same.instrument());
        assertEquals(XETRA, same.listing());
    }

    @Test void whatWasSaidStaysGreyedUntilThereIsSomethingNew() throws Exception {
        bench.connect();
        select(SHARE, XETRA);
        bench.quote(XETRA, "101.90", "101.95");
        bench.quote(LOCAL, "101.80", "102.00");
        await("both", () -> cells("price").containsAll(List.of("101,95", "102,00")));
        assertFalse(onFx(bench::greyed));
        onFx(() -> { bench.panel.refresh(); return null; });
        assertTrue(onFx(bench::greyed));
        assertEquals("101,95 €", onFx(() -> bench.text("#origin-price")), "asked again: it stays until there is a new one");
        bench.quote(XETRA, "102.00", "102.05");
        await("a new one", () -> bench.text("#origin-price").equals("102,05 €") && !bench.greyed());
        assertTrue(onFx(() -> cells("price")).contains("102,00"), "the other venue has not answered again yet");
        onFx(() -> { bench.connection.disconnect(); return null; });
        await("greyed", bench::greyed);
        assertEquals("102,05 €", onFx(() -> bench.text("#origin-price")));
        assertEquals("Nicht verbunden", onFx(() -> bench.text("#origin-status")));
        bench.connect();
        bench.quote(XETRA, "102.10", "102.15");
        await("back again", () -> bench.text("#origin-price").equals("102,15 €") && !bench.greyed() && bench.text("#origin-status").isEmpty());
    }

    @Test void aVenueWithoutAPriceNamesOneThatHasIt() throws Exception {
        bench.connect();
        select(SHARE, LOCAL);
        await("everybody is asked", () -> bench.feeds.containsKey("STU"));
        bench.feeds.get("STU").accept(new MarketDataSnapshot(LOCAL, "realtime", Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), MORNING));
        await("it says so", () -> bench.text("#origin-price").equals("Kein Kurs"));
        assertEquals("", onFx(() -> bench.text("#origin-from") + bench.text("#origin-age")), "nothing is said about a price that does not exist");
        bench.quote(XETRA, "101.90", "101.95");
        await("the other one", () -> bench.text("#origin-agreement").equals("Einen aktuellen Kurs gibt es bei Demo Xetra."));
        assertNotNull(onFx(() -> bench.find("#origin-doubt", Node.class)));
    }

    @Test void inALowWindowTheTableKeepsItsPlace() throws Exception {
        bench.connect();
        select(SHARE, XETRA);
        bench.quote(XETRA, "101.90", "101.95");
        bench.quote(LOCAL, "101.80", "102.00");
        await("everything", () -> shows("#origin-agreement") && shows("#origin-from"));
        onFx(() -> { bench.panel.node().getScene().getWindow().setHeight(190); return null; });
        await("the answer that the table gives as well has left", () -> !shows("#origin-agreement"));
        assertTrue(onFx(() -> shows("#origin-age") && table().getHeight() > 90), () -> "table " + table().getHeight());
        onFx(() -> { bench.panel.node().getScene().getWindow().setHeight(400); return null; });
        await("and is back", () -> shows("#origin-agreement"));
    }

    // ---- helpers ----

    private void select(Instrument instrument, Listing listing) throws Exception {
        onFx(() -> { bench.panel.selectionChanged(new Selection(instrument, listing)); return null; });
    }

    @SuppressWarnings("unchecked")
    private TableView<KnownPrice> table() {
        return bench.find("#price-sources", TableView.class);
    }

    /** What stands in a column, whether there is room for it or not. */
    private List<String> cells(String column) {
        TableColumn<KnownPrice, ?> found = table().getColumns().stream().filter(each -> each.getId().equals(column)).findFirst().orElseThrow();
        return table().getItems().stream().map(row -> String.valueOf(found.getCellData(row))).toList();
    }

    private void click(String source) throws Exception {
        await("the row of " + source, () -> row(source).isPresent());
        onFx(() -> {
            TableRow<?> row = row(source).orElseThrow();
            table().getSelectionModel().select(row.getIndex());
            row.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, true, null));
            return null;
        });
    }

    private Optional<TableRow<?>> row(String source) {
        for (Node node : table().lookupAll(".table-row-cell")) {
            if (node instanceof TableRow<?> row && row.getItem() instanceof KnownPrice price && price.source().equals(source)) return Optional.of(row);
        }
        return Optional.empty();
    }

    /** Whether an answer has room right now; on the FX thread. */
    private boolean shows(String selector) {
        Node line = bench.find(selector, Node.class).getParent();
        for (Node step = line; step != null; step = step.getParent()) if (step instanceof FitColumn column) return column.shows(line);
        return false;
    }

    private static MarketDataSnapshot offer(Listing venue, String bid, String ask) {
        return new MarketDataSnapshot(venue, "realtime", Optional.empty(), Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(bid), BigDecimal.TEN, MORNING)),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(ask), BigDecimal.TEN, MORNING)), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), MORNING);
    }

    private static ProductLinks links() {
        ProductLink call = ProductLink.itself(WARRANT).to(SHARE, Optional.of(XETRA));
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) { return instrument.id().equals(WARRANT.id()) ? call : ProductLink.itself(instrument); }
            @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
    }

    private static CurrencyRates dollars() {
        return new CurrencyRates() {
            @Override public Optional<ExchangeRate> rate(String from, String to) { return from.equals("USD") && to.equals("EUR") ? Optional.of(DOLLAR) : Optional.empty(); }
            @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) { return rate(from, to); }
            @Override public String missing(String from, String to) { return "fehlt"; }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
    }

    /** One service that is late, and what the issuer reckons with. */
    private static MarketDataAggregation elsewhere() {
        List<SourceRating> said = List.of(rating("demo:issuer", "Demo Bank (Indikation)", PriceKind.ISSUER_INDICATION, "101.99", DataQuality.LIVE, PriceGrade.LIVE_INDICATIVE),
                rating("demo:service", "Demo Dienst", PriceKind.THIRD_PARTY, "102.40", DataQuality.DELAYED, PriceGrade.DELAYED));
        ConsolidatedPrice price = new ConsolidatedPrice(new UnderlyingId("DEMO"), "Demo", "EUR", MORNING, null, said, Map.of(), List.of());
        return new MarketDataAggregation() {
            @Override public ConsolidatedPrice consolidate(UnderlyingRequest request) { return price; }
            @Override public Subscription follow(UnderlyingRequest request, Duration interval, Consumer<ConsolidatedPrice> onPrice) {
                onPrice.accept(price);
                return () -> { };
            }
            @Override public List<VenueCoverage> coverage(InstrumentRef instrument) { return List.of(); }
            @Override public ThresholdCheck threshold(ConsolidatedPrice of, BigDecimal previousClose, BigDecimal percent) { throw new UnsupportedOperationException(); }
            @Override public Map<PriceUse, UsePolicy> policies() { return Map.of(); }
            @Override public List<ProviderAccess> providers() { return List.of(); }
            @Override public void close() { }
        };
    }

    private static SourceRating rating(String id, String name, PriceKind kind, String price, DataQuality quality, PriceGrade grade) {
        Instant at = quality == DataQuality.DELAYED ? MORNING.minusSeconds(900) : MORNING;
        PriceCandidate candidate = new PriceCandidate(id, name, kind, new BigDecimal(price), null, null, "EUR", at, quality, null, false, null, "", true, "");
        return new SourceRating(candidate, Optional.of(new BigDecimal(price)), null, quality, Optional.empty(), null, Optional.empty(), grade, 1, Map.of(), List.of());
    }
}
