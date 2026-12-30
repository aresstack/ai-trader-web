package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.insight.AnalysisCatalog;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.insight.InMemoryInsightStore;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Threshold;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.ui.SearchableChoice;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real dialog: a hypothesis is stated with names only, and what would refute it is kept in a form the program measures. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HypothesisDialogTest {
    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");
    private static final Hypothesis.Security CHIP = new Hypothesis.Security("DE0000000001", "", "Demo Chip AG");
    private static final Instrument SOFT = new Instrument("DEMO-S", "Demo Soft AG", "Xetra", "EUR", "DE0000000002", "DEMO02", BigDecimal.ONE, List.of());
    private static final Instrument OTHER = new Instrument("DEMO-O", "Demo Soft Holding AG", "Xetra", "EUR", "DE0000000003", "DEMO03", BigDecimal.ONE, List.of());
    private static final Instrument CALL = new Instrument("DEMO-C", "Demo Call 26", "", "EUR", "DE0000000004", "DEMO04", null, List.of(), "", "Optionsschein", "");
    private static final Instrument PUT = new Instrument("DEMO-P", "Demo Put 26", "", "EUR", "DE0000000005", "DEMO05", null, List.of(), "", "Optionsschein", "");

    private Executor worker = Runnable::run;
    /** The search finds the second warrant, whatever is typed. */
    private final MarketOverview overview = new MarketOverview(query -> List.of(PUT), instrument -> List.of(), null, null, List::of);
    private final InMemoryInsightStore store = new InMemoryInsightStore();
    private final Insights insights = new Insights(AnalysisCatalog.standard(), store, store, store, store, new Closes(), InsightModel.none(), Clock.fixed(NOW, ZoneOffset.UTC), "");

    /** Only the prices are asked for in the dialog. */
    private static final class Closes implements Evidence {
        @Override public Optional<Prices> prices(Hypothesis.Security security, int sessions) {
            return Optional.of(new Prices("broker-daily", "Xetra", "EUR", List.of(new Bar(LocalDate.of(2026, 12, 23), new BigDecimal("48.10"), BigDecimal.TEN),
                    new Bar(LocalDate.of(2026, 12, 24), new BigDecimal("47.35"), BigDecimal.TEN))));
        }

        @Override public Headlines headlines(Instant since) {
            return new Headlines("news", List.<NewsHeadline>of(), "");
        }

        @Override public Optional<SecurityFundamentals> fundamentals(String isin) {
            return Optional.empty();
        }
    }

    /** What is known about the warrants, as the test tells it. */
    private static final class Links implements ProductLinks {
        private final List<Consumer<ProductLink>> listeners = new CopyOnWriteArrayList<>();
        /** Whoever waits for an answer waits until this is open. */
        private final CountDownLatch patience = new CountDownLatch(1);
        private final Map<String, ProductLink> told = new ConcurrentHashMap<>();

        Links(ProductLink... told) {
            for (ProductLink link : told) this.told.put(link.instrument().id(), link);
        }

        @Override public ProductLink find(Instrument instrument) {
            return told.getOrDefault(instrument.id(), ProductLink.itself(instrument));
        }

        @Override public ProductLink await(Instrument instrument, Duration most) {
            try {
                assertTrue(patience.await(30, TimeUnit.SECONDS));
            } catch (InterruptedException ended) {
                throw new IllegalStateException(ended);
            }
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
            tell(find(product).decided(underlying));
        }

        private void tell(ProductLink link) {
            told.put(link.instrument().id(), link);
            listeners.forEach(listener -> listener.accept(link));
        }
    }

    @BeforeAll static void start() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of the same process has started it.
        }
    }

    /** One that failed leaves its dialog open, and the next one would take it for its own. */
    @AfterEach void close() throws Exception {
        onFx(() -> {
            List.copyOf(Window.getWindows()).forEach(Window::hide);
            return null;
        });
    }

    @Test void whatWouldRefuteItIsPutTogetherInWordsAndKeptInAFormTheProgramMeasures() throws Exception {
        Hypothesis current = new Hypothesis("h-1", 3, "Zölle treffen Chipwerte", "Neue Zölle belasten Halbleiterhersteller.", Hypothesis.Direction.FALLING, List.of("US", "CN"),
                List.of("Halbleiter"), List.of(CHIP), "6 Monate", List.of("Die Zölle werden ausgesetzt"), Hypothesis.State.OPEN, Hypothesis.Origin.MACHINE_SUGGESTED, NOW);
        Shown shown = open(current, null);
        assertEquals(List.of("Demo Chip AG"), shown.names("hypothesis-securities"));
        assertEquals(List.of("USA", "China"), shown.names("hypothesis-chosen-countries"), "countries stand there by their names");
        assertTrue(shown.disabled("hypothesis-threshold-add"), "a criterion needs a number");
        MenuButton movement = shown.node("hypothesis-threshold-measure", MenuButton.class);
        assertEquals("steigt um mehr als", onFx(movement::getText), "falling prices are refuted by rising ones");
        onFx(() -> {
            movement.getItems().get(3).fire();
            return null;
        });
        TextField value = shown.node("hypothesis-threshold-value", TextField.class);
        assertEquals("47,35", onFx(value::getPromptText), "the last close stands there, so nobody has to look it up");
        onFx(() -> {
            value.setText("40,5");
            return null;
        });
        assertFalse(shown.disabled("hypothesis-threshold-add"));
        shown.press("hypothesis-threshold-add");
        assertEquals(List.of("Die Zölle werden ausgesetzt", "Demo Chip AG schließt unter 40,50 €"), shown.lines());
        // Typed in and not added: saving takes it along instead of losing it.
        onFx(() -> {
            shown.node("hypothesis-refutation", TextField.class).setText("Der Umsatz in China wächst wieder");
            UiPreview.write(shown.window.getScene().getRoot(), "hypothese-aendern");
            return null;
        });
        shown.press("hypothesis-save");
        Hypothesis saved = shown.result();
        assertEquals(3, saved.refutation().size());
        assertEquals("Der Umsatz in China wächst wieder", saved.refutation().get(2));
        Threshold threshold = Threshold.parse(saved.refutation().get(1), saved.instruments()).orElseThrow();
        assertEquals(Threshold.Measure.PRICE, threshold.measure());
        assertFalse(threshold.above());
        assertEquals(0, threshold.value().compareTo(new BigDecimal("40.5")));
        assertEquals("h-1", saved.id(), "a new wording of the same hypothesis");
        assertEquals(Hypothesis.Origin.MANUAL, saved.origin(), "what the user has reworded is theirs");
    }

    @Test void aNewOneIsStatedWithNamesOnly() throws Exception {
        Shown shown = open(null, SOFT);
        assertTrue(shown.disabled("hypothesis-save"), "nothing is supposed yet");
        onFx(() -> {
            shown.node("hypothesis-name", TextField.class).setText("Künstliche Intelligenz hilft Softwarehäusern");
            shown.node("hypothesis-reason", TextArea.class).setText("Sie sparen beim Entwickeln.");
            shown.node("hypothesis-direction", MenuButton.class).getItems().get(1).fire();
            return null;
        });
        assertFalse(shown.disabled("hypothesis-save"));
        assertTrue(shown.disabled("hypothesis-threshold-value"), "without a security there is nothing to measure");
        assertEquals("Demo Soft AG", onFx(() -> shown.node("hypothesis-take", Button.class).getText()));
        shown.press("hypothesis-take");
        assertEquals(List.of("Demo Soft AG"), shown.names("hypothesis-securities"));
        assertFalse(onFx(() -> shown.node("hypothesis-take", Button.class).isVisible()), "what is chosen is not offered again");
        assertEquals("fällt um mehr als", onFx(() -> shown.node("hypothesis-threshold-measure", MenuButton.class).getText()), "rising prices are refuted by falling ones");
        // A country is found by a part of its name.
        onFx(() -> {
            SearchableChoice country = shown.node("hypothesis-countries", SearchableChoice.class);
            country.open();
            country.textField().setText("deutsch");
            country.textField().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            shown.node("hypothesis-threshold-value", TextField.class).setText("12");
            shown.node("hypothesis-threshold-value", TextField.class).fireEvent(new javafx.event.ActionEvent());
            return null;
        });
        assertEquals(List.of("Deutschland"), shown.names("hypothesis-chosen-countries"));
        assertEquals(List.of("Demo Soft AG fällt um mehr als 12 %"), shown.lines());
        onFx(() -> {
            shown.window.getScene().getRoot().applyCss();
            UiPreview.write(shown.window.getScene().getRoot(), "hypothese-neu");
            return null;
        });
        shown.press("hypothesis-save");
        Hypothesis saved = shown.result();
        assertEquals("", saved.id());
        assertEquals(Hypothesis.Direction.RISING, saved.direction());
        assertEquals(List.of("DE"), saved.countries());
        assertEquals(List.of(new Hypothesis.Security("DE0000000002", "DEMO-S", "Demo Soft AG")), saved.instruments());
        Threshold threshold = Threshold.parse(saved.refutation().getFirst(), saved.instruments()).orElseThrow();
        assertTrue(threshold.metBy(-12.5));
        assertFalse(threshold.metBy(-11));
    }

    @Test void whereSeveralSharesMayBeBehindAWarrantTheUserSaysWhichOne() throws Exception {
        Links links = new Links(ProductLink.searching(CALL).between(List.of(SOFT, OTHER)));
        Shown shown = open(null, CALL, links);
        assertEquals("Demo Call 26", onFx(() -> shown.node("hypothesis-take", Button.class).getText()));
        assertFalse(shown.visible("hypothesis-asking"), "nobody has asked for it yet");
        shown.press("hypothesis-take");
        assertEquals(List.of(), shown.names("hypothesis-securities"), "a hypothesis is about a company, and which one is not known");
        assertTrue(shown.visible("hypothesis-asking"));
        assertEquals("Worauf bezieht sich der Schein „Demo Call 26“?", onFx(() -> shown.node("hypothesis-asking", Label.class).getText()));
        ComboBox<?> choice = shown.node("hypothesis-underlying-choice", ComboBox.class);
        assertEquals(List.of(SOFT, OTHER), onFx(() -> List.copyOf(choice.getItems())));
        onFx(() -> {
            shown.window.getScene().getRoot().applyCss();
            UiPreview.write(shown.window.getScene().getRoot(), "hypothese-basiswert-metal");
            Theme.DARK.apply(shown.window.getScene());
            shown.window.getScene().getRoot().applyCss();
            UiPreview.write(shown.window.getScene().getRoot(), "hypothese-basiswert-dark");
            choice.getSelectionModel().select(1);
            return null;
        });
        await("the share", () -> shown.names("hypothesis-securities").equals(List.of("Demo Soft Holding AG")));
        assertFalse(shown.visible("hypothesis-asking"), "it is answered");
        assertFalse(shown.visible("hypothesis-take"), "what is chosen is not offered again");
        onFx(() -> {
            shown.node("hypothesis-name", TextField.class).setText("Softwarehäuser holen auf");
            return null;
        });
        shown.press("hypothesis-save");
        assertEquals(List.of(new Hypothesis.Security("DE0000000003", "DEMO-O", "Demo Soft Holding AG")), shown.result().instruments());
        await("nobody listens any more", links.listeners::isEmpty);
    }

    @Test void whatIsFoundOutWhileTheUserIsAskedAnswersTheQuestion() throws Exception {
        Links links = new Links(ProductLink.searching(CALL));
        worker = task -> Thread.ofVirtual().start(task);
        Shown shown = open(null, CALL, links);
        shown.press("hypothesis-take");
        assertEquals("Basiswert von „Demo Call 26“ wird gesucht …", onFx(() -> shown.node("hypothesis-asking", Label.class).getText()), "a click is answered at once");
        assertFalse(shown.visible("hypothesis-underlying-search"));
        onFx(() -> {
            shown.node("hypothesis-reason", TextArea.class).requestFocus();
            return null;
        });
        links.patience.countDown();
        await("the question", () -> shown.visible("hypothesis-underlying-search"));
        assertEquals("Worauf bezieht sich der Schein „Demo Call 26“?", onFx(() -> shown.node("hypothesis-asking", Label.class).getText()));
        assertTrue(onFx(() -> shown.node("hypothesis-reason", TextArea.class).isFocused()), "whoever goes on writing meanwhile is not interrupted");
        assertEquals(List.of(), shown.names("hypothesis-securities"));
        links.tell(ProductLink.searching(CALL).between(List.of(SOFT, OTHER)));
        await("the two", () -> shown.visible("hypothesis-underlying-choice") && !shown.visible("hypothesis-underlying-search"));
        links.tell(ProductLink.searching(CALL).to(SOFT, Optional.empty()));
        await("the share", () -> shown.names("hypothesis-securities").equals(List.of("Demo Soft AG")));
        assertFalse(shown.visible("hypothesis-asking"));
    }

    @Test void whoeverTakesASecondWarrantBeforeTheFirstIsPlacedIsAskedAboutBoth() throws Exception {
        List<Instrument> several = List.of(SOFT, OTHER);
        Links links = new Links(ProductLink.searching(CALL), ProductLink.searching(PUT).between(several));
        CountDownLatch over = new CountDownLatch(1);
        worker = task -> Thread.ofVirtual().start(() -> {
            task.run();
            if (links.patience.getCount() == 0) over.countDown();
        });
        Shown shown = open(null, CALL, links);
        shown.press("hypothesis-take");
        onFx(() -> {
            TextField search = shown.node("hypothesis-search", TextField.class);
            search.requestFocus();
            search.setText("DEMO05");
            search.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        await("the question about the second", () -> shown.asks("Worauf bezieht sich der Schein „Demo Put 26“?"));

        links.told.put(CALL.id(), ProductLink.searching(CALL).between(several));
        links.patience.countDown();
        assertTrue(over.await(10, TimeUnit.SECONDS), "the first has been looked up");
        assertTrue(shown.asks("Worauf bezieht sich der Schein „Demo Put 26“?"), "what the user is answering is not taken away");
        shown.choose(1);
        await("the question about the first", () -> shown.asks("Worauf bezieht sich der Schein „Demo Call 26“?"));
        assertEquals(List.of("Demo Soft Holding AG"), shown.names("hypothesis-securities"));
        // Both belong to the same share, so the same answer has to be possible again.
        shown.choose(1);
        await("nothing left to ask", () -> !shown.visible("hypothesis-asking"));
        assertEquals("Demo Soft Holding AG", links.find(CALL).subject().name());
        assertEquals(List.of("Demo Soft Holding AG"), shown.names("hypothesis-securities"), "one company, however many warrants there are");
        assertTrue(onFx(() -> shown.node("hypothesis-search", TextField.class).isFocused()), "the next one can be typed at once");
    }

    @Test void whatTheUserHasTakenAwayDoesNotComeBack() throws Exception {
        Links links = new Links(ProductLink.searching(CALL));
        CountDownLatch over = new CountDownLatch(1);
        worker = task -> Thread.ofVirtual().start(() -> {
            task.run();
            if (links.patience.getCount() == 0) over.countDown();
        });
        Shown shown = open(null, CALL, links);
        shown.press("hypothesis-take");
        links.tell(ProductLink.searching(CALL).to(SOFT, Optional.empty()));
        await("the share", () -> shown.names("hypothesis-securities").equals(List.of("Demo Soft AG")));
        onFx(() -> {
            ((Button) shown.node("hypothesis-securities", Node.class).lookup(".chosen .icon-button")).fire();
            return null;
        });
        assertEquals(List.of(), shown.names("hypothesis-securities"));
        links.patience.countDown();
        assertTrue(over.await(10, TimeUnit.SECONDS), "it has been looked up");
        assertEquals(List.of(), shown.names("hypothesis-securities"), "the answer had been there before");
    }

    // ── The open dialog ─────────────────────────────────────────

    private final class Shown {
        private final Optional<Hypothesis>[] answer;
        private final Window window;

        Shown(Optional<Hypothesis>[] answer, Window window) {
            this.answer = answer;
            this.window = window;
        }

        <T> T node(String id, Class<T> type) {
            return type.cast(window.getScene().getRoot().lookup("#" + id));
        }

        boolean disabled(String id) throws Exception {
            return onFx(() -> node(id, Node.class).isDisable());
        }

        boolean visible(String id) throws Exception {
            return onFx(() -> {
                Node shown = node(id, Node.class);
                return shown != null && Ui.inSight(shown);
            });
        }

        void press(String id) throws Exception {
            onFx(() -> {
                node(id, Button.class).fire();
                return null;
            });
        }

        /** Whether this is what the user is asked right now. */
        boolean asks(String question) throws Exception {
            return visible("hypothesis-asking") && visible("hypothesis-underlying-choice") && question.equals(onFx(() -> node("hypothesis-asking", Label.class).getText()));
        }

        /** One of the shares a warrant may refer to. */
        void choose(int at) throws Exception {
            onFx(() -> {
                node("hypothesis-underlying-choice", ComboBox.class).getSelectionModel().select(at);
                return null;
            });
        }

        List<String> names(String id) throws Exception {
            return onFx(() -> node(id, Node.class).lookupAll(".chosen").stream().map(chip -> ((Label) chip.lookup(".label")).getText()).toList());
        }

        List<String> lines() throws Exception {
            return onFx(() -> window.getScene().getRoot().lookup(".chosen-lines").lookupAll(".chosen").stream().map(line -> ((Label) line.lookup(".label")).getText()).toList());
        }

        Hypothesis result() throws Exception {
            for (int attempt = 0; attempt < 50 && answer[0] == null; attempt++) Thread.sleep(100);
            return answer[0].orElseThrow();
        }
    }

    /** The dialog blocks in a nested event loop until it is closed; the test reaches it through later tasks. */
    private Shown open(Hypothesis current, Instrument focus) throws Exception {
        return open(current, focus, ProductLinks.none());
    }

    private Shown open(Hypothesis current, Instrument focus, ProductLinks links) throws Exception {
        ResearchServices services = new ResearchServices();
        services.provide(ProductLinks.class, links);
        DesktopContext context = new DesktopContext(overview, null, null, null, null, null, null, worker, null, null, null, null, null, null, null, null, null, null, services);
        @SuppressWarnings("unchecked")
        Optional<Hypothesis>[] answer = new Optional[1];
        Platform.runLater(() -> answer[0] = HypothesisDialog.ask(null, insights, context, current, focus));
        for (int attempt = 0; attempt < 50; attempt++) {
            Thread.sleep(100);
            Window window = onFx(() -> Window.getWindows().stream().filter(Window::isShowing).filter(candidate -> candidate.getScene().getRoot().lookup("#hypothesis-save") != null).findFirst().orElse(null));
            if (window != null) return new Shown(answer, window);
        }
        throw new AssertionError("the dialog did not open");
    }
}
