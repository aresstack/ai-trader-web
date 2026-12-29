package demo.ui.fx.world;

import com.aresstack.aitrader.adapter.demo.app.DemoWorldMarkets;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketSession;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** The stage with invented prices, headlines and releases: map modes and the timeline, rendered for review. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WorldPanelTest {
    /** Monday 28 December 2026, 16:00 UTC. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-28T16:00:00Z"), ZoneOffset.UTC);

    private static final String[] STYLES = {
            WorldPanel.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
            WorldPanel.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm()};

    @BeforeAll static void startToolkit() {
        // The software pipeline has no 3D; Mesa under xvfb has.
        if (System.getProperty("os.name", "").toLowerCase().contains("linux")) {
            System.setProperty("prism.order", "es2");
            System.setProperty("prism.forceGPU", "true");
        }
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyStarted) {
            // Another test of this JVM started it.
        }
    }

    private static NewsHeadline headline(String id, int hoursAgo, String title, String... countries) {
        return new NewsHeadline(id, CLOCK.instant().minusSeconds(hoursAgo * 3600L), title, "dpa-AFX", List.of(), List.of(countries));
    }

    private static List<NewsHeadline> headlines() {
        return List.of(
                headline("1", 2, "DAX schließt nach Feiertagen fester", "DE"),
                headline("2", 5, "Bundesbank sieht Konjunktur stabil"),
                headline("3", 7, "Wall Street eröffnet freundlich"),
                headline("4", 20, "Japan: Industrieproduktion über Erwartungen"),
                headline("5", 30, "Tokio: Nikkei gibt nach"),
                headline("6", 40, "Frankreich: Verbrauchervertrauen sinkt"),
                // Six days old: on the globe only when the timeline goes back.
                headline("7", 150, "Brasilien hebt Leitzins an"),
                headline("8", 160, "China: Exporte legen zu"));
    }

    private static EventCalendar calendar() {
        EventCalendar calendar = new EventCalendar(CLOCK);
        EventSource source = new EventSource("Test", "", CLOCK.instant());
        LocalDate today = LocalDate.parse("2026-12-28");
        // Delivered by a source, not recorded up front: the globe itself has to ask for the days it shows.
        List<MarketEvent> events = List.of(
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("USA"),
                        EventTiming.at(today.plusDays(1), LocalTime.of(10, 0), MarketSession.NEW_YORK), EventStatus.CONFIRMED, source)
                        .withDetails(new EventDetails.Economic("Verbrauchervertrauen", null, null, null)),
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("USA"),
                        EventTiming.at(today.plusDays(2), LocalTime.of(8, 30), MarketSession.NEW_YORK), EventStatus.CONFIRMED, source)
                        .withDetails(new EventDetails.Economic("Erstanträge Arbeitslosenhilfe", null, null, null)),
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("Deutschland"),
                        EventTiming.at(today.plusDays(3), LocalTime.of(8, 0), MarketSession.BERLIN), EventStatus.CONFIRMED, source)
                        .withDetails(new EventDetails.Economic("Einzelhandelsumsatz", null, null, null)));
        calendar.addSource(new com.aresstack.aitrader.application.events.EventCalendarSource() {
            @Override public String name() {
                return "Test";
            }

            @Override public com.aresstack.aitrader.application.events.EventFeed load(com.aresstack.aitrader.application.events.EventQuery query) {
                return com.aresstack.aitrader.application.events.EventFeed.of(events);
            }
        });
        return calendar;
    }

    @Test void theStageFollowsTheMapModeAndTheTimeline() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        EventCalendar calendar = calendar();
        AtomicReference<WorldPanel> panel = new AtomicReference<>();
        AtomicReference<Stage> stage = new AtomicReference<>();
        try {
            onFx(() -> {
                panel.set(new WorldPanel(worker, CLOCK, new DemoWorldMarkets(CLOCK), since -> headlines(), () -> null,
                        () -> Optional.of(calendar)));
                Stage window = new Stage();
                window.setScene(new Scene((javafx.scene.Parent) panel.get().node(), 1280, 760));
                window.show();
                stage.set(window);
                return null;
            });
            settle(worker);
            // Thirty-three indexes arrive one after the other; the map is not painted for each of them.
            int painted = onFx(() -> globe(panel.get().node()).surfaces()[0]);
            assertTrue(painted <= 4, "maps painted while loading: " + painted);
            // At now the bar says nothing beside its button, and nothing is written on the globe.
            assertFalse(onFx(() -> texts(panel.get().node(), "world-bar")).contains("jetzt"));
            assertFalse(onFx(() -> panel.get().node().lookup(".globe-date").isVisible()));
            // The bar holds the timeline only: the choice went to the title bar, the legend onto the globe.
            assertTrue(onFx(() -> panel.get().node().lookup(".world-bar .combo-box")) == null);
            // One button per map mode in the title bar; the one shown is down, each says its name in a tooltip.
            onFx(() -> {
                assertTrue(panel.get().headerCentre().lookupAll(".world-mode").size() == WorldPanel.MapMode.values().length);
                for (WorldPanel.MapMode value : WorldPanel.MapMode.values()) {
                    assertEquals(value == WorldPanel.MapMode.MARKETS, panel.get().modeButton(value).isSelected(), value.name());
                    assertFalse(panel.get().modeButton(value).getTooltip().getText().isEmpty());
                }
                // A click on the mode shown leaves it shown; a click on another one changes the map.
                panel.get().modeButton(WorldPanel.MapMode.MARKETS).fire();
                assertTrue(panel.get().modeButton(WorldPanel.MapMode.MARKETS).isSelected());
                panel.get().modeButton(WorldPanel.MapMode.NEWS).fire();
                assertEquals(WorldPanel.MapMode.NEWS, panel.get().mode());
                assertFalse(panel.get().modeButton(WorldPanel.MapMode.MARKETS).isSelected());
                assertTrue(panel.get().options().stream().anyMatch(item -> item.getText().equals("Karte: Meldungen")
                        && ((javafx.scene.control.RadioMenuItem) item).isSelected()));
                panel.get().modeButton(WorldPanel.MapMode.MARKETS).fire();
                return null;
            });
            settle(worker);
            Node legend = onFx(() -> panel.get().node().lookup(".world-legend").getParent());
            assertTrue(onFx(() -> legend.isVisible() && legend.isMouseTransparent()));
            String status = onFx(() -> statusText(panel.get().node()));
            assertTrue(status.contains("Kurse · 33 von 33 Leitindizes · Stand Mo. 28.12."), status);
            assertTrue(status.contains("Meldungen · 6 von 6 verortet"), status);
            assertTrue(status.contains("Termine · 3 in 7 Tagen, 2 Länder"), status);
            assertEquals(WorldPanel.MapMode.MARKETS, onFx(() -> panel.get().mode()));
            onFx(() -> {
                globe(panel.get().node()).select("DE");
                return null;
            });
            settle(worker);
            List<String> card = onFx(() -> texts(panel.get().node(), "globe-card"));
            assertTrue(card.stream().anyMatch(text -> text.startsWith("DAX  ") && text.endsWith(" %")), card.toString());
            assertTrue(card.contains("Do. 31.12. 08:00 · Einzelhandelsumsatz"), card.toString());
            assertTrue(card.contains("DAX schließt nach Feiertagen fester"), card.toString());
            // Germany has two headlines; its count sits on the country although the map shows prices.
            assertTrue(onFx(() -> panel.get().node().lookupAll(".globe-badge").stream()
                    .anyMatch(node -> node.isVisible() && ((Label) node).getText().equals("2"))));
            // No usage hints inside the bar: what a control does is in its tooltip.
            assertTrue(onFx(() -> texts(panel.get().node(), "world-bar")).stream().allMatch(text -> text.length() < 40));
            onFx(() -> {
                UiPreview.write(panel.get().node(), "world-markets-dark.png");
                return null;
            });

            onFx(() -> {
                panel.get().choose(WorldPanel.MapMode.NEWS);
                panel.get().showDay(-6);
                return null;
            });
            settle(worker);
            status = onFx(() -> statusText(panel.get().node()));
            // Six days back the headlines of today are not out yet; the two old ones are.
            assertTrue(status.contains("Meldungen · 2 von 2 verortet, 2 Länder"), status);
            assertTrue(status.contains("Stand Di. 22.12."), status);
            // Away from now the moment stands on the globe itself, out of the mouse's way.
            Label moment = onFx(() -> (Label) panel.get().node().lookup(".globe-date"));
            assertTrue(onFx(() -> moment.isVisible() && moment.isMouseTransparent()));
            assertTrue(onFx(moment::getText).endsWith("· 6 Tage zurück"), onFx(moment::getText));
            // Moment and legend stand on one line, each as far from its edge as the other.
            onFx(() -> {
                javafx.scene.layout.Region box = (javafx.scene.layout.Region) legend;
                double width = ((javafx.scene.layout.Region) moment.getParent()).getWidth();
                assertEquals(moment.getLayoutY(), box.getLayoutY(), 0.5, "same upper edge");
                assertEquals(moment.getHeight(), box.getHeight(), 0.5, "same height");
                assertEquals(moment.getLayoutX(), width - box.getLayoutX() - box.getWidth(), 0.5, "same distance to the edge");
                assertEquals(moment.getFont().getSize(), ((Label) legend.lookup(".label")).getFont().getSize(), 0, "same size of writing");
                return null;
            });
            // In a window too narrow for both the legend moves up instead of lying over the moment.
            onFx(() -> {
                stage.get().setWidth(340);
                return null;
            });
            settle(worker);
            onFx(() -> {
                assertTrue(legend.getLayoutY() + ((javafx.scene.layout.Region) legend).getHeight() <= moment.getLayoutY(),
                        "the legend stands above the moment");
                return null;
            });
            onFx(() -> {
                UiPreview.write(panel.get().node(), "world-narrow-moment-and-legend.png");
                stage.get().setWidth(1280);
                return null;
            });
            settle(worker);
            // Six days back there are no prices of today, so nothing stays disabled or enabled from before.
            assertEquals(WorldPanel.MapMode.NEWS, onFx(() -> panel.get().mode()));
            onFx(() -> {
                UiPreview.write(panel.get().node(), "world-news-six-days-back-dark.png");
                return null;
            });

            onFx(() -> {
                panel.get().choose(WorldPanel.MapMode.EVENTS);
                panel.get().showDay(2);
                return null;
            });
            settle(worker);
            status = onFx(() -> statusText(panel.get().node()));
            assertTrue(status.contains("Kurse · für die Zukunft gibt es keine"), status);
            assertTrue(status.contains("Termine · 2 in 7 Tagen, 2 Länder"), status);
            onFx(() -> {
                UiPreview.write(panel.get().node(), "world-events-two-days-ahead-dark.png");
                return null;
            });
        } finally {
            onFx(() -> {
                if (panel.get() != null) panel.get().close();
                if (stage.get() != null) stage.get().close();
                return null;
            });
            worker.shutdownNow();
        }
    }

    /** The panel as the desk shows it: in a window whose title bar carries the map modes, wide and narrow. */
    @Test void theMapModesStandInTheMiddleOfTheTitleBar() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        AtomicReference<WorldPanel> panel = new AtomicReference<>();
        AtomicReference<Stage> stage = new AtomicReference<>();
        AtomicReference<demo.ui.fx.window.DockWidget> window = new AtomicReference<>();
        try {
            onFx(() -> {
                panel.set(new WorldPanel(worker, CLOCK, new DemoWorldMarkets(CLOCK), since -> headlines(), () -> null,
                        () -> Optional.of(calendar())));
                demo.ui.fx.window.DockWidget widget = new demo.ui.fx.window.DockWidget("Weltlage", panel.get().node());
                widget.setHeaderCentre(panel.get().headerCentre(), panel.get().titleControls(), panel.get().headerControls());
                javafx.scene.layout.Pane desk = new javafx.scene.layout.Pane(widget);
                widget.resizeRelocate(0, 0, 900, 600);
                Scene scene = new Scene(desk, 900, 600);
                scene.getStylesheets().setAll(STYLES);
                Stage shown = new Stage();
                shown.setScene(scene);
                shown.show();
                stage.set(shown);
                window.set(widget);
                return null;
            });
            settle(worker);
            onFx(() -> {
                Node bar = window.get().lookup(".panel-header");
                Node modes = panel.get().headerCentre();
                assertEquals(bar.localToScene(bar.getLayoutBounds()).getCenterX(),
                        modes.localToScene(modes.getLayoutBounds()).getCenterX(), 1.0, "in the middle of the bar");
                assertTrue(modes.localToScene(modes.getLayoutBounds()).getMaxY()
                        <= bar.localToScene(bar.getLayoutBounds()).getMaxY(), "no higher than the bar");
                UiPreview.write(window.get(), "world-title-bar-modes.png");
                panel.get().showDay(-8);
                window.get().resizeRelocate(0, 0, 300, 420);
                return null;
            });
            settle(worker);
            onFx(() -> {
                // In a narrow window the buttons stay in the bar and inside the window.
                Node modes = panel.get().headerCentre();
                javafx.geometry.Bounds place = modes.localToScene(modes.getLayoutBounds());
                assertTrue(modes.isVisible() && place.getMinX() >= 0 && place.getMaxX() <= 300, place.toString());
                UiPreview.write(window.get(), "world-title-bar-modes-narrow.png");
                return null;
            });
        } finally {
            onFx(() -> {
                if (panel.get() != null) panel.get().close();
                if (stage.get() != null) stage.get().close();
                return null;
            });
            worker.shutdownNow();
        }
    }

    private static GlobeView globe(Node root) {
        return (GlobeView) ((javafx.scene.layout.BorderPane) root).getCenter();
    }

    private static String statusText(Node root) {
        return ((Label) root.lookup(".globe-news-line")).getText();
    }

    private static List<String> texts(Node root, String styleClass) {
        return root.lookup("." + styleClass).lookupAll(".label").stream()
                .map(node -> ((Label) node).getText()).filter(text -> text != null && !text.isEmpty()).toList();
    }

    /** Wait until loading, the debounce of the timeline, the worker and the painting have come to rest. */
    private static void settle(ExecutorService worker) throws Exception {
        for (int round = 0; round < 4; round++) {
            Thread.sleep(350);
            worker.submit(() -> { }).get(30, TimeUnit.SECONDS);
            onFx(() -> null);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
