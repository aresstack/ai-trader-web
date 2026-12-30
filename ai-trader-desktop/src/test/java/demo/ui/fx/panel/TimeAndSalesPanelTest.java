package demo.ui.fx.panel;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView.Row;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.ui.EmptyState;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static demo.ui.fx.panel.QuoteBench.ABROAD;
import static demo.ui.fx.panel.QuoteBench.INDEX;
import static demo.ui.fx.panel.QuoteBench.LOCAL;
import static demo.ui.fx.panel.QuoteBench.MORNING;
import static demo.ui.fx.panel.QuoteBench.SHARE;
import static demo.ui.fx.panel.QuoteBench.XETRA;
import static demo.ui.fx.panel.QuoteBench.await;
import static demo.ui.fx.panel.QuoteBench.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Single trades on an invented market: who buys, what is large, what stays when the line breaks, and what a warrant shows instead. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TimeAndSalesPanelTest {
    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Schein Call", "", "EUR", "DE000DEMOW01", "DEMOW1", BigDecimal.ONE, List.of(), "", "Optionsschein",
            "Demo Bank");
    private static final Listing ISSUER = new Listing(new ListingId("DEMO-W.LT"), "DEMO-W", "LT", "Demo Bank Direkthandel", "EUR", BigDecimal.ONE);

    private final PriceLines lines = new PriceLines();
    private QuoteBench bench;

    @BeforeEach void open() throws Exception {
        bench = QuoteBench.open(QuoteBench.fees(Map.of()));
        bench.services.provide(PriceLines.class, lines);
        bench.services.provide(ProductLinks.class, links());
        bench.show(PanelKind.TIME_AND_SALES, state -> new TimeAndSalesPanel(state, bench.context, bench.workspace), 440, 420);
    }

    @AfterEach void close() throws Exception {
        bench.close();
    }

    /** Thirty small trades since ten minutes to eleven in Germany, and a large one a minute ago. */
    private static List<String> morning() {
        List<String> trades = new ArrayList<>();
        for (int k = 0; k < 30; k++) trades.add("09:" + (50 + k / 4) + ":" + (10 + k % 4 * 12) + " " + (k % 3 == 0 ? "25.13" : "25.15") + " " + (40 + k % 5 * 5));
        trades.add("09:59:02 25.17 2000");
        return trades;
    }

    @Test void buyersAndSellersTheLargeOnesAndTheLastMinutes() throws Exception {
        assertEquals("Noch kein Wert gewählt.", onFx(() -> bench.empty().text()));
        select(SHARE, XETRA);
        assertTrue(onFx(() -> bench.empty().text()).startsWith("Die Umsätze"), () -> bench.empty().text());
        assertTrue(bench.trades.isEmpty(), "nobody is asked without a connection");
        bench.connect();
        assertEquals("Umsätze werden geladen …", onFx(() -> bench.empty().text()));
        assertEquals(TickHistoryRequest.DEFAULT_LIMIT, bench.trades.get("ETR").request().limit());
        assertEquals(Instant.parse("2026-01-13T23:00:00Z"), bench.trades.get("ETR").request().start(), "midnight in Germany");
        bench.quote(XETRA, "25.14", "25.18");
        bench.trades(XETRA, morning());
        await("the trades", () -> rows().size() == 31);
        assertEquals(PanelKind.TIME_AND_SALES.label(), onFx(() -> bench.panel.title().getValue()), "the frame around the window names the security");
        assertEquals("▲ 25,17", cell("price", 0));
        assertEquals("2.000", cell("size", 0));
        assertEquals("Kauf", cell("side", 0));
        assertEquals("50.340 €", cell("value", 0));
        assertEquals("+0,02", cell("change", 0));
        assertEquals(1, onFx(() -> bench.panel.node().lookupAll(".trade-large").size()), "only the large one stands out");
        assertEquals("Letzte 5 Minuten", onFx(() -> bench.text("#flow-span")));
        assertEquals("2.500 Stück", onFx(() -> bench.text("#flow-pieces")));
        assertEquals("Käufer 94 %", onFx(() -> bench.texts(".balance-bar .label").getFirst()));
        assertEquals("31 Umsätze, 3.500 Stück", onFx(() -> bench.text("#trades-count")));
        assertEquals("", onFx(() -> bench.text("#quote-bid")), "the list shows the price of a share itself");
        bench.shot("trades-440.png");

        bench.choose("#trades-filter", "Nur große");
        await("the large one alone", () -> rows().size() == 1);
        assertEquals("1 von 31 Umsätzen", onFx(() -> bench.text("#trades-count")));
        assertEquals("2.500 Stück", onFx(() -> bench.text("#flow-pieces")), "the sum is about all of them");
        bench.choose("#trades-filter", "Ab 5.000 Stück");
        await("none", () -> rows().isEmpty());
        assertEquals("Keine Umsätze ab 5.000 Stück.", onFx(() -> ((EmptyState) table().getPlaceholder()).text()));
        onFx(() -> { ((Button) table().getPlaceholder().lookup(".empty-action")).fire(); return null; });
        await("all again", () -> rows().size() == 31);

        // Another time asks again; until the answer is there the old list stays, greyed.
        bench.choose("#trades-period", "10 Minuten");
        assertEquals(Instant.parse("2026-01-14T09:50:00Z"), bench.trades.get("ETR").request().start());
        assertEquals(31, onFx(() -> rows().size()));
        assertTrue(onFx(bench::greyed));
        bench.trades(XETRA, morning());
        await("the answer", () -> !bench.greyed());
        assertEquals("2.500 Stück", onFx(() -> bench.text("#flow-pieces")));
        // The clock goes on without a new trade: what is older than ten minutes leaves the list.
        bench.time(MORNING.plusSeconds(300));
        await("the oldest have left", () -> rows().size() < 31);
        assertEquals(11, onFx(() -> rows().size()));
    }

    /** The first two thousand trades end at twenty past nine in Germany, and now it is eleven: the list shows the newest ones and says since when. */
    @Test void theListOfABusyShareSaysSinceWhenItIs() throws Exception {
        bench.connect();
        select(SHARE, XETRA);
        bench.quote(XETRA, "25.13", "25.15");
        bench.trades(XETRA, every(LocalTime.of(8, 0), Duration.ofMillis(600), 2000));
        assertEquals(Instant.parse("2026-01-14T09:50:00.300Z"), bench.trades.get("ETR").request().start(), "half as long before the last trade as those took");
        assertEquals("Umsätze werden geladen …", onFx(() -> bench.empty().text()), "nobody needs to see the first minutes of the day in between");
        bench.trades(XETRA, every(LocalTime.of(9, 50, 1), Duration.ofMillis(490), 1200));
        await("the newest trades", () -> rows().size() == 1200);
        String since = Instant.parse("2026-01-14T09:50:01Z").atZone(ZoneId.systemDefault()).toLocalTime().toString().substring(0, 5);
        assertEquals("Seit " + since + ": 1.200 Umsätze, 48.000 Stück", onFx(() -> bench.text("#trades-count")));
        assertTrue(onFx(() -> bench.find("#trades-count", Label.class).getTooltip().getText()).startsWith("Dein Broker liefert höchstens so viele auf einmal."));
        assertEquals("Letzte 5 Minuten", onFx(() -> bench.text("#flow-span")));
        bench.shot("trades-busy.png");
    }

    @Test void aVenueWhoseTradesNobodyReportsIsNotCalledQuiet() throws Exception {
        bench.connect();
        select(SHARE, LOCAL);
        for (int k = 0; k < 4; k++) bench.trades(LOCAL, List.of());
        await("nobody has traded", () -> bench.empty().text().equals("In der letzten Woche wurde hier nichts gehandelt."));
        // The quote knows better: its last trade is from now.
        bench.quote(LOCAL, "25.10", "25.20");
        await("nobody tells", () -> bench.empty().text().equals("Einzelne Umsätze liefert der Broker für diesen Handelsplatz nicht."));
    }

    /** Trades of forty pieces one after the other, from this time of the day in London on. */
    private static List<String> every(LocalTime first, Duration step, int count) {
        return IntStream.range(0, count).mapToObj(k -> first.plus(step.multipliedBy(k)) + " 25.1" + (k % 2 == 0 ? 3 : 5) + " 40").toList();
    }

    @Test void aMarkedTradeStandsInTheChart() throws Exception {
        bench.connect();
        select(SHARE, XETRA);
        bench.trades(XETRA, morning());
        await("the trades", () -> rows().size() == 31);
        onFx(() -> { table().getSelectionModel().select(0); return null; });
        PriceLines.Line line = lines.lines(SHARE, XETRA).getFirst().line();
        assertEquals(new BigDecimal("25.17"), line.price());
        assertTrue(line.label().matches("Umsatz \\d\\d:59 · 2\\.000 Stück"), line.label());
        assertEquals(1, lines.lines(SHARE, LOCAL).size(), "another venue has about the same price");
        assertEquals(List.of(), lines.lines(SHARE, ABROAD), "a price in dollars is another number");
        assertEquals(List.of(), lines.lines(WARRANT, ISSUER));

        // New trades push it down, and it stays marked.
        List<String> more = morning();
        more.add("09:59:58 25.15 40");
        bench.trades(XETRA, more);
        await("one more", () -> rows().size() == 32);
        assertEquals(1, onFx(() -> table().getSelectionModel().getSelectedIndex()));
        assertEquals(1, lines.lines(SHARE, XETRA).size());
        select(SHARE, LOCAL);
        assertEquals(List.of(), lines.lines(SHARE, XETRA));
    }

    @Test void theLastListStaysWhenTheLineBreaksAndLeavesWithTheVenue() throws Exception {
        bench.connect();
        select(SHARE, XETRA);
        QuoteBench.Asked first = bench.trades.get("ETR");
        bench.trades(XETRA, morning());
        await("the trades", () -> rows().size() == 31);
        assertFalse(onFx(bench::greyed));
        first.broke().accept(new IllegalStateException("Feed verloren"));
        await("greyed", bench::greyed);
        assertEquals(31, onFx(() -> rows().size()), "what was there last is still there");
        assertTrue(onFx(() -> bench.text("#trades-status")).startsWith("Gerade kommen keine neuen Umsätze an · Stand "), () -> bench.text("#trades-status"));
        onFx(() -> { bench.panel.refresh(); return null; });
        bench.trades(XETRA, List.of("09:59:02 25.17 2000"));
        await("new trades", () -> rows().size() == 1 && !bench.greyed());
        assertEquals("", onFx(() -> bench.text("#trades-status")));

        QuoteBench.Asked before = bench.trades.get("ETR");
        select(SHARE, LOCAL);
        assertEquals(List.of(), onFx(this::rows), "nothing of the other venue may stand there");
        assertFalse(bench.trades.containsKey("ETR"));
        before.answer().accept(new TickHistorySnapshot(XETRA, before.request(), List.of(), 0, MORNING));
        bench.trades(LOCAL, List.of("09:30:00 25.20 15", "09:40:00 25.10 20"));
        await("those of the new one", () -> rows().size() == 2);
        assertEquals("Verkauf", cell("side", 0));
        onFx(() -> { bench.connection.disconnect(); return null; });
        await("disconnected", bench::greyed);
        assertEquals(2, onFx(() -> rows().size()));
        assertTrue(onFx(() -> bench.text("#trades-status")).startsWith("Nicht verbunden · Stand "), () -> bench.text("#trades-status"));
    }

    @Test void beforeTheOpeningTodayIsTheLastTradingDay() throws Exception {
        bench.time(Instant.parse("2026-01-14T06:00:00Z"));
        bench.connect();
        select(SHARE, XETRA);
        assertEquals(Instant.parse("2026-01-12T23:00:00Z"), bench.trades.get("ETR").request().start());
        QuoteBench.Asked asked = bench.trades.get("ETR");
        asked.answer().accept(new TickHistorySnapshot(XETRA, asked.request(),
                List.of(new TradeTick(Instant.parse("2026-01-13T16:30:00Z"), new BigDecimal("25.10"), new BigDecimal(90))), 0, MORNING));
        await("the last trade", () -> rows().size() == 1);
        assertEquals("Gestern", onFx(() -> bench.find("#trades-period", MenuButton.class).getText()));
        assertEquals("Gestern", onFx(() -> bench.text("#flow-span")));
        assertTrue(cell("time", 0).startsWith("13.01. "), cell("time", 0));
        assertTrue(onFx(() -> bench.text("#trades-status")).startsWith("Geschlossen, öffnet "), () -> bench.text("#trades-status"));

        // The exchange opens while the window stands there: now "today" is today, and nobody has traded yet.
        bench.time(Instant.parse("2026-01-14T08:00:30Z"));
        await("asked for the new day", () -> bench.trades.get("ETR").request().start().equals(Instant.parse("2026-01-13T23:00:00Z")));
        assertEquals("Heute", onFx(() -> bench.find("#trades-period", MenuButton.class).getText()));
        assertEquals(1, onFx(() -> rows().size()), "the old list stays until there is a new one");
    }

    @Test void aWarrantShowsThePriceOfItsIssuerAndTheWayToTheShare() throws Exception {
        bench.connect();
        select(WARRANT, ISSUER);
        bench.quote(ISSUER, "1.24", "1.27");
        await("the price", () -> bench.text("#quote-spread").equals("3 Cent"));
        assertEquals("", onFx(() -> bench.text("#underlying-time_and_sales")), "nobody knows yet that there is nothing here");
        // Nothing today, nothing in the days before: it is asked four times, always further back.
        for (int k = 0; k < 4; k++) bench.trades(ISSUER, List.of());
        await("why there is no list", () -> bench.empty().text().equals("Was der Emittent verkauft, veröffentlicht er nicht."));
        assertTrue(onFx(() -> bench.text("#trades-words")).startsWith("Der Emittent stellt gerade Kurse"), () -> bench.text("#trades-words"));
        assertFalse(onFx(() -> QuoteBench.shown(table()) || QuoteBench.shown(bench.find("#trades-period", MenuButton.class))), "no empty table, and nothing to choose");
        bench.shot("trades-warrant.png");
        Hyperlink way = onFx(() -> (Hyperlink) bench.empty().lookup("#underlying-time_and_sales"));
        assertEquals("Umsätze von Demo Beispiel zeigen", onFx(() -> bench.text("#underlying-time_and_sales")));
        assertFalse(onFx(() -> QuoteBench.shown(bench.empty().lookup(".empty-action"))), "one way is enough");
        onFx(() -> { way.fire(); return null; });
        WorkspaceCommand.OpenInstrumentPanel opened = (WorkspaceCommand.OpenInstrumentPanel) bench.commands.getLast();
        assertEquals(PanelKind.TIME_AND_SALES, opened.kind());
        assertEquals(SHARE, opened.instrument());
        assertEquals(XETRA, opened.listing());

        // At an exchange somebody does trade it now and then.
        bench.trades(ISSUER, List.of("09:30:00 1.25 500"));
        await("a trade", () -> rows().size() == 1);
        assertEquals("1,24", onFx(() -> bench.text("#quote-bid")), "the price of the issuer counts, not the last trade");
        assertEquals("Umsätze von Demo Beispiel zeigen", onFx(() -> bench.text("#underlying-time_and_sales")));
        bench.shot("trades-warrant-traded.png");

        select(INDEX, null);
        assertEquals("Einen Index handelt niemand direkt.", onFx(() -> bench.empty().text()));
        Button products = onFx(() -> (Button) bench.empty().lookup(".empty-action"));
        assertEquals("Optionsscheine", onFx(products::getText));
        onFx(() -> { products.fire(); return null; });
        opened = (WorkspaceCommand.OpenInstrumentPanel) bench.commands.getLast();
        assertEquals(PanelKind.WARRANTS, opened.kind());
        assertEquals(INDEX, opened.instrument());
        assertEquals("", onFx(() -> bench.text("#quote-bid")));
    }

    private void select(Instrument instrument, Listing listing) throws Exception {
        onFx(() -> {
            bench.panel.selectionChanged(new Selection(instrument, listing));
            return null;
        });
    }

    @SuppressWarnings("unchecked") private TableView<Row> table() {
        return (TableView<Row>) bench.panel.node().lookup("#trades");
    }

    private List<Row> rows() {
        return List.copyOf(table().getItems());
    }

    private String cell(String column, int row) throws Exception {
        return onFx(() -> (String) table().getColumns().stream().filter(found -> column.equals(found.getId())).findFirst().orElseThrow().getCellData(row));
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
