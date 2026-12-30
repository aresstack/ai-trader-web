package demo.ui.fx.research.insight;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.insight.AnalysisCatalog;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.insight.InMemoryInsightStore;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Threshold;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The area of the hypotheses over an invented stock of data and a model of its own that counts how often it is asked. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HypothesesAreaTest {
    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");
    private static final Hypothesis.Security CHIP = new Hypothesis.Security("DEMO00000001", "", "Demo Chip AG");

    @TempDir Path home;
    private final Data data = new Data();
    private final Model model = new Model();
    private final InMemoryInsightStore store = new InMemoryInsightStore();
    private volatile Instant now = NOW;
    private final Insights insights = new Insights(AnalysisCatalog.standard(), store, store, store, store, data, model, new Clock() {
        @Override public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }, "");
    private volatile Executor worker = Runnable::run;
    private WindowMemory memory;
    private HypothesesArea area;
    private Stage stage;

    /** A share that rose for months and falls since autumn, some headlines and the figures of two years. */
    private static final class Data implements Evidence {
        private final List<Bar> since = new CopyOnWriteArrayList<>();
        /** Nobody gets a price before it is open. */
        private volatile CountDownLatch gate = new CountDownLatch(0);

        private static void pass(CountDownLatch gate) {
            try {
                assertTrue(gate.await(30, TimeUnit.SECONDS));
            } catch (InterruptedException ended) {
                throw new IllegalStateException(ended);
            }
        }

        @Override public Optional<Prices> prices(Hypothesis.Security security, int sessions) {
            pass(gate);
            List<Bar> bars = new ArrayList<>();
            double close = 80;
            for (int index = 0; index < 260; index++) {
                close *= index < 200 ? 1.0015 : 0.997;
                bars.add(new Bar(LocalDate.of(2026, 12, 24).minusDays(259 - index), BigDecimal.valueOf(close).setScale(2, RoundingMode.HALF_UP), BigDecimal.valueOf(50_000 + index * 100L)));
            }
            bars.addAll(since);
            return Optional.of(new Prices("broker-daily", "Xetra", "EUR", bars));
        }

        @Override public Headlines headlines(Instant since) {
            return new Headlines("news", List.of(new NewsHeadline("1", NOW.minus(Duration.ofHours(5)), "USA verhängen neue Zölle auf Halbleiter aus China", "Demo-Agentur"),
                    new NewsHeadline("2", NOW.minus(Duration.ofDays(2)), "China prüft Sanktionen gegen US-Chipfirmen", "Demo-Agentur")), "");
        }

        @Override public Optional<SecurityFundamentals> fundamentals(String isin) {
            return Optional.of(new SecurityFundamentals(isin, "", "Demo Chip AG", NOW.minus(Duration.ofDays(3)), "Demo-Informer", "", DataAvailability.AVAILABLE, true, null, List.of(
                    figure("Umsatz", "2024", "410", "Mio. EUR"), figure("Umsatz", "2025", "472", "Mio. EUR"), figure("Gewinn je Aktie", "2024", "3.10", "EUR"), figure("Gewinn je Aktie", "2025", "2.65", "EUR")), List.of(), null));
        }

        private static FundamentalFigure figure(String name, String year, String value, String unit) {
            return new FundamentalFigure(name, year, new BigDecimal(value), unit, FundamentalFigure.Kind.HISTORICAL, null);
        }
    }

    private static final class Model implements InsightModel {
        private volatile String obstacle = "", trouble = "";
        private volatile int asked, priced;
        /** Nobody gets to know the price before it is open. */
        private volatile CountDownLatch gate = new CountDownLatch(0);
        private volatile boolean priceless;

        @Override public boolean available() {
            return true;
        }

        @Override public Price price(String brief, String material) {
            Data.pass(gate);
            priced++;
            if (priceless) throw new IllegalStateException("Die Preisliste ist nicht zu lesen.");
            return new Price("höchstens 2 US-Cent", obstacle);
        }

        @Override public String conclude(String brief, String material) {
            asked++;
            if (!trouble.isEmpty()) throw new IllegalStateException(trouble);
            return "Bisherige Bilanz: Der Kurs fällt seit Oktober, das passt zur Hypothese.\n\nWas dagegen spricht: Der Umsatz wächst noch.";
        }
    }

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of the same process has started it.
        }
        memory = new WindowMemory(new VersionedJsonFile(home.resolve("window.json"), 1, "1.0.0", null), Runnable::run);
        onFx(() -> {
            stage = new Stage();
            show();
            return null;
        });
    }

    private void show() {
        DesktopContext context = new DesktopContext(null, null, null, null, null, null, null, task -> worker.execute(task));
        area = new HypothesesArea(insights, context, null, memory);
        stage.setScene(new Scene(area, 1180, 860));
        Theme.DARK.apply(stage.getScene());
        stage.show();
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            area.close();
            stage.close();
            return null;
        });
    }

    @Test void withoutAnyThePageSaysWhatOneIsAndOffersToStateOne() throws Exception {
        await("the page", () -> onFx(() -> texts("hypothesis-empty").contains("Stell eine Vermutung auf")));
        assertFalse(onFx(() -> node("hypothesis-renew", Node.class).isVisible()), "nothing to renew");
        assertFalse(onFx(() -> node("hypothesis-trouble", Node.class).isVisible()), "nothing is wrong");
        assertEquals("Hypothesen", onFx(() -> node("hypothesis-title", Label.class).getText()));
    }

    @Test void lookingAtOneBringsItUpToDateAndCostsNothing() throws Exception {
        Hypothesis stated = insights.save(tariffs(List.of(new Threshold(CHIP, Threshold.Measure.PRICE, true, new BigDecimal("110")).wording(), "Die Zölle werden ausgesetzt")));
        await("the prices since", () -> onFx(() -> texts("hypothesis-courses").contains("wie erwartet")));
        assertEquals(0, model.asked, "nobody was asked for money");
        assertEquals(stated.title(), onFx(() -> node("hypothesis-title", Label.class).getText()));
        assertTrue(onFx(() -> node("hypothesis-meta", Label.class).getText()).startsWith("Erwartet werden fallende Kurse · bis "));
        String against = onFx(() -> texts("hypothesis-against"));
        assertTrue(against.contains("Umsatz"), "growing sales speak against falling prices: " + against);
        assertTrue(onFx(() -> texts("hypothesis-refuted")).contains("Demo Chip AG schließt über 110,00 €\nNicht eingetreten"));
        assertTrue(onFx(() -> texts("hypothesis-refuted")).contains("Die Zölle werden ausgesetzt\nSelbst zu prüfen"));
        assertTrue(onFx(() -> texts("hypothesis-list")).contains("Fallende Kurse · wie erwartet"));
        picture("hypothesen");

        // What is unfolded stays unfolded when new data comes in.
        ButtonBase first = onFx(() -> (ButtonBase) node("hypothesis-sheets", Node.class).lookup(".fold-head .icon-button"));
        onFx(() -> {
            first.fire();
            return null;
        });
        assertTrue(onFx(() -> texts("hypothesis-sheets")).contains("USA verhängen neue Zölle auf Halbleiter aus China"));
        data.since.add(new Evidence.Bar(LocalDate.of(2026, 12, 28), new BigDecimal("80.10"), BigDecimal.TEN));
        choose("hypothesis-renew", "Aus Daten");
        await("new data", () -> onFx(() -> insights.page(stated).sheets().getFirst().report().version() > 1));
        await("unfolded again", () -> onFx(() -> texts("hypothesis-sheets").contains("USA verhängen neue Zölle auf Halbleiter aus China")));
        assertEquals(0, model.asked);
    }

    @Test void whilePricesAreOnTheirWayThePageSaysSo() throws Exception {
        worker = task -> Thread.ofVirtual().start(task);
        data.gate = new CountDownLatch(1);
        insights.save(tariffs(List.of(new Threshold(CHIP, Threshold.Measure.PRICE, true, new BigDecimal("110")).wording())));
        await("that they are fetched", () -> onFx(() -> texts("hypothesis-courses").contains("Kurse werden geholt …")));
        assertTrue(onFx(() -> texts("hypothesis-refuted")).contains("Wird geprüft …"));
        assertTrue(onFx(() -> node("hypothesis-meta", Label.class).getText()).startsWith("Kurse, Kennzahlen und Nachrichten werden geholt"));
        data.gate.countDown();
        await("the prices", () -> onFx(() -> texts("hypothesis-courses").contains("wie erwartet")));
        assertTrue(onFx(() -> texts("hypothesis-refuted")).contains("Nicht eingetreten"));
    }

    @Test void theAdvisorsAreAskedOnlyOnTheClickThatNamesThePrice() throws Exception {
        insights.save(tariffs(List.of()));
        await("the page", () -> onFx(() -> texts("hypothesis-courses").contains("wie erwartet")));
        assertTrue(onFx(() -> area.lookup("#hypothesis-assessment") == null));
        MenuItem ask = entry("hypothesis-renew", "Mit Einschätzung der Berater");
        assertEquals("Mit Einschätzung der Berater, höchstens 2 US-Cent", ask.getText());
        onFx(() -> {
            ask.fire();
            return null;
        });
        await("the assessment", () -> onFx(() -> texts("hypothesis-assessment").contains("Der Kurs fällt seit Oktober")));
        assertEquals(1, model.asked);
        assertTrue(onFx(() -> texts("hypothesis-assessment")).contains("Was dagegen spricht"));

        model.trouble = "Das Guthaben ist aufgebraucht.";
        choose("hypothesis-renew", "Mit Einschätzung der Berater");
        await("why there is none", () -> onFx(() -> node("hypothesis-trouble", Label.class).isVisible() && node("hypothesis-trouble", Label.class).getText().contains("Das Guthaben ist aufgebraucht.")));
        assertTrue(onFx(() -> texts("hypothesis-assessment")).contains("Der Kurs fällt seit Oktober"), "the one there was stays");

        model.obstacle = "Die Berater haben kein Guthaben.";
        MenuItem broke = entry("hypothesis-renew", "Mit Einschätzung der Berater");
        assertTrue(broke.isDisable(), "what cannot be done is greyed out");
        assertEquals("Die Berater haben kein Guthaben.", MenuTips.of(broke));
    }

    @Test void whatCostsSomethingCanBeChosenOnlyWhileItsPriceStandsThere() throws Exception {
        Hypothesis first = insights.save(tariffs(List.of())), second = insights.save(new Hypothesis("", 0, "Künstliche Intelligenz hilft Softwarehäusern", "", Hypothesis.Direction.RISING,
                List.of(), List.of(), List.of(), "", List.of(), Hypothesis.State.OPEN, Hypothesis.Origin.MANUAL, NOW));
        await("both", () -> onFx(() -> node("hypothesis-list", ListView.class).getItems().size() == 2));
        choose(first);
        await("the page", () -> onFx(() -> texts("hypothesis-courses").contains("wie erwartet")));
        MenuButton menu = onFx(() -> node("hypothesis-renew", MenuButton.class));
        MenuItem ask = onFx(() -> menu.getItems().getLast());
        assertTrue(onFx(ask::isDisable), "nobody has looked up its price yet");
        assertFalse(onFx(() -> menu.getItems().getFirst().isDisable()), "what costs nothing waits for nothing");

        worker = task -> Thread.ofVirtual().start(task);
        model.gate = new CountDownLatch(1);
        unfold(menu);
        assertEquals("Mit Einschätzung der Berater, Preis wird ermittelt …", onFx(ask::getText));
        assertTrue(onFx(ask::isDisable), "a click now would be paid for at an unknown price");
        model.gate.countDown();
        await("the price", () -> onFx(() -> ask.getText().equals("Mit Einschätzung der Berater, höchstens 2 US-Cent") && !ask.isDisable()));

        // Asked for one hypothesis and answered when another one is on the page: that is not its price.
        model.gate = new CountDownLatch(1);
        int before = model.priced;
        unfold(menu);
        choose(second);
        assertTrue(onFx(ask::isDisable), "the price of another one is none");
        model.gate.countDown();
        await("the late answer", () -> model.priced > before);
        onFx(() -> null);
        assertEquals("Mit Einschätzung der Berater", onFx(ask::getText));
        assertTrue(onFx(ask::isDisable));

        model.priceless = true;
        unfold(menu);
        await("that nobody knows", () -> onFx(() -> ask.getText().equals("Mit Einschätzung der Berater") && MenuTips.of(ask).startsWith("Was das kostet, lässt sich gerade nicht feststellen.")));
        assertTrue(onFx(ask::isDisable));
        assertEquals(0, model.asked);
    }

    @Test void theUserSaysWhatBecameOfItAndTheWindowRemembersWhatWasRead() throws Exception {
        Hypothesis first = insights.save(tariffs(List.of())), second = insights.save(new Hypothesis("", 0, "Künstliche Intelligenz hilft Softwarehäusern", "", Hypothesis.Direction.RISING,
                List.of(), List.of(), List.of(), "", List.of(), Hypothesis.State.OPEN, Hypothesis.Origin.MANUAL, NOW));
        await("both", () -> onFx(() -> node("hypothesis-list", ListView.class).getItems().size() == 2));
        choose(second);
        assertEquals(second.title(), onFx(() -> node("hypothesis-title", Label.class).getText()));
        assertTrue(onFx(() -> texts("hypothesis-courses")).contains("Es ist noch kein Wertpapier dabei"));
        assertTrue(onFx(() -> texts("hypothesis-refuted")).contains("noch nicht festgelegt"));
        choose("hypothesis-state", "Widerlegt");
        await("stored", () -> insights.hypothesis(second.id()).orElseThrow().state() == Hypothesis.State.REFUTED);
        await("told in the list", () -> onFx(() -> texts("hypothesis-list").contains("Widerlegt")));
        assertEquals(second.title(), onFx(() -> node("hypothesis-title", Label.class).getText()), "it stays on the page although the open one stands first now");
        onFx(() -> {
            area.close();
            show();
            return null;
        });
        await("the one that was read last", () -> onFx(() -> node("hypothesis-title", Label.class).getText().equals(second.title())));
        assertFalse(first.id().equals(second.id()));
    }

    @Test void theHourlyRoundTellsOnceWhatHasRefutedOne() throws Exception {
        Hypothesis stated = insights.save(tariffs(List.of(new Threshold(CHIP, Threshold.Measure.PRICE, true, new BigDecimal("150")).wording())));
        List<Notice> told = new ArrayList<>();
        try (InsightUpkeep upkeep = new InsightUpkeep(insights, home.resolve("upkeep.txt"), (page, criterion) -> told.add(InsightFeature.refuted(page, criterion, now, null)))) {
            assertFalse(upkeep.on(), "off until somebody switches it on");
            upkeep.upkeep();
            assertEquals(List.of(), told);
            now = NOW.plus(Duration.ofDays(2));
            data.since.add(new Evidence.Bar(LocalDate.of(2026, 12, 29), new BigDecimal("152.40"), BigDecimal.TEN));
            upkeep.upkeep();
            assertEquals(1, told.size());
            assertEquals("Spricht gegen „Zölle treffen Chipwerte“", told.getFirst().title());
            assertEquals("Demo Chip AG schließt über 150,00 €: eingetreten am 29. Dezember bei 152,40 €.", told.getFirst().text());
            now = NOW.plus(Duration.ofDays(4));
            upkeep.upkeep();
            assertEquals(1, told.size(), "nobody is told the same twice");
        }
        assertEquals(0, model.asked, "a round costs nothing");
        await("marked in the list", () -> onFx(() -> texts("hypothesis-list").contains("Ein Kriterium dagegen ist eingetreten")));
        assertTrue(onFx(() -> texts("hypothesis-refuted")).contains("Eingetreten am 29. Dezember bei 152,40 €"));
        assertEquals(Hypothesis.State.OPEN, insights.hypothesis(stated.id()).orElseThrow().state(), "only the user says what became of it");
    }

    // ── What is on the page ─────────────────────────────────────

    private static Hypothesis tariffs(List<String> refutation) {
        return new Hypothesis("", 0, "Zölle treffen Chipwerte", "Neue US-Zölle belasten Halbleiterhersteller mit Absatz in China.", Hypothesis.Direction.FALLING, List.of("US", "CN"),
                List.of("Halbleiter"), List.of(CHIP), "6 Monate", refutation, Hypothesis.State.OPEN, Hypothesis.Origin.MANUAL, NOW.minus(Duration.ofDays(60)));
    }

    private <T> T node(String id, Class<T> type) {
        return type.cast(area.lookup("#" + id));
    }

    /** All words inside, one label below the other; empty while it is not there. */
    private String texts(String id) {
        area.applyCss();
        area.layout();
        Node node = area.lookup("#" + id);
        return node == null ? "" : node.lookupAll(".label").stream().filter(Label.class::isInstance).map(label -> ((Label) label).getText()).collect(Collectors.joining("\n"));
    }

    private MenuItem entry(String menu, String begins) throws Exception {
        MenuButton button = onFx(() -> node(menu, MenuButton.class));
        await(menu + " is ready", () -> onFx(() -> !button.isDisabled()));
        onFx(() -> {
            button.show();
            return null;
        });
        // The price is asked for when the menu opens.
        Callable<MenuItem> found = () -> button.getItems().stream().filter(item -> item.getText().startsWith(begins)).findFirst().orElseThrow();
        onFx(() -> null);
        MenuItem item = onFx(found);
        onFx(() -> {
            button.hide();
            return null;
        });
        return item;
    }

    private static void unfold(MenuButton menu) throws Exception {
        onFx(() -> {
            menu.show();
            menu.hide();
            return null;
        });
    }

    private void choose(Hypothesis hypothesis) throws Exception {
        onFx(() -> {
            area.choose(hypothesis.id());
            return null;
        });
    }

    private void choose(String menu, String begins) throws Exception {
        MenuItem item = entry(menu, begins);
        onFx(() -> {
            item.fire();
            return null;
        });
    }

    private void picture(String name) throws Exception {
        onFx(() -> {
            UiPreview.write(area, name + "-dark");
            Theme.METAL.apply(stage.getScene());
            area.applyCss();
            UiPreview.write(area, name + "-metal");
            return null;
        });
    }
}
