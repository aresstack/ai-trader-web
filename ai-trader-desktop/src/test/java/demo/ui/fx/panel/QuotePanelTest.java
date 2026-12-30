package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.exchanges.VenueHistories;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.settings.MemoryPreferences;
import demo.ui.fx.theme.PriceMovement;
import demo.ui.fx.ui.FitColumn;
import demo.ui.fx.ui.PriceGlow;
import demo.ui.fx.ui.RangeBar;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static demo.ui.fx.panel.QuoteBench.ABROAD;
import static demo.ui.fx.panel.QuoteBench.LOCAL;
import static demo.ui.fx.panel.QuoteBench.MORNING;
import static demo.ui.fx.panel.QuoteBench.SHARE;
import static demo.ui.fx.panel.QuoteBench.XETRA;
import static demo.ui.fx.panel.QuoteBench.await;
import static demo.ui.fx.panel.QuoteBench.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** One security on a card, on an invented market: the price and what places it, what stays when the line breaks, and what a warrant or an index shows. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class QuotePanelTest {
    static {
        MemoryPreferences.use();
    }

    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Schein Call", "", "EUR", "DE000DEMOW01", "DEMOW1", BigDecimal.ONE, List.of(), "", "Optionsschein",
            "Demo Bank");
    private static final Listing ISSUER = new Listing(new ListingId("DEMO-W.LT"), "DEMO-W", "LT", "Demo Bank Direkthandel", "EUR", BigDecimal.ONE);

    private static final ExchangeRate DOLLAR = new ExchangeRate("USD", "EUR", new BigDecimal("0.8"), ExchangeRate.Kind.QUOTED, LocalDate.of(2026, 1, 14), MORNING, "Beispiel", DataQuality.FIXTURE);

    /** How often the candles of a venue were read. */
    private final AtomicInteger reads = new AtomicInteger();
    private QuoteBench bench;

    @BeforeEach void open() throws Exception {
        bench = QuoteBench.open(QuoteBench.fees(Map.of()));
        bench.services.provide(ProductLinks.class, links());
        bench.services.provide(VenueHistories.class, new VenueHistories(this::candles, Clock.fixed(MORNING, ZoneOffset.UTC)));
        bench.services.provide(CurrencyRates.class, dollars());
        bench.show(PanelKind.QUOTE, state -> new QuotePanel(state, bench.context, bench.workspace), 320, 300);
    }

    @AfterEach void close() throws Exception {
        bench.close();
        onFx(() -> {
            PriceMovement.get().select(PriceMovement.Glow.CHANGES);
            PriceMovement.get().select(PriceMovement.Colours.RED_AND_GREEN);
            return null;
        });
    }

    @Test void aShareWithItsDayItsYearAndItsVolume() throws Exception {
        assertEquals("Noch kein Wert gewählt.", onFx(() -> bench.empty().text()));
        select(SHARE, XETRA);
        assertTrue(onFx(() -> bench.empty().text()).startsWith("Die Kurse") || onFx(() -> bench.empty().text()).startsWith("Kurse"), () -> bench.empty().text());
        assertTrue(bench.feeds.isEmpty(), "nobody is asked without a connection");
        // The way out stands right there.
        onFx(() -> { ((Button) bench.empty().lookup(".empty-action")).fire(); return null; });
        await("connected", () -> bench.feeds.containsKey("ETR"));
        assertEquals("Kurse werden geladen …", onFx(() -> bench.empty().text()));
        bench.quote(XETRA, "101.90", "101.95");
        await("the price", () -> bench.text("#quote-price").equals("101,95 €"));
        assertEquals(PanelKind.QUOTE.label(), onFx(() -> bench.panel.title().getValue()), "the frame around the window names the security");
        assertEquals("1,95 %", onFx(() -> bench.text("#quote-change")));
        assertEquals("+1,95 €", onFx(() -> bench.text("#quote-change-money")));
        assertEquals("101,90", onFx(() -> bench.text("#quote-bid")));
        assertEquals("5 Cent", onFx(() -> bench.text("#quote-spread")));
        assertEquals("101,95", onFx(() -> bench.text("#quote-ask")));
        assertEquals("", onFx(() -> bench.text("#quote-words")), "that an exchange is open goes without saying");
        assertEquals("99,00", onFx(() -> bench.text("#quote-day-low")));
        assertEquals("103,00", onFx(() -> bench.text("#quote-day-high")));
        assertEquals(0.7375, onFx(() -> ((RangeBar) bench.find("#quote-day", Node.class).lookup(".range-bar")).share()), 0.0001);
        await("what is usual here", () -> bench.text("#quote-year-low").equals("80,00"));
        assertEquals("120,00", onFx(() -> bench.text("#quote-year-high")));
        assertEquals("123.456 Stück", onFx(() -> bench.text("#quote-pieces")));
        assertEquals("doppelt so viel", onFx(() -> bench.text("#quote-pace")), "said in fewer words where the window is narrow, never cut");
        assertEquals("100,00", onFx(() -> bench.text("#quote-before")));
        assertEquals("", onFx(() -> bench.text("#quote-euros")), "it is in euros already");
        assertTrue(onFx(() -> bench.text("#quote-origin")).startsWith("Echtzeit · Kurs von "), () -> bench.text("#quote-origin"));
        assertEquals(2, reads.get());
        bench.shot("quote-share.png");

        // A click on a price prepares the order that is carried out at once with it; nothing is sent.
        click("#quote-bid");
        WorkspaceCommand.PrepareOrder sale = (WorkspaceCommand.PrepareOrder) bench.commands.getLast();
        assertEquals(Side.SELL, sale.side());
        assertEquals(new BigDecimal("101.90"), sale.limit());
        click("#quote-ask");
        WorkspaceCommand.PrepareOrder purchase = (WorkspaceCommand.PrepareOrder) bench.commands.getLast();
        assertEquals(Side.BUY, purchase.side());
        assertEquals(new BigDecimal("101.95"), purchase.limit());
        assertTrue(bench.commands.stream().anyMatch(command -> command instanceof WorkspaceCommand.SelectInstrument chosen && XETRA.equals(chosen.listing())));

        // The last line leads to where the price comes from.
        onFx(() -> { bench.find("#quote-origin", Hyperlink.class).fire(); return null; });
        WorkspaceCommand.OpenInstrumentPanel sources = (WorkspaceCommand.OpenInstrumentPanel) bench.commands.getLast();
        assertEquals(PanelKind.QUOTE_SOURCES, sources.kind());
        assertEquals(SHARE, sources.instrument());

        // Going away and back costs nothing.
        select(SHARE, LOCAL);
        select(SHARE, XETRA);
        bench.quote(XETRA, "101.90", "101.95");
        await("at once", () -> bench.text("#quote-year-low").equals("80,00"));
        assertEquals(4, reads.get(), "once for each venue");
    }

    @Test void inALowWindowTheLessImportantLinesLeave() throws Exception {
        bench.connect();
        select(SHARE, XETRA);
        bench.quote(XETRA, "101.90", "101.95");
        await("everything", () -> onFx(() -> shows("#quote-day") && shows("#quote-year")));
        onFx(() -> { bench.panel.node().getScene().getWindow().setHeight(150); return null; });
        await("the year has left", () -> !shows("#quote-year"));
        assertTrue(onFx(() -> QuoteBench.shown(bench.find("#quote-price", Node.class)) && QuoteBench.shown(bench.find("#quote-bid", Node.class))));
        onFx(() -> { bench.panel.node().getScene().getWindow().setHeight(300); return null; });
        await("and is back", () -> shows("#quote-year"));
    }

    @Test void theLastPriceStaysGreyedWhenTheLineBreaks() throws Exception {
        bench.connect();
        select(SHARE, XETRA);
        bench.quote(XETRA, "101.90", "101.95");
        await("the price", () -> bench.text("#quote-price").equals("101,95 €"));
        assertFalse(onFx(bench::greyed));
        onFx(() -> { bench.panel.refresh(); return null; });
        assertTrue(onFx(bench::greyed), "asked again: the old price stays until there is a new one");
        assertEquals("101,95 €", onFx(() -> bench.text("#quote-price")));
        bench.quote(XETRA, "101.90", "101.95");
        await("the same price anew", () -> !bench.greyed());
        onFx(() -> { bench.connection.disconnect(); return null; });
        await("greyed", bench::greyed);
        assertEquals("101,95 €", onFx(() -> bench.text("#quote-price")), "what was there last is still there");
        assertTrue(onFx(() -> bench.text("#quote-origin")).startsWith("Nicht verbunden · Kurs von "), () -> bench.text("#quote-origin"));
        bench.connect();
        bench.quote(XETRA, "102.00", "102.05");
        await("back again", () -> bench.text("#quote-price").equals("102,05 €") && !bench.greyed());

        VenueChoice venues = onFx(() -> (VenueChoice) bench.panel.headerControls().getFirst());
        assertEquals(List.of(XETRA, LOCAL, ABROAD), onFx(() -> List.copyOf(venues.getItems())));
        select(SHARE, LOCAL);
        assertEquals(LOCAL, onFx(venues::getValue));
        assertEquals("Kurse werden geladen …", onFx(() -> bench.empty().text()), "nothing of the other venue may stand there");
        assertEquals("", onFx(() -> bench.text("#quote-price")));
        bench.feeds.get("STU").accept(new MarketDataSnapshot(LOCAL, "realtime", Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), MORNING));
        await("a venue without a price says so", () -> bench.empty().text().equals("An diesem Handelsplatz gibt es gerade keinen Kurs."));
    }

    @Test void aWarrantShowsItsIssuerAndTheShareBehindIt() throws Exception {
        bench.connect();
        select(WARRANT, ISSUER);
        bench.feeds.get("LT").accept(issued("1.24", "1.27", MORNING));
        bench.quote(XETRA, "101.90", "101.95");
        await("the price", () -> bench.text("#quote-price").equals("1,24 €"));
        assertEquals("3 Cent", onFx(() -> bench.text("#quote-spread")));
        assertTrue(onFx(() -> bench.text("#quote-words")).startsWith("Der Emittent stellt gerade Kurse"), () -> bench.text("#quote-words"));
        await("the share", () -> bench.text("#quote-underlying-price").equals("101,95 €"));
        assertEquals("Demo Beispiel", onFx(() -> bench.text("#quote-underlying")));
        assertEquals("1,95 %", onFx(() -> bench.text("#quote-underlying-change")));
        assertEquals("", onFx(() -> bench.text("#quote-pieces")), "an issuer tells nobody what it sells");
        bench.shot("quote-warrant.png");
        onFx(() -> { bench.find("#quote-underlying", Hyperlink.class).fire(); return null; });
        WorkspaceCommand.OpenInstrumentPanel chart = (WorkspaceCommand.OpenInstrumentPanel) bench.commands.getLast();
        assertEquals(PanelKind.CHART, chart.kind());
        assertEquals(SHARE, chart.instrument());
        assertEquals(XETRA, chart.listing());

        // The share itself has nobody behind it.
        select(SHARE, XETRA);
        assertEquals("", onFx(() -> bench.text("#quote-underlying")));
    }

    @Test void anIndexHasNoBidAndAForeignPriceItsEuros() throws Exception {
        bench.connect();
        Instrument index = new Instrument("DEMO-X", "Demo Index", "", "PKT", "", "", BigDecimal.ONE, List.of(), "IND", "Index");
        Listing points = new Listing(new ListingId("DEMO-X.IX"), "DEMO-X", "IX", "Demo Indizes", "PKT", BigDecimal.ONE);
        select(index, points);
        await("somebody follows it", () -> bench.feeds.containsKey("IX"));
        bench.feeds.get("IX").accept(new MarketDataSnapshot(points, "realtime", Optional.of(new MarketDataSnapshot.Quote(new BigDecimal("24310.5"), BigDecimal.ZERO, MORNING)),
                Optional.empty(), Optional.empty(), Optional.of(new BigDecimal("24400")), Optional.of(new BigDecimal("24380")), Optional.of(new BigDecimal("24420")),
                Optional.of(new BigDecimal("24290")), Optional.empty(), MORNING));
        await("the points", () -> bench.text("#quote-price").equals("24.310,50"));
        assertEquals("−89,50", onFx(() -> bench.text("#quote-change-money")));
        assertEquals("", onFx(() -> bench.text("#quote-bid")), "nobody buys an index");
        assertEquals("", onFx(() -> bench.text("#quote-euros")));
        bench.shot("quote-index.png");

        bench.time(Instant.parse("2026-01-14T15:30:00Z"));
        select(SHARE, ABROAD);
        bench.quote(ABROAD, "120.00", "120.10");
        await("dollars", () -> bench.text("#quote-price").equals("120,10 USD"));
        assertEquals("96,08 €", onFx(() -> bench.text("#quote-euros")));
        // Three prices with their currency do not fit beside each other here; above it stands anyway.
        assertEquals("120,00", onFx(() -> bench.text("#quote-bid")));
        bench.width(560);
        await("with the currency where there is room", () -> bench.text("#quote-bid").equals("120,00 USD"));
        bench.shot("quote-dollars.png");
    }

    @Test void aNewPriceLightsUpAsTheUserWantsIt() throws Exception {
        bench.connect();
        select(SHARE, XETRA);
        bench.quote(XETRA, "101.90", "101.95");
        await("the price", () -> bench.text("#quote-price").equals("101,95 €"));
        assertFalse(lit("#quote-price"), "the first one is no movement");
        bench.quote(XETRA, "101.90", "102.05");
        await("the ask has risen", () -> lit("#quote-ask"));
        assertFalse(lit("#quote-bid"), "the bid has not");
        Thread.sleep(150);
        bench.shot("quote-lit.png");

        onFx(() -> { PriceMovement.get().select(PriceMovement.Glow.NEVER); return null; });
        await("dark again", () -> !lit("#quote-ask"));
        bench.quote(XETRA, "101.80", "102.00");
        await("the new one", () -> bench.text("#quote-ask").equals("102,00"));
        assertFalse(lit("#quote-ask"));

        onFx(() -> { PriceMovement.get().select(PriceMovement.Glow.EVERY_PRICE); return null; });
        bench.time(MORNING.plusSeconds(5));
        bench.quote(XETRA, "101.80", "102.00");
        await("the same price once more", () -> lit("#quote-ask") && lit("#quote-bid"));
    }

    private boolean lit(String selector) throws Exception {
        return onFx(() -> ((PriceGlow) bench.find(selector, Node.class).getParent()).lit());
    }

    /** Whether a line of the card has room right now; on the FX thread. */
    private boolean shows(String selector) {
        Node row = bench.find(selector, Node.class);
        for (Node step = row; step != null; step = step.getParent()) if (step instanceof FitColumn column) return column.shows(row);
        return false;
    }

    private void click(String selector) throws Exception {
        onFx(() -> {
            Node node = bench.find(selector, Node.class);
            node.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 2, 2, 2, 2, MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, false, false, true, null));
            return null;
        });
    }

    private void select(Instrument instrument, Listing listing) throws Exception {
        onFx(() -> {
            bench.panel.selectionChanged(new Selection(instrument, listing));
            return null;
        });
    }

    /** What an issuer sends: its own two prices and nothing about trades. */
    private static MarketDataSnapshot issued(String bid, String ask, Instant at) {
        return new MarketDataSnapshot(ISSUER, "realtime", Optional.empty(), Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(bid), new BigDecimal(10000), at)),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(ask), new BigDecimal(10000), at)), Optional.of(new BigDecimal("1.20")), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), at);
    }

    /** A year between 80 and 120, and trading days on which 10,000 pieces change hands every hour from eight to sixteen in London. */
    private List<Candle> candles(Listing listing, HistoryRequest request) {
        reads.incrementAndGet();
        List<Candle> candles = new ArrayList<>();
        LocalDate today = LocalDate.ofInstant(MORNING, ZoneOffset.UTC);
        for (LocalDate day = request.startDate(); day.isBefore(today); day = day.plusDays(1)) {
            if (day.getDayOfWeek().getValue() > 5) continue;
            if (request.period() == AggregationPeriod.ONE_DAY) {
                candles.add(candle(day.atStartOfDay().toInstant(ZoneOffset.UTC), day.getMonthValue() == 4 ? "80" : "95", day.getMonthValue() == 8 ? "120" : "105", 90000));
            } else {
                for (int hour = 8; hour < 17; hour++) candles.add(candle(day.atTime(hour, 0).toInstant(ZoneOffset.UTC), "99", "101", 30000));
            }
        }
        return candles;
    }

    private static Candle candle(Instant time, String low, String high, long volume) {
        return new Candle(time, new BigDecimal(100), new BigDecimal(high), new BigDecimal(low), new BigDecimal(100), BigDecimal.valueOf(volume));
    }

    /** A dollar costs 80 cents. */
    private static CurrencyRates dollars() {
        return new CurrencyRates() {
            @Override public Optional<ExchangeRate> rate(String from, String to) {
                return from.equals("USD") && to.equals("EUR") ? Optional.of(DOLLAR) : CurrencyRates.none().rate(from, to);
            }
            @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) { return rate(from, to); }
            @Override public String missing(String from, String to) { return ""; }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
    }

    /** The warrant follows the share; everything else is about itself. */
    private static ProductLinks links() {
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) {
                return !instrument.id().equals(WARRANT.id()) ? ProductLink.itself(instrument) : new ProductLink(instrument, ProductLink.State.KNOWN, Optional.of(SHARE), Optional.of(XETRA),
                        List.of(), Optional.empty(), Optional.empty(), false, Optional.empty());
            }
            @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
    }
}
