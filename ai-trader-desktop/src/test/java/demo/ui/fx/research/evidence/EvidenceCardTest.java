package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The card "Trefferquote" as the user opens and uses it; every figure is invented. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EvidenceCardTest {
    private static final String HAMMER = EvidenceIds.pattern("hammer");
    private static final Situation FALLING = new Situation(Situation.Market.US, Situation.Trend.DOWN, Situation.Phase.FALLING);
    private static final Situation DOWN = new Situation(Situation.Market.US, Situation.Trend.DOWN, Situation.Phase.ANY);

    private final Book book = new Book();
    private final ResearchServices services = new ResearchServices();

    @Test void theCardStartsWithTheShareAndFollowsWhatTheUserClicks() throws Exception {
        services.provide(Evidence.class, book);
        book.write(HAMMER, FALLING, 12);
        book.write(HAMMER, DOWN, 214);
        book.write(HAMMER, Situation.ANY, 2412);
        onFx(() -> {
            StackPane owner = new StackPane(new Label("Chart"));
            Stage stage = stage(owner);
            Popup popup = null;
            try {
                MenuItem entry = EvidenceCard.menuItem(services, owner, HAMMER, "XX0000000001");
                assertFalse(entry.isDisable());
                assertTrue(EvidenceCard.menuItem(new ResearchServices(), owner, HAMMER, "").isDisable(), "greyed out without the service");
                assertTrue(EvidenceCard.menuItem(services, owner, "pattern/unknown", "").isDisable(), "greyed out for what is not measured");
                ContextMenu menu = new ContextMenu(entry);
                menu.show(owner, stage.getX() + 40, stage.getY() + 40);
                entry.fire();
                menu.hide();
                EvidenceCard card = shownCard();
                popup = (Popup) card.getScene().getWindow();
                assertTrue(popup.isAutoHide());
                // Without a window manager the focus wanders about; the card has to stay for the pictures.
                popup.setAutoHide(false);

                // The share's own situation has too few cases, so the next wider one is shown and named.
                assertEquals("Hammer", text(card, "#evidence-title"));
                @SuppressWarnings("unchecked") var situations = (CompactComboBox<Situation>) card.lookup("#evidence-situation");
                assertEquals(DOWN, situations.getValue());
                assertEquals("Nach zehn Handelstagen kein messbarer Vorteil", text(card, "#evidence-verdict"));
                assertEquals("In 214 Fällen im Mittel +1,1 % (sonst +0,6 %), in 54 % höher (sonst 52 %).", text(card, "#evidence-sentence"));

                // A click on another number of days puts it into the sentence; the arrow keys do the same.
                click(card.lookup("#evidence-days-20"));
                assertEquals("Nach 20 Handelstagen messbar besser als sonst", text(card, "#evidence-verdict"));
                assertEquals(20, card.shown().orElseThrow().days());
                assertTrue(card.lookup("#evidence-days-20").getPseudoClassStates().contains(PseudoClass.getPseudoClass("chosen")));
                key(card, KeyCode.RIGHT);
                assertEquals(60, card.shown().orElseThrow().days());
                key(card, KeyCode.RIGHT);
                assertEquals(60, card.shown().orElseThrow().days(), "there is nothing after the last one");
                key(card, KeyCode.LEFT);

                situations.setValue(Situation.ANY);
                assertTrue(text(card, "#evidence-sentence").startsWith("In 2.412 Fällen im Mittel +2,9 %"), text(card, "#evidence-sentence"));
                // New results arrive while the card is open: the user's choices stay.
                book.write(HAMMER, Situation.ANY, 2413);
                book.tell();
                return new Object[]{stage, popup, card};
            } catch (Throwable failure) {
                if (popup != null) popup.hide();
                stage.close();
                throw failure;
            }
        }, parts -> {
            Stage stage = (Stage) parts[0];
            Popup popup = (Popup) parts[1];
            EvidenceCard card = (EvidenceCard) parts[2];
            try {
                assertTrue(text(card, "#evidence-sentence").startsWith("In 2.413 Fällen im Mittel +2,9 %"), text(card, "#evidence-sentence"));
                assertEquals(card.getHeight(), ((Region) card.getScene().getRoot()).getHeight(), 1, "no empty room below the card");
                AdvisorAttachment question = card.attachment();
                assertEquals("Signal", question.kind());
                assertTrue(question.details().contains("Kennung " + HAMMER) && question.details().contains("2.413 Fällen"), question.details());
                assertFalse(demo.ui.fx.assistant.Suggestions.about(List.of(question)).isEmpty(), "there are questions for it");
            } catch (Throwable failure) {
                popup.hide();
                stage.close();
                throw failure;
            }
        });
        // A picture of each theme for the eye, once the new colours are applied.
        for (Theme theme : Theme.values()) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                return null;
            }, parts -> { });
            Thread.sleep(250);
            onFx(() -> {
                UiPreview.write(shownCard(), "trefferquote-" + theme.name().toLowerCase(java.util.Locale.ROOT) + ".png");
                return null;
            }, parts -> { });
        }
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            List.copyOf(javafx.stage.Window.getWindows()).forEach(javafx.stage.Window::hide);
            return null;
        }, parts -> {
            assertEquals(0, book.listeners.size(), "a closed card is no longer told");
        });
    }

    @Test void whoTradesWarrantsAlsoReadsWhatOneHadMadeOfIt() throws Exception {
        services.provide(Evidence.class, book);
        book.warrants = true;
        book.write(HAMMER, Situation.ANY, 300);
        onFx(() -> {
            StackPane owner = new StackPane(new Label("Chart"));
            Stage stage = stage(owner);
            Popup popup = EvidenceCard.open(services, owner, HAMMER, null).orElseThrow();
            popup.setAutoHide(false);
            EvidenceCard card = (EvidenceCard) popup.getContent().get(0);
            assertEquals("Mit einem Optionsschein im Mittel +2 % (sonst -1 %), in 44 % mit Gewinn (sonst 41 %).", text(card, "#evidence-warrant"));
            assertEquals(List.of("-5 %", "-2 %", "+2 %", "-1 %", "-9 %"), row(card, 8));
            assertEquals(List.of("-3 %", "-3 %", "-1 %", "-6 %", "+3 %"), row(card, 9));
            assertEquals("Nach zehn Handelstagen kein messbarer Vorteil", text(card, "#evidence-verdict"));
            click(card.lookup("#evidence-days-20"));
            assertEquals("Nach 20 Handelstagen messbar besser als sonst, für einen Optionsschein zu wenig", text(card, "#evidence-verdict"));
            assertTrue(card.attachment().details().contains("Mit einem Optionsschein im Mittel -1 %"), card.attachment().details());
            return new Object[]{stage, popup, card};
        }, parts -> {
            EvidenceCard card = (EvidenceCard) parts[2];
            assertEquals(card.getHeight(), ((Region) card.getScene().getRoot()).getHeight(), 1, "no empty room below the card");
        });
        for (Theme theme : Theme.values()) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                return null;
            }, parts -> { });
            Thread.sleep(250);
            onFx(() -> {
                UiPreview.write(shownCard(), "trefferquote-optionsschein-" + theme.name().toLowerCase(java.util.Locale.ROOT) + ".png");
                return null;
            }, parts -> { });
        }
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            List.copyOf(javafx.stage.Window.getWindows()).forEach(javafx.stage.Window::hide);
            // Somebody who buys shares only is not bothered with it.
            services.provide(TraderProfiles.class, new TraderProfiles(new TraderProfiles.Store() {
                @Override public Optional<TraderProfile> load() {
                    return Optional.of(TraderProfile.standard().withProducts(List.of(TraderProfile.Product.SHARE)));
                }

                @Override public void save(TraderProfile profile) {
                }
            }, Runnable::run));
            StackPane owner = new StackPane(new Label("Chart"));
            Stage stage = stage(owner);
            Popup popup = EvidenceCard.open(services, owner, HAMMER, null).orElseThrow();
            EvidenceCard card = (EvidenceCard) popup.getContent().get(0);
            assertFalse(card.lookup("#evidence-warrant").isVisible());
            assertEquals(List.of(), row(card, 8));
            click(card.lookup("#evidence-days-20"));
            assertEquals("Nach 20 Handelstagen messbar besser als sonst", text(card, "#evidence-verdict"));
            popup.hide();
            stage.close();
            return null;
        }, parts -> { });
    }

    /** The figures of one row of the table, for one number of trading days after the other. */
    private static List<String> row(EvidenceCard card, int row) {
        return card.lookupAll(".evidence-figure").stream().filter(node -> javafx.scene.layout.GridPane.getRowIndex(node) == row)
                .sorted(java.util.Comparator.comparing(javafx.scene.layout.GridPane::getColumnIndex)).map(node -> ((Label) node).getText()).toList();
    }

    @Test void withTooFewCasesTheCardSaysSoWithoutATableOfDashes() throws Exception {
        services.provide(Evidence.class, book);
        book.write(HAMMER, Situation.ANY, 15);
        onFx(() -> {
            StackPane owner = new StackPane(new Label("Chart"));
            Stage stage = stage(owner);
            Popup popup = EvidenceCard.open(services, owner, HAMMER, null).orElseThrow();
            popup.setAutoHide(false);
            return new Object[]{stage, popup, popup.getContent().get(0)};
        }, parts -> {
            EvidenceCard card = (EvidenceCard) parts[2];
            assertEquals("Noch keine Aussage möglich", text(card, "#evidence-verdict"));
            assertEquals("Bisher nur 15 Fälle, das sind zu wenige für eine Aussage.", text(card, "#evidence-sentence"));
            assertFalse(card.lookup(".evidence-table").isVisible());
            assertEquals(card.getHeight(), ((Region) card.getScene().getRoot()).getHeight(), 1, "no empty room below the card");
            UiPreview.write(card, "trefferquote-zu-wenige-faelle.png");
            book.write(HAMMER, Situation.ANY, 300);
            book.tell();
        });
        onFx(() -> new Object[]{shownCard()}, parts -> {
            EvidenceCard card = (EvidenceCard) parts[0];
            assertTrue(card.lookup(".evidence-table").isVisible(), "with enough cases the table is back");
            assertEquals(card.getHeight(), ((Region) card.getScene().getRoot()).getHeight(), 1, "the popup grows with the card");
            List.copyOf(javafx.stage.Window.getWindows()).forEach(javafx.stage.Window::hide);
        });
    }

    @Test void withoutFiguresTheCardSaysWhyAndFillsAsSoonAsTheyArrive() throws Exception {
        services.provide(Evidence.class, book);
        book.status = new EvidenceStatus(EvidenceStatus.State.MEASURING, 12, 72, 0, null, null, "");
        onFx(() -> {
            StackPane owner = new StackPane(new Label("Chart"));
            Stage stage = stage(owner);
            Popup popup = EvidenceCard.open(services, owner, HAMMER, null).orElseThrow();
            EvidenceCard card = (EvidenceCard) popup.getContent().get(0);
            assertTrue(card.shown().isEmpty());
            assertEquals("Die Trefferquoten werden gemessen: 12 von 72 Aktien", ((EmptyState) card.lookup("#evidence-nothing")).text());
            book.write(HAMMER, Situation.ANY, 300);
            book.tell();
            return new Object[]{stage, popup, card};
        }, parts -> {
            assertEquals(300, ((EvidenceCard) parts[2]).shown().orElseThrow().cases());
            assertFalse(((EvidenceCard) parts[2]).lookup("#evidence-nothing").isVisible());
            ((Popup) parts[1]).hide();
            ((Stage) parts[0]).close();
        });
    }

    @Test void theMeasurementStopsAndGoesOnFromTheCard() throws Exception {
        services.provide(Evidence.class, book);
        book.write(HAMMER, Situation.ANY, 300);
        onFx(() -> {
            StackPane owner = new StackPane(new Label("Chart"));
            Stage stage = stage(owner);
            Popup popup = EvidenceCard.open(services, owner, HAMMER, null).orElseThrow();
            EvidenceCard card = (EvidenceCard) popup.getContent().get(0);
            // Without a window manager the focus wanders about.
            popup.setAutoHide(false);
            assertFalse(card.lookup("#evidence-hold").getParent().isVisible(), "nothing to stop while it rests");
            book.measuring(812, 2014, true);
            return new Object[]{stage, popup, card};
        }, parts -> {
            EvidenceCard card = (EvidenceCard) parts[2];
            IconButton hold = (IconButton) card.lookup("#evidence-hold");
            assertEquals("812 von 2.014 durchsucht", text(card, "#evidence-progress"));
            assertTrue(hold.getParent().isVisible());
            assertTrue(((Label) card.lookup("#evidence-basis")).getWidth() + ((Label) card.lookup("#evidence-progress")).getWidth() + hold.getWidth() < card.getWidth());
            UiPreview.write(card, "trefferquote-wird-gemessen.png");
            hold.fire();
            assertEquals(EvidenceStatus.State.PAUSED, book.status.state());
        });
        onFx(() -> new Object[]{shownCard()}, parts -> {
            EvidenceCard card = (EvidenceCard) parts[0];
            IconButton hold = (IconButton) card.lookup("#evidence-hold");
            assertEquals("angehalten", text(card, "#evidence-progress"));
            assertEquals(Icons.PLAY, hold.icon());
            UiPreview.write(card, "trefferquote-angehalten.png");
            hold.fire();
            assertEquals(EvidenceStatus.State.MEASURING, book.status.state());
            // Without any figures yet the empty card offers the same.
            book.reports.clear();
            book.measuring(12, 72, false);
        });
        onFx(() -> new Object[]{shownCard()}, parts -> {
            press((EmptyState) ((EvidenceCard) parts[0]).lookup("#evidence-nothing"), "Anhalten");
            assertEquals(EvidenceStatus.State.PAUSED, book.status.state());
        });
        onFx(() -> new Object[]{shownCard()}, parts -> {
            EmptyState nothing = (EmptyState) ((EvidenceCard) parts[0]).lookup("#evidence-nothing");
            assertEquals("Die Messung ist angehalten.", nothing.text());
            press(nothing, "Fortsetzen");
            assertEquals(EvidenceStatus.State.MEASURING, book.status.state());
            List.copyOf(javafx.stage.Window.getWindows()).forEach(javafx.stage.Window::hide);
        });
    }

    private static void press(EmptyState empty, String action) {
        Button button = (Button) empty.lookup(".empty-action");
        assertTrue(button.isVisible());
        assertEquals(action, button.getText());
        button.fire();
    }

    // ---- the invented record ----

    private static final class Book implements Evidence {
        final Map<String, EvidenceReport> reports = new HashMap<>();
        final List<Runnable> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
        boolean warrants;
        EvidenceStatus status = new EvidenceStatus(EvidenceStatus.State.READY, 0, 0, 512, LocalDate.of(2026, 12, 29), Instant.parse("2026-12-30T05:00:00Z"), "");
        private final EvidenceSubject hammer = new EvidenceSubject(HAMMER, EvidenceFamily.CANDLE_PATTERN, "Hammer", Expectation.HIGHER,
                "Das Kerzenmuster „Hammer“ ist mit dem Tagesschluss vollständig.");

        void write(String id, Situation situation, int cases) {
            boolean few = cases < 30;
            List<Outcome> outcomes = List.of(
                    outcome(1, cases, -0.1, 49, 0.1, 51, -0.4, 0.1, few ? Verdict.TOO_FEW : Verdict.NO_DIFFERENCE),
                    outcome(5, cases, 0.5, 53, 0.3, 52, -0.3, 0.7, few ? Verdict.TOO_FEW : Verdict.NO_DIFFERENCE),
                    outcome(10, cases, 1.1, 54.2, 0.6, 51.9, -0.1, 1.1, few ? Verdict.TOO_FEW : Verdict.NO_DIFFERENCE),
                    outcome(20, cases, 2.9, 61, 1.2, 53, 0.8, 2.6, few ? Verdict.TOO_FEW : Verdict.BETTER),
                    outcome(60, cases, 1.4, 52, 3.6, 57, -3.6, -0.8, few ? Verdict.TOO_FEW : Verdict.WORSE));
            double[] means = {-4.6, -2.2, 1.7, -1.1, -9.3}, usual = {-3.4, -2.8, -0.9, -5.8, 3.2};
            List<Outcome> shown = new java.util.ArrayList<>();
            for (Outcome outcome : outcomes) {
                int place = shown.size();
                shown.add(warrants ? outcome.with(new WarrantOutcome(cases, means[place], 44, usual[place], 41)) : outcome);
            }
            reports.put(id + situation, new EvidenceReport(hammer, situation, 512, LocalDate.of(2016, 12, 1), LocalDate.of(2023, 8, 1), LocalDate.of(2026, 12, 29), 0.7, shown));
        }

        private static Outcome outcome(int days, int cases, double mean, double higher, double usual, double usualHigher, double low, double high, Verdict verdict) {
            return new Outcome(days, cases, cases, mean, mean, higher, usual, usualHigher, low, high, 0, cases / 3, 0.3, verdict);
        }

        void tell() {
            listeners.forEach(Runnable::run);
        }

        void measuring(int done, int total, boolean results) {
            state(EvidenceStatus.State.MEASURING, done, total, results, "");
        }

        private void state(EvidenceStatus.State state, int done, int total, boolean results, String message) {
            status = new EvidenceStatus(state, done, total, results ? 512 : 0, results ? LocalDate.of(2026, 12, 29) : null,
                    results ? Instant.parse("2026-12-30T05:00:00Z") : null, message);
            tell();
        }

        @Override public void pause() {
            state(EvidenceStatus.State.PAUSED, status.done(), status.total(), status.hasResults(), "Die Messung ist angehalten.");
        }

        @Override public void resume() {
            state(EvidenceStatus.State.MEASURING, status.done(), status.total(), status.hasResults(), "");
        }

        @Override public List<EvidenceSubject> subjects() {
            return List.of(hammer);
        }

        @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
            return Optional.ofNullable(reports.get(subjectId + situation));
        }

        @Override public Situation situation(String isin) {
            return FALLING;
        }

        @Override public List<SignalDay> signals(String isin, int tradingDays) {
            return List.of();
        }

        @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) {
            return List.of();
        }

        @Override public EvidenceStatus status() {
            return status;
        }

        @Override public Subscription observe(Runnable changed) {
            listeners.add(changed);
            return () -> listeners.remove(changed);
        }
    }

    // ---- the hands of the user ----

    private static Stage stage(StackPane owner) {
        Stage stage = new Stage();
        Scene scene = new Scene(owner, 640, 480);
        ThemeManager.get().style(scene);
        stage.setScene(scene);
        stage.show();
        return stage;
    }

    private static EvidenceCard shownCard() {
        return javafx.stage.Window.getWindows().stream().filter(window -> window instanceof Popup).map(window -> ((Popup) window).getContent().get(0))
                .filter(content -> content instanceof EvidenceCard).map(content -> (EvidenceCard) content).findFirst().orElseThrow();
    }

    private static String text(Node card, String id) {
        return ((Label) card.lookup(id)).getText().replace('\u00a0', ' ');
    }

    private static void click(Node node) {
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, true, false, true, null));
    }

    private static void key(Node node, KeyCode code) {
        Event.fireEvent(node, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private interface Check {
        void of(Object[] parts) throws Exception;
    }

    /** The second part runs after everything the first one put off has happened. */
    private static void onFx(Callable<Object[]> first, Check then) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        FutureTask<Object[]> task = new FutureTask<>(first);
        Platform.runLater(task);
        Object[] parts = task.get(40, TimeUnit.SECONDS);
        FutureTask<Object[]> second = new FutureTask<>(() -> {
            then.of(parts);
            return parts;
        });
        Platform.runLater(second);
        second.get(40, TimeUnit.SECONDS);
    }
}
