package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanIdea;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import demo.ui.fx.AssembledDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static demo.ui.fx.trading.FxHarness.awaitTrue;
import static demo.ui.fx.trading.FxHarness.onFx;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.enter;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.fire;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.text;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The plan window on the demo desk, used the way a person does. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TradePlanViewTest {
    private static final Map<Instrument, List<Listing>> KNOWN = Map.of(TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING));

    @TempDir Path home;

    private interface Use {
        void on(FxHarness fx, TradingDesk desk) throws Exception;
    }

    private void withDesk(Use use) throws Exception {
        try (AssembledDesk demo = AssembledDesk.demo(home); FxHarness fx = FxHarness.create(home, demo.desk(), KNOWN)) {
            fx.focus(TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING);
            use.on(fx, demo.desk());
        }
    }

    /** Open, with the prices read and the first product proposed. */
    private static TradePlanView opened(FxHarness fx, Theme theme, double width, double height) throws Exception {
        TradePlanView view = onFx(() -> new TradePlanView(fx.context, fx.workspace));
        fx.show(view, theme, width, height);
        settled(view);
        return view;
    }

    private static void settled(TradePlanView view) throws Exception {
        awaitTrue(() -> onFx(() -> !view.lookup("#plan-busy").isVisible() && !view.lookup("#plan-search-busy").isVisible() && !text(view, "#plan-pieces").isBlank()));
    }

    private static BigDecimal number(Node view, String field) {
        return TradingText.parse(text(view, field)).orElseThrow();
    }

    private static void choose(ChoiceMenu<?> menu, String entry) {
        menu.getItems().stream().filter(item -> entry.equals(item.getText())).findFirst().orElseThrow().fire();
    }

    /** Once the window has drawn what was just changed. */
    private static void picture(TradePlanView view, String name) throws Exception {
        Thread.sleep(250);
        onFx(() -> {
            UiPreview.write(view, name);
            return null;
        });
    }

    private static void close(TradePlanView view) throws Exception {
        onFx(() -> {
            view.close();
            return null;
        });
    }

    @Test void oneSentenceMakesACompletePlan() throws Exception {
        withDesk((fx, desk) -> {
            TradePlanView view = opened(fx, Theme.METAL, 1240, 820);
            onFx(() -> {
                assertEquals("Demo Industrie AG", view.editor().basis().share().name());
                BigDecimal in = number(view, "#plan-entry"), out = number(view, "#plan-stop"), goal = number(view, "#plan-target");
                assertTrue(out.compareTo(in) < 0 && in.compareTo(goal) < 0, out + " " + in + " " + goal);
                assertEquals("100", text(view, "#plan-risk"), "what one trade may lose is known from the user's profile");
                for (String figure : List.of("#plan-summary-risk", "#plan-summary-chance", "#plan-summary-even")) assertFalse(text(view, figure).isBlank(), figure);
                assertTrue(text(view, "#plan-summary-risk").startsWith("−"), text(view, "#plan-summary-risk"));

                // Without a reason nothing is kept, and the window says what is missing.
                fire(view, "#plan-save");
                assertEquals("Es fehlt noch ein Satz, warum die Aktie steigen soll.", text(view, "#plan-status"));
                assertTrue(desk.plans().plans().isEmpty());

                type(view, "#plan-idea", "Erholt sich nach dem Rückgang");
                assertEquals("", text(view, "#plan-status"));
                fire(view, "#plan-save");
                assertEquals("Gespeichert", text(view, "#plan-save"));
                assertTrue(view.lookup("#plan-save").isDisabled());
                return null;
            });
            picture(view, "trade-plan-metal.png");
            TradePlan kept = desk.plans().plans().getFirst();
            assertEquals("Erholt sich nach dem Rückgang", kept.current().thesis().event());
            PlanLevels levels = kept.current().levels().orElseThrow();
            assertEquals(Money.eur("100"), levels.maxLoss());
            assertEquals("EUR", levels.currency());
            assertEquals(1, kept.versions().size());
            close(view);
        });
    }

    /** The program's news, in the words the news window has for them. */
    @Test void reportsAreOfferedInGermanWhereThatIsKnown() throws Exception {
        withDesk((fx, desk) -> {
            Instant now = desk.environment().clock().instant();
            fx.context.research().provide(SecurityNews.class, written(report(now.minusSeconds(3_600), "Demo Industrie AG raises its outlook"),
                    report(now.minusSeconds(7_200), "Demo Industrie AG opens a plant")));
            fx.context.research().provide(NewsInGerman.class, new NewsInGerman(() -> {
                throw new AssertionError("nothing is translated for this list");
            }, known(Map.of("Demo Industrie AG raises its outlook", "Demo Industrie AG hebt den Ausblick an"), now), desk.environment().clock()));
            TradePlanView view = opened(fx, Theme.METAL, 1240, 820);
            PlanIdeaRow row = (PlanIdeaRow) view.lookup("#plan-idea").getParent().getParent();
            awaitTrue(() -> onFx(() -> !reports(row).isEmpty()));
            assertEquals(List.of("Demo Industrie AG hebt den Ausblick an", "Demo Industrie AG opens a plant"), onFx(() -> reports(row)));
            close(view);
        });
    }

    private static List<String> reports(PlanIdeaRow row) {
        return row.ideas().stream().filter(idea -> idea.kind() == PlanIdea.Kind.NEWS).map(PlanIdea::text).toList();
    }

    private static NewsEntry report(Instant time, String headline) {
        return new NewsEntry(new NewsHeadline(headline, time, headline, "Demo Wire"), List.of(), List.of(), null, null, List.of(), "en", null, null);
    }

    private static SecurityNews written(NewsEntry... entries) {
        return new SecurityNews() {
            @Override public List<NewsEntry> known(Instrument security, Instant since) { return List.of(entries); }
            @Override public Found read(Instrument security, Instant since, Effort effort) { return new Found(List.of(entries), List.of(), true); }
            @Override public Found latest(Instant since, Duration enough) { return Found.nothing(); }
            @Override public Subscription onChange(Runnable changed) { return () -> { }; }
            @Override public Subscription watch() { return () -> { }; }
        };
    }

    private static NewsInGerman.Store known(Map<String, String> german, Instant at) {
        Map<String, NewsInGerman.Kept> headlines = german.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, each -> new NewsInGerman.Kept(each.getValue(), at)));
        return new NewsInGerman.Store() {
            @Override public boolean on() { return true; }
            @Override public void on(boolean wanted) { }
            @Override public NewsInGerman.Texts load() { return new NewsInGerman.Texts(headlines, Map.of()); }
            @Override public void save(NewsInGerman.Texts texts) { }
        };
    }

    @Test void whatCannotBeDoneSaysWhy() throws Exception {
        withDesk((fx, desk) -> {
            // A program without alarms, practice account and depot, whose bank knows no warrant on this share.
            TradePlanView view = opened(fx, Theme.METAL, 1240, 820);
            onFx(() -> {
                assertEquals("Das ist nur ein Beispiel. Such im vierten Schritt ein Papier aus, das es gibt.", grey(view, "#plan-practise"));
                assertEquals(grey(view, "#plan-practise"), grey(view, "#plan-order"));
                choose((ChoiceMenu<?>) view.lookup("#plan-kind"), "Aktie");
                return null;
            });
            settled(view);
            onFx(() -> {
                assertEquals(Map.of("plan-alarms", "Kursalarme sind gerade nicht verfügbar.", "plan-practise", "Das Übungskonto ist gerade nicht verfügbar.",
                        "plan-order", "Dafür muss dein Depot bei der Bank verbunden sein."), Map.of("plan-alarms", grey(view, "#plan-alarms"),
                        "plan-practise", grey(view, "#plan-practise"), "plan-order", grey(view, "#plan-order")));
                return null;
            });
            close(view);
        });
    }

    /** The reason a greyed out button gives; its tooltip hangs on what is around it, for a disabled button shows none. */
    private static String grey(TradePlanView view, String id) {
        Node button = view.lookup(id);
        assertTrue(button.isDisabled(), id);
        Tooltip tip = (Tooltip) button.getParent().getProperties().get("javafx.scene.control.Tooltip");
        return tip.getText();
    }

    @Test void aCloserStopAllowsMorePiecesAndAnImpossibleOneIsRefused() throws Exception {
        withDesk((fx, desk) -> {
            TradePlanView view = opened(fx, Theme.DARK, 1240, 820);
            onFx(() -> {
                choose((ChoiceMenu<?>) view.lookup("#plan-kind"), "Aktie");
                return null;
            });
            settled(view);
            onFx(() -> {
                assertTrue(text(view, "#plan-summary-what").contains("Demo Industrie AG"), text(view, "#plan-summary-what"));
                enter(view, "#plan-entry", "100");
                enter(view, "#plan-stop", "95");
                BigDecimal wide = number(view, "#plan-pieces");
                enter(view, "#plan-stop", "−2 %");
                assertEquals("98,00", text(view, "#plan-stop"), "a percentage counts from the entry");
                BigDecimal close = number(view, "#plan-pieces");
                assertTrue(close.compareTo(wide) > 0, wide + " → " + close);

                enter(view, "#plan-stop", "104");
                assertEquals("Der Stopp muss unter dem Einstieg liegen.", text(view, "#plan-status"));
                assertEquals("98,00", text(view, "#plan-stop"), "the last good price stays");
                assertEquals(close, number(view, "#plan-pieces"));

                // An emptied field asks for the proposal again.
                enter(view, "#plan-stop", "");
                assertFalse(view.editor().ownStop());
                assertFalse(text(view, "#plan-stop").isBlank());
                enter(view, "#plan-stop", "95");

                // Pieces of one's own, and the way back.
                enter(view, "#plan-pieces", "7");
                assertTrue(view.editor().ownPieces());
                String small = text(view, "#plan-summary-risk");
                fire(view, "#plan-pieces-again");
                assertEquals(wide, number(view, "#plan-pieces"));
                assertFalse(small.equals(text(view, "#plan-summary-risk")));

                // A proposal is written paler, not black on dark.
                assertEquals(Color.web("#989faa"), ((Text) view.lookup("#plan-target").lookup(".text")).getFill());

                // Half the loss buys at most half as much.
                enter(view, "#plan-risk", "50");
                assertTrue(number(view, "#plan-pieces").compareTo(wide) < 0, wide + " → " + text(view, "#plan-pieces"));
                return null;
            });
            picture(view, "trade-plan-share-dark.png");
            close(view);
        });
    }

    @Test void aLineIsDraggedInTheChart() throws Exception {
        withDesk((fx, desk) -> {
            TradePlanView view = opened(fx, Theme.METAL, 1240, 820);
            BigDecimal before = onFx(() -> number(view, "#plan-stop"));
            onFx(() -> {
                CandleChart chart = (CandleChart) view.lookup("#plan-chart-canvas");
                Node canvas = chart.getChildrenUnmodifiable().getFirst();
                Bounds tag = chart.priceLineTag(PlanChart.STOP);
                mouse(canvas, MouseEvent.MOUSE_PRESSED, tag.getCenterX(), tag.getCenterY());
                mouse(canvas, MouseEvent.MOUSE_DRAGGED, tag.getCenterX(), tag.getCenterY() + 12);
                mouse(canvas, MouseEvent.MOUSE_DRAGGED, tag.getCenterX(), tag.getCenterY() + 24);
                mouse(canvas, MouseEvent.MOUSE_RELEASED, tag.getCenterX(), tag.getCenterY() + 24);
                BigDecimal after = number(view, "#plan-stop");
                assertTrue(after.compareTo(before) < 0, before + " → " + after);
                assertTrue(view.editor().ownStop());
                chart.layout();
                assertEquals(after.stripTrailingZeros(), chart.priceLines().stream().filter(line -> line.line().id().equals(PlanChart.STOP)).findFirst().orElseThrow()
                        .line().price().stripTrailingZeros());
                return null;
            });
            close(view);
        });
    }

    @Test void whatWasEnteredIsThereAgainAndCanBeThrownAway() throws Exception {
        withDesk((fx, desk) -> {
            TradePlanView view = opened(fx, Theme.METAL, 900, 700);
            String proposed = onFx(() -> text(view, "#plan-target"));
            onFx(() -> {
                type(view, "#plan-idea", "Noch nicht fertig");
                enter(view, "#plan-target", "140");
                view.close();
                return null;
            });
            assertTrue(desk.plans().plans().isEmpty(), "nothing was saved");

            TradePlanView again = opened(fx, Theme.METAL, 900, 700);
            onFx(() -> {
                assertEquals("Noch nicht fertig", text(again, "#plan-idea"));
                assertEquals("140,00", text(again, "#plan-target"));
                again.planEntries().stream().filter(item -> "plan-discard".equals(item.getId())).findFirst().orElseThrow().fire();
                assertEquals("", text(again, "#plan-idea"));
                assertEquals(proposed, text(again, "#plan-target"));
                return null;
            });
            close(again);
        });
    }

    @Test void anEarlierStateIsReadAndNotChanged() throws Exception {
        withDesk((fx, desk) -> {
            TradePlanView view = opened(fx, Theme.DARK, 1240, 820);
            onFx(() -> {
                type(view, "#plan-idea", "Erster Gedanke");
                fire(view, "#plan-save");
                type(view, "#plan-idea", "Zweiter Gedanke");
                enter(view, "#plan-target", "140");
                fire(view, "#plan-save");
                view.details().turnTo(PlanDetails.Page.HISTORY);
                ListView<?> history = (ListView<?>) view.lookup("#plan-history");
                assertEquals(2, history.getItems().size());
                history.getSelectionModel().select(1);
                Event.fireEvent(history, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 30, 5, 30, MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, false, false, true, null));
                assertEquals("Erster Gedanke", text(view, "#plan-idea"));
                assertFalse(((TextInputControl) view.lookup("#plan-idea")).isEditable());
                assertTrue(view.lookup("#plan-stop").isDisabled());
                assertFalse(view.lookup("#plan-save").isVisible());
                assertTrue(view.lookup("#plan-back").isVisible());
                return null;
            });
            picture(view, "trade-plan-earlier-dark.png");
            onFx(() -> {
                ((javafx.scene.control.Hyperlink) view.lookup("#plan-back")).fire();
                assertEquals("Zweiter Gedanke", text(view, "#plan-idea"));
                assertEquals("140,00", text(view, "#plan-target"));
                assertTrue(view.lookup("#plan-save").isVisible());
                return null;
            });
            assertTrue(desk.plans().plans().getFirst().current().reason().contains("Ziel"), desk.plans().plans().getFirst().current().reason());
            close(view);
        });
    }

    @Test void aPlanWrittenByAnAdvisorTakesThePlaceOfTheProposals() throws Exception {
        withDesk((fx, desk) -> {
            TradePlanView view = opened(fx, Theme.METAL, 1240, 820);
            PlanLevels levels = new PlanLevels(new BigDecimal("100"), new BigDecimal("91.50"), new BigDecimal("121"), "EUR", TradingFixtures.UNDERLYING_LISTING.exchangeId(),
                    Money.eur("80"), null);
            TradePlan written = desk.plans().open(InstrumentRef.of(TradingTestDesk.UNDERLYING), TradingFixtures.thesis(), TradePlan.OpenedFrom.OTHER, PlanChange.levels(levels));
            awaitTrue(() -> onFx(() -> view.plan().isPresent()));
            onFx(() -> {
                assertEquals("91,50", text(view, "#plan-stop"));
                assertEquals("121,00", text(view, "#plan-target"));
                assertEquals("80", text(view, "#plan-risk"));
                // What the user is typing right now survives a newer version from elsewhere.
                type(view, "#plan-idea", "Meine eigenen Worte");
                return null;
            });
            desk.plans().revise(written.id(), PlanChange.levels(levels.withStop(new BigDecimal("93"))), "Stopp nachgezogen");
            awaitTrue(() -> onFx(() -> "93,00".equals(text(view, "#plan-stop"))));
            onFx(() -> {
                assertEquals("Meine eigenen Worte", text(view, "#plan-idea"));
                desk.plans().revise(written.id(), PlanChange.state(ThesisState.CLOSED), "Plan abgeschlossen");
                return null;
            });
            awaitTrue(() -> onFx(() -> !view.lookup("#plan-save").isVisible()));
            close(view);
        });
    }

    @Test void anotherPlanForTheSameShareStartsFresh() throws Exception {
        withDesk((fx, desk) -> {
            TradePlanView view = opened(fx, Theme.METAL, 1240, 820);
            onFx(() -> {
                type(view, "#plan-idea", "Der erste Plan");
                fire(view, "#plan-save");
                MenuItem fresh = view.planEntries().stream().filter(item -> "plan-new".equals(item.getId())).findFirst().orElseThrow();
                assertFalse(fresh.isDisable());
                fresh.fire();
                assertEquals("", text(view, "#plan-idea"));
                assertTrue(view.plan().isEmpty());
                // The kept one waits in the selector, called by its day and its sentence.
                MenuItem kept = view.planEntries().stream().filter(item -> item.getText() != null && item.getText().contains("Der erste Plan")).findFirst().orElseThrow();
                assertTrue(kept.getText().startsWith("Plan vom "), kept.getText());
                kept.fire();
                assertEquals("Der erste Plan", text(view, "#plan-idea"));
                return null;
            });
            close(view);
        });
    }

    private static void mouse(Node node, EventType<MouseEvent> type, double x, double y) {
        Point2D place = node.localToScene(x, y);
        Event.fireEvent(node, new MouseEvent(type, place.getX(), place.getY(), place.getX(), place.getY(), MouseButton.PRIMARY, 1, false, false, false, false, type != MouseEvent.MOUSE_RELEASED, false, false, false, false, true, null));
    }
}
