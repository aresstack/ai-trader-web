package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** What a window tells about when a product is chosen: at once what is known, later what was found out, and the share only once. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ShownInstrumentTest {
    private static final Instrument SHARE = instrument("S", "Demo AG", "Aktie");
    private static final Instrument OTHER = instrument("O", "Zweite Demo AG", "Aktie");
    private static final Instrument CALL = instrument("C", "Demo Call", "Optionsschein");
    private static final Instrument PUT = instrument("P", "Demo Put", "Optionsschein");

    private final Links links = new Links();
    /** What the panel was given, one after the other; "-" for nothing. */
    private final List<String> given = new ArrayList<>();
    private int told;

    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started it.
        }
    }

    private static final class Links implements ProductLinks {
        private final Map<String, ProductLink> known = new HashMap<>();
        private final List<Consumer<ProductLink>> listeners = new ArrayList<>();
        private final List<String> asked = new ArrayList<>();

        @Override public ProductLink find(Instrument instrument) {
            return known.getOrDefault(instrument.id(), ProductLink.itself(instrument));
        }

        @Override public ProductLink focus(Instrument instrument) {
            asked.add(instrument.id());
            return find(instrument);
        }

        @Override public List<ProductLink> on(Instrument underlying) {
            return List.of();
        }

        @Override public Subscription onChange(Consumer<ProductLink> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }

        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) {
        }

        @Override public void choose(Instrument product, Instrument underlying) {
        }

        private void tell(ProductLink link) throws Exception {
            known.put(link.instrument().id(), link);
            List.copyOf(listeners).forEach(listener -> listener.accept(link));
            onFx(() -> null);
        }
    }

    private static Instrument instrument(String id, String name, String type) {
        return new Instrument(id, name, "", "EUR", "", "", null, List.of("X"), "", type, "");
    }

    /** A chart that the user has changed to the share. */
    private static PanelState window(PanelKind kind) {
        PanelState state = new PanelState("w", kind, null, null, 0, 0, false);
        return kind == PanelKind.CHART ? state.withSettings(ChartSettings.defaults().withProductPrices(false)) : state;
    }

    private static Selection chosen(Instrument instrument) {
        return new Selection(instrument, venue(instrument, "X"));
    }

    private static Listing venue(Instrument instrument, String exchange) {
        return new Listing(new ListingId(instrument.id() + "." + exchange), instrument.id(), exchange, "Demo-Börse", "EUR", null);
    }

    private static ProductLink on(Instrument product, Instrument share) {
        return ProductLink.searching(product).to(share, Optional.empty());
    }

    private ShownInstrument in(PanelKind kind) {
        return new ShownInstrument(window(kind), links, content -> given.add(content == null ? "-" : content.instrument().id() + (content.listing() == null ? "" : "@" + content.listing().exchangeId())), () -> told++);
    }

    @Test void theShareBehindAProductIsShownOnce() throws Exception {
        links.known.put("C", on(CALL, SHARE));
        links.known.put("P", on(PUT, SHARE));
        ShownInstrument news = in(PanelKind.NEWS);
        onFx(() -> {
            news.choose(chosen(CALL));
            assertEquals(SHARE, news.behind());
            // Another product on the same share: nothing to load again.
            news.choose(chosen(PUT));
            assertEquals(PUT, news.link().instrument());
            assertEquals(List.of("S"), given, "without a venue: it is chosen as for the share itself");
            news.choose(chosen(OTHER));
            assertNull(news.behind());
            assertFalse(news.product());
            news.choose(null);
            return null;
        });
        assertEquals(List.of("S", "O@X", "-"), given);
        news.close();
        assertTrue(links.listeners.isEmpty());
    }

    @Test void untilTheAnswerIsThereTheWindowWaits() throws Exception {
        links.known.put("C", ProductLink.searching(CALL));
        ShownInstrument news = in(PanelKind.NEWS);
        onFx(() -> {
            news.choose(chosen(CALL));
            assertTrue(news.waiting());
            assertFalse(news.open());
            return null;
        });
        assertEquals(List.of(), given, "it shows nothing yet, and there is nothing to take away");
        links.tell(on(PUT, OTHER));
        assertEquals(0, told, "the answer about another product");
        links.tell(on(CALL, SHARE));
        assertEquals(1, told);
        assertFalse(onFx(news::waiting));
        assertEquals(List.of("S"), given);

        // Read once more, with the same result: the window stays as it is.
        links.tell(on(CALL, SHARE));
        assertEquals(List.of("S"), given);
        news.close();
        links.tell(on(CALL, OTHER));
        assertEquals(List.of("S"), given, "closed");
    }

    @Test void nobodyKnowsOrSeveralFit() throws Exception {
        links.known.put("C", ProductLink.searching(CALL).unanswered());
        ShownInstrument news = in(PanelKind.NEWS);
        onFx(() -> {
            news.choose(chosen(OTHER));
            news.choose(chosen(CALL));
            assertTrue(news.open());
            assertFalse(news.waiting());
            return null;
        });
        assertEquals(List.of("O@X", "-"), given, "news of the share before are none of the product's");
        links.tell(ProductLink.searching(CALL).between(List.of(SHARE, OTHER)));
        assertTrue(onFx(news::open));
        links.tell(ProductLink.searching(CALL).decided(OTHER));
        assertFalse(onFx(news::open));
        assertEquals(List.of("O@X", "-", "O"), given);
        news.close();

        given.clear();
        links.known.put("C", ProductLink.searching(CALL).unanswered());
        ShownInstrument chart = in(PanelKind.CHART);
        onFx(() -> {
            chart.choose(chosen(CALL));
            assertTrue(chart.open());
            return null;
        });
        assertEquals(List.of("C@X"), given, "a chart has the prices of the product until somebody knows");
        chart.close();
    }

    @Test void beforeTheLoginTheLastAnswerCounts() throws Exception {
        links.known.put("C", on(CALL, SHARE));
        links.known.put("P", ProductLink.searching(PUT));
        ShownInstrument chart = in(PanelKind.CHART);
        onFx(() -> {
            chart.choose(null);
            chart.expect(CALL);
            assertEquals(SHARE, chart.behind());
            chart.expect(PUT);
            assertNull(chart.behind());
            assertFalse(chart.waiting(), "it is the connection the window waits for");
            chart.expect(null);
            assertFalse(chart.product());
            chart.choose(chosen(CALL));
            chart.expect(PUT);
            assertEquals(CALL, chart.link().instrument(), "only while nothing is chosen");
            return null;
        });
        assertEquals(List.of("-", "S"), given);
        chart.close();
    }

    @Test void aNewChartShowsTheProductThatWasChosen() throws Exception {
        links.known.put("C", on(CALL, SHARE));
        ShownInstrument chart = new ShownInstrument(new PanelState("w", PanelKind.CHART, null, null, 0, 0, false), links,
                content -> given.add(content.instrument().id() + "@" + content.listing().exchangeId()), () -> { });
        onFx(() -> {
            chart.choose(chosen(CALL));
            assertTrue(chart.product(), "the button leads to the share");
            return null;
        });
        assertEquals(List.of("C@X"), given);
        chart.close();
    }

    @Test void aChartChangesBetweenBoth() throws Exception {
        links.known.put("C", on(CALL, SHARE));
        ShownInstrument chart = in(PanelKind.CHART);
        PanelState share = window(PanelKind.CHART), own = share.withSettings(ChartSettings.defaults().withProductPrices(true));
        onFx(() -> {
            chart.choose(chosen(CALL));
            chart.apply(share);
            chart.apply(own);
            assertNull(chart.behind());
            assertTrue(chart.product(), "the button leads back");
            chart.apply(own.withSettings(((ChartSettings) own.settings()).withPatternLines(20)));
            chart.apply(share);
            return null;
        });
        assertEquals(List.of("S", "C@X", "S"), given);
        chart.close();
    }

    /** A chart finds the best venue for the share by itself; the window about the company is told the one that belongs to the product. */
    @Test void theFiguresAreToldWhereTheShareIsTraded() throws Exception {
        links.known.put("C", on(CALL, SHARE));
        links.known.put("P", ProductLink.searching(PUT).to(SHARE, Optional.of(venue(SHARE, "Y"))));
        ShownInstrument figures = in(PanelKind.COMPANY), chart = in(PanelKind.CHART);
        onFx(() -> {
            figures.choose(chosen(CALL));
            return null;
        });
        assertEquals(List.of("S"), given, "shown at once, although nobody knows the venue yet");
        links.tell(ProductLink.searching(CALL).to(SHARE, Optional.of(venue(SHARE, "X"))));
        assertEquals(List.of("S", "S@X"), given);
        onFx(() -> {
            figures.choose(chosen(PUT));
            return null;
        });
        assertEquals(List.of("S", "S@X"), given, "the same share at another venue is nothing new");
        figures.close();

        given.clear();
        onFx(() -> {
            chart.choose(chosen(PUT));
            return null;
        });
        assertEquals(List.of("S"), given);
        chart.close();
    }

    @Test void aWindowWithPricesNeverAsks() throws Exception {
        links.known.put("C", on(CALL, SHARE));
        ShownInstrument quote = in(PanelKind.QUOTE);
        onFx(() -> {
            quote.choose(chosen(CALL));
            quote.choose(chosen(CALL));
            return null;
        });
        assertEquals(List.of("C@X", "C@X"), given, "handed on every time, as before");
        assertEquals(List.of(), links.asked);
        assertNull(quote.link());
        quote.close();
    }
}
