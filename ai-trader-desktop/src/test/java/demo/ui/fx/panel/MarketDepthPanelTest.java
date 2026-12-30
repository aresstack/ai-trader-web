package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import demo.ui.fx.present.Presentable;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.panel.QuoteBench.INDEX;
import static demo.ui.fx.panel.QuoteBench.LOCAL;
import static demo.ui.fx.panel.QuoteBench.MORNING;
import static demo.ui.fx.panel.QuoteBench.SHARE;
import static demo.ui.fx.panel.QuoteBench.XETRA;
import static demo.ui.fx.panel.QuoteBench.await;
import static demo.ui.fx.panel.QuoteBench.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The order book as a picture on an invented market: what stands out, what an order would meet, what stays when the line breaks. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MarketDepthPanelTest {
    private static final List<String> BUYERS = List.of("25.13 400", "25.12 300", "25.11 350", "25.10 2400", "25.08 280"),
            SELLERS = List.of("25.15 300", "25.17 450", "25.20 500", "25.21 320");

    private QuoteBench bench;

    @BeforeEach void open() throws Exception {
        bench = QuoteBench.open(QuoteBench.fees(Map.of()));
        bench.show(PanelKind.DEPTH, state -> new MarketDepthPanel(state, bench.context, bench.workspace), 620, 330);
        bench.connect();
    }

    @AfterEach void close() throws Exception {
        bench.close();
    }

    @Test void theBookIsAPictureAndSaysWhatTheOrderWouldCost() throws Exception {
        assertEquals("Noch kein Wert gewählt.", onFx(() -> bench.empty().text()));
        select(XETRA);
        assertEquals("Orderbuch wird geladen …", onFx(() -> bench.empty().text()));
        bench.book(XETRA, BUYERS, SELLERS);
        await("the picture", () -> bench.text("#quote-spread").equals("2 Cent"));
        assertEquals("25,13", onFx(() -> bench.text("#quote-bid")));
        assertEquals("25,15", onFx(() -> bench.text("#quote-ask")));
        assertEquals("Markttiefe", onFx(() -> bench.panel.title().getValue()), "the frame around the window names the security");
        assertEquals(List.of("25,13", "25,12", "25,11", "25,10", "25,08", "25,15", "25,17", "25,20", "25,21"), onFx(() -> bench.texts(".depth-line .depth-price")));
        // The one large order stands out, its bar is the longest and grows away from the middle.
        List<Node> large = onFx(() -> List.copyOf(ladder().lookupAll(".depth-large")));
        assertEquals(1, large.size());
        await("bars", () -> bar(4).getBoundsInParent().getWidth() > 100);
        assertEquals(onFx(() -> bar(1).getLayoutX() + bar(1).getLayoutBounds().getWidth()), onFx(() -> bar(4).getLayoutX() + bar(4).getLayoutBounds().getWidth()), 1);
        assertEquals(400 / 2400.0, onFx(() -> bar(1).getLayoutBounds().getWidth() / bar(4).getLayoutBounds().getWidth()), 0.02);
        assertEquals(List.of("Käufer 70 %", "Verkäufer 30 %"), onFx(() -> bench.texts(".balance-bar .label")));

        bench.choose("#depth-unit", "Stück");
        bench.type("#depth-amount", "80");
        await("a small order", () -> bench.text("#depth-answer").equals("80 Stück zum besten Preis, 25,15 €."));
        bench.type("#depth-amount", "1000");
        await("a large order", () -> bench.text("#depth-answer").equals("1.000 Stück im Schnitt zu 25,17 €, 2,2 Cent über dem besten Preis."));
        bench.choose("#depth-side", "Verkaufen");
        await("a sale meets the buyers", () -> bench.text("#depth-answer").endsWith("unter dem besten Preis."));

        // What an advisor can name and point at.
        Presentable read = onFx(() -> bench.panel.presentable());
        List<Presentable.Item> items = onFx(read::items);
        assertTrue(items.contains(new Presentable.Item("BID-25.1", "Geld 25,10 €: 2.400 Stück, 3 Orders, auffällig groß")), items.toString());
        assertTrue(onFx(() -> read.show("BID-25.1").orElseThrow().area().get()).getWidth() > 200);
        bench.shot("depth-620.png");
        onFx(() -> { read.release(); return null; });
        assertTrue(onFx(() -> ladder().lookupAll(".depth-pointed")).isEmpty());
    }

    @Test void moreColumnsComeOnDemandAndLeaveWhereItIsTight() throws Exception {
        select(XETRA);
        bench.book(XETRA, BUYERS, SELLERS);
        await("the picture", () -> bench.text("#quote-bid").equals("25,13"));
        assertEquals(List.of(), onFx(() -> bench.texts(".depth-line .depth-extra")));
        for (int k = 0; k < 3; k++) {
            CheckMenuItem item = (CheckMenuItem) onFx(() -> bench.panel.options()).get(k);
            onFx(() -> {
                item.setSelected(true);
                item.fire();
                return null;
            });
        }
        await("sum, orders and time on both sides", () -> bench.texts(".depth-line .depth-extra").size() == 27);
        List<String> first = onFx(() -> bench.texts(".depth-line .depth-extra").subList(0, 3));
        assertEquals(List.of("400", "3"), first.subList(0, 2));
        assertTrue(first.get(2).matches("\\d\\d:\\d\\d:\\d\\d"), first.toString());
        bench.shot("depth-columns.png");
        bench.width(340);
        await("the time leaves first", () -> bench.texts(".depth-line .depth-extra").size() < 27 && bench.texts(".depth-line .depth-extra").stream().noneMatch(text -> text.contains(":")));
        // Whatever stands there is there in full.
        assertTrue(onFx(() -> ladder().lookupAll(".label").stream().map(node -> (Label) node).filter(QuoteBench::shown)
                .allMatch(label -> label.getText().isEmpty() || label.getWidth() >= Math.floor(label.prefWidth(-1)) - 1)));
        bench.shot("depth-340.png");
    }

    @Test void theLastBookStaysWhenTheLineBreaksAndLeavesWithTheVenue() throws Exception {
        select(XETRA);
        bench.book(XETRA, BUYERS, SELLERS);
        await("the picture", () -> bench.text("#quote-bid").equals("25,13"));
        assertFalse(onFx(bench::greyed));
        assertEquals("", onFx(() -> bench.text(".panel-status")));

        bench.breaks.get(XETRA.exchangeId()).accept(new IllegalStateException("Feed verloren"));
        await("greyed", bench::greyed);
        assertEquals("25,13", onFx(() -> bench.text("#quote-bid")), "what was there last is still there");
        assertTrue(onFx(() -> bench.text(".panel-status")).startsWith("Gerade kommen keine neuen Preise an · Stand "), () -> bench.text(".panel-status"));
        onFx(() -> { bench.panel.refresh(); return null; });
        assertEquals("25,13", onFx(() -> bench.text("#quote-bid")));
        bench.book(XETRA, List.of("25.14 100"), SELLERS);
        await("new prices", () -> bench.text("#quote-bid").equals("25,14") && !bench.greyed());

        // Another venue has another book: nothing of the old one may stand there.
        select(LOCAL);
        assertEquals("", onFx(() -> bench.text("#quote-bid")));
        assertEquals("Orderbuch wird geladen …", onFx(() -> bench.empty().text()));
        bench.book(LOCAL, List.of("25.00 10"), List.of("25.40 10"));
        await("the other book", () -> bench.text("#quote-spread").equals("40 Cent"));
    }

    @Test void withoutABookThePriceOfTheHouseStandsThere() throws Exception {
        select(LOCAL);
        await("somebody asks for the book", () -> bench.books.containsKey(LOCAL.exchangeId()));
        bench.books.get(LOCAL.exchangeId()).accept(new MarketDepthUpdate.NotProvided("realtime", MORNING));
        bench.quote(LOCAL, "3.80", "3.84");
        await("the price", () -> bench.text("#quote-spread").equals("4 Cent"));
        // Ten in the evening in Germany, said on the clock of whoever looks at it.
        String closes = LocalDate.of(2026, 1, 14).atTime(22, 0).atZone(ZoneId.of("Europe/Berlin")).withZoneSameInstant(ZoneId.systemDefault()).toLocalTime().toString();
        assertEquals("Geöffnet bis " + closes + ".", onFx(() -> bench.text("#depth-words")));
        assertEquals("Für diesen Handelsplatz gibt es kein Orderbuch.", onFx(() -> bench.text("#depth-bookless")));
        bench.choose("#depth-side", "Kaufen");
        bench.choose("#depth-unit", "Stück");
        bench.type("#depth-amount", "500");
        await("what it costs", () -> bench.text("#depth-answer").equals("500 Stück kosten 1.920,00 €, ohne Gebühr."));
        assertEquals("Wer 500 Stück kauft und sofort wieder verkauft, verliert 20,00 € durch die Spanne.", onFx(() -> bench.text("#depth-lost")));
        assertNull(onFx(() -> bench.panel.presentable()), "there is no picture to point at");
        bench.shot("depth-no-book.png");

        onFx(() -> { bench.panel.selectionChanged(new Selection(INDEX, null)); return null; });
        assertEquals("Ein Index hat kein Orderbuch.", onFx(() -> bench.empty().text()));
        onFx(() -> { ((Button) bench.empty().lookup(".empty-action")).fire(); return null; });
        WorkspaceCommand.OpenInstrumentPanel products = (WorkspaceCommand.OpenInstrumentPanel) bench.commands.getLast();
        assertEquals(PanelKind.WARRANTS, products.kind());
        assertEquals(INDEX, products.instrument());
    }

    private void select(com.aresstack.aitrader.domain.Listing listing) throws Exception {
        onFx(() -> {
            bench.panel.selectionChanged(new Selection(SHARE, listing));
            return null;
        });
    }

    private Node ladder() {
        return bench.panel.node().lookup("#market-depth");
    }

    /** The bar of the n-th price of the buyers. */
    private Node bar(int line) {
        return ladder().lookupAll(".depth-line").stream().skip(line - 1).findFirst().orElseThrow().lookup(".depth-bar");
    }
}
