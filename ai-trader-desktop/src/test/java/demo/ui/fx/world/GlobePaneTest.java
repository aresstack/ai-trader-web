package demo.ui.fx.world;

import com.aresstack.aitrader.adapter.demo.app.DemoWorldMarkets;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.application.world.WorldHeadlines;
import com.aresstack.aitrader.application.world.WorldMarketSource;
import com.aresstack.aitrader.application.world.WorldSituation;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketSession;
import demo.ui.fx.UiPreview;
import demo.ui.fx.world.GlobePane.Marks;
import demo.ui.fx.world.GlobePane.Mode;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The globe with invented prices and dates: map modes, scale, card and timeline. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class GlobePaneTest {
    /** Monday 28 December 2026, 16:00 UTC. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-28T16:00:00Z"), ZoneOffset.UTC);
    /** One event plays in the USA and names Germany; another one runs in Germany. */
    private static final Marks MARKS = new Marks(Map.of("US", 1, "DE", 2), Map.of("US", 1.0, "DE", 0.4), "US-Zölle auf Autos");
    private static final String[] STYLES = {
            GlobePane.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
            GlobePane.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm(),
            GlobePane.class.getResource("/demo/ui/fx/world.css").toExternalForm()};

    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final List<String> heard = new CopyOnWriteArrayList<>();
    private GlobePane pane;
    private Stage stage;

    @BeforeAll static void startToolkit() {
        // The software pipeline has no 3D; Mesa under xvfb has.
        if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux")) {
            System.setProperty("prism.order", "es2,sw");
            System.setProperty("prism.forceGPU", "true");
        }
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyStarted) {
            // Another test of this JVM started it.
        }
    }

    private static EventCalendar calendar() {
        EventCalendar calendar = new EventCalendar(CLOCK);
        EventSource source = new EventSource("Test", "", CLOCK.instant());
        LocalDate today = LocalDate.parse("2026-12-28");
        // Delivered by a source, not recorded up front: the globe itself has to ask for the days it shows.
        List<MarketEvent> events = List.of(
                event(EventKind.ECONOMIC_RELEASE, "USA", EventTiming.at(today.plusDays(1), LocalTime.of(10, 0), MarketSession.NEW_YORK), "Verbrauchervertrauen", source),
                event(EventKind.CENTRAL_BANK, "USA", EventTiming.at(today.plusDays(2), LocalTime.of(14, 0), MarketSession.NEW_YORK), "Protokoll der Fed", source),
                event(EventKind.ECONOMIC_RELEASE, "Deutschland", EventTiming.at(today.plusDays(3), LocalTime.of(8, 0), MarketSession.BERLIN), "Einzelhandelsumsatz", source));
        calendar.addSource(new EventCalendarSource() {
            @Override public String name() {
                return "Test";
            }

            @Override public EventFeed load(EventQuery query) {
                return EventFeed.of(events);
            }
        });
        return calendar;
    }

    private static MarketEvent event(EventKind kind, String country, EventTiming timing, String title, EventSource source) {
        return MarketEvent.of(kind, EventSubject.country(country), timing, EventStatus.CONFIRMED, source)
                .withDetails(new EventDetails.Economic(title, null, null, null));
    }

    private void open(WorldMarketSource prices, Mode wanted, double width, double height) throws Exception {
        EventCalendar calendar = calendar();
        onFx(() -> {
            WorldSituation situation = new WorldSituation(CLOCK, LeadIndexes.bundled(), HeadlinePlaces.bundled(), prices, WorldHeadlines.none(), () -> Optional.of(calendar));
            pane = new GlobePane(situation, prices, ZoneId.of("Europe/Berlin"), worker, wanted, new GlobePane.Listener() {
                @Override public void country(String code) {
                    heard.add("country " + code);
                }

                @Override public void moment() {
                    heard.add("moment");
                }

                @Override public void mapped(Mode mode) {
                    heard.add("mode " + mode);
                }

                @Override public void learnt() {
                }
            });
            pane.show(MARKS);
            Scene scene = new Scene(pane, width, height);
            scene.getStylesheets().setAll(STYLES);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (pane != null) pane.close();
            if (stage != null) stage.close();
            return null;
        });
        worker.shutdownNow();
    }

    @Test void theGlobeFollowsTheMapModeAndTheTimeline() throws Exception {
        open(new DemoWorldMarkets(CLOCK), Mode.MARKETS, 1100, 600);
        settle();
        // Thirty-three indexes arrive one after the other; the map is not painted for each of them.
        int painted = onFx(() -> pane.globe().surfaces()[0]);
        assertTrue(painted <= 4, "maps painted while loading: " + painted);
        // At now the bar says nothing beside its button, and nothing is written on the globe.
        assertFalse(onFx(() -> texts("world-bar")).contains("jetzt"));
        assertFalse(onFx(() -> pane.lookup(".globe-date").isVisible()));
        // One button per map mode in the title bar; the one shown is down, each says its name in a tooltip.
        onFx(() -> {
            assertEquals(Mode.values().length, pane.modes().lookupAll(".world-mode").size());
            for (Mode value : Mode.values()) {
                assertEquals(value == Mode.MARKETS, pane.modeButton(value).isSelected(), value.name());
                assertFalse(pane.modeButton(value).getTooltip().getText().isEmpty());
            }
            // A click on the mode shown leaves it shown; a click on another one changes the map.
            pane.modeButton(Mode.MARKETS).fire();
            assertTrue(pane.modeButton(Mode.MARKETS).isSelected());
            pane.modeButton(Mode.CASES).fire();
            assertEquals(Mode.CASES, pane.mode());
            assertFalse(pane.modeButton(Mode.MARKETS).isSelected());
            assertTrue(pane.modeItems().stream().anyMatch(item -> item.getText().equals("Karte: Vorgänge") && ((RadioMenuItem) item).isSelected()));
            pane.modeButton(Mode.MARKETS).fire();
            return null;
        });
        assertEquals("mode MARKETS", heard.get(heard.size() - 1), "the window keeps the choice");
        settle();
        Node legend = onFx(() -> pane.lookup(".world-legend").getParent());
        assertTrue(onFx(legend::isVisible));
        // No writing beside the scale; its tooltip says what the colours of this mode mean.
        assertTrue(onFx(() -> legend.lookupAll(".label")).isEmpty());
        String meaning = onFx(() -> pane.globe().legendMeaning());
        assertTrue(meaning.contains("−2 %") && meaning.contains("+2 %") && meaning.contains("Schluss des Handelstags davor"), meaning);
        String status = status();
        assertTrue(status.contains("33 von 33 Leitindizes · Stand Mo. 28.12."), status);
        assertTrue(status.contains("3 Termine in 7 Tagen, 2 Länder"), status);
        onFx(() -> {
            pane.visit("DE");
            return null;
        });
        settle();
        List<String> card = onFx(() -> texts("globe-card"));
        assertTrue(card.stream().anyMatch(text -> text.startsWith("DAX  ") && text.endsWith("\u00a0%")), card.toString());
        assertTrue(card.contains("Do. 31.12. 8:00 · Einzelhandelsumsatz Deutschland"), card.toString());
        // What stands on a country belongs to the map shown: here what its index did, not how much is going on there.
        assertTrue(standsOnGermany().matches("[+-]\\d+,\\d\u00a0%|0,0\u00a0%"), standsOnGermany());
        onFx(() -> {
            UiPreview.write(pane, "globe-markets-dark.png");
            return null;
        });

        heard.clear();
        onFx(() -> {
            pane.choose(Mode.CASES);
            pane.time().showDay(-6);
            return null;
        });
        settle();
        assertTrue(heard.contains("moment"), "the window works out the events of that moment: " + heard);
        assertTrue(status().contains("Stand Di. 22.12."), status());
        String heat = onFx(() -> pane.globe().legendMeaning());
        assertTrue(heat.startsWith("Kräftig: US-Zölle auf Autos. "), heat);
        assertEquals("2", standsOnGermany(), "two events run there");
        // Away from now the moment stands on the globe itself, out of the mouse's way.
        Label moment = onFx(() -> (Label) pane.lookup(".globe-date"));
        assertTrue(onFx(() -> moment.isVisible() && moment.isMouseTransparent()));
        assertTrue(onFx(moment::getText).endsWith("· 6 Tage zurück"), onFx(moment::getText));
        // Moment and legend stand on one line, each as far from its edge as the other.
        onFx(() -> {
            Region box = (Region) legend;
            double width = ((Region) moment.getParent()).getWidth();
            assertEquals(moment.getLayoutY(), box.getLayoutY(), 0.5, "same upper edge");
            assertEquals(moment.getHeight(), box.getHeight(), 0.5, "same height");
            assertEquals(moment.getLayoutX(), width - box.getLayoutX() - box.getWidth(), 0.5, "same distance to the edge");
            return null;
        });
        // In a window too narrow for both the legend moves up instead of lying over the moment.
        onFx(() -> {
            stage.setWidth(270);
            return null;
        });
        settle();
        onFx(() -> {
            assertTrue(legend.getLayoutY() + ((Region) legend).getHeight() <= moment.getLayoutY(), "the legend stands above the moment");
            UiPreview.write(pane, "globe-narrow-moment-and-legend.png");
            stage.setWidth(1100);
            return null;
        });
        settle();

        onFx(() -> {
            pane.choose(Mode.EVENTS);
            pane.time().showDay(2);
            return null;
        });
        settle();
        assertTrue(status().contains("Für die Zukunft gibt es keine Kurse"), status());
        assertTrue(status().contains("2 Termine in 7 Tagen, 2 Länder"), status());
    }

    /** The scale takes the mouse for its tooltip, but the globe still follows the hand there. */
    @Test void aDragThatBeginsOnTheScaleTurnsTheGlobe() throws Exception {
        open(new DemoWorldMarkets(CLOCK), Mode.CASES, 900, 500);
        settle();
        assumeTrue(onFx(() -> pane.globe().threeD()), "no 3D scene on this machine");
        double[] before = onFx(() -> pane.globe().turn());
        onFx(() -> {
            Node scale = pane.lookup(".world-legend");
            for (EventType<MouseEvent> type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_RELEASED)) {
                double x = type == MouseEvent.MOUSE_PRESSED ? 860 : 820;
                Event.fireEvent(scale, new MouseEvent(type, x, 440, x, 440, MouseButton.PRIMARY, 1, false, false, false, false,
                        type != MouseEvent.MOUSE_RELEASED, false, false, false, false, false, null));
            }
            return null;
        });
        assertNotEquals(before[0], onFx(() -> pane.globe().turn())[0], "a drag over the scale turns the globe");
    }

    /**
     * Button, scale, tooltip and colours belong to one and the same map mode: after the start and after every
     * change, whether by a click, by the menu, or because the timeline left the days a mode has data for.
     */
    @Test void buttonScaleAndColoursAlwaysShowTheSameMode() throws Exception {
        open(new DemoWorldMarkets(CLOCK), Mode.MARKETS, 900, 600);
        settle();
        consistent(Mode.MARKETS, "after the start");
        for (Mode click : List.of(Mode.CASES, Mode.EVENTS, Mode.MARKETS, Mode.EVENTS, Mode.CASES, Mode.MARKETS, Mode.MARKETS)) {
            onFx(() -> {
                pane.modeButton(click).fire();
                return null;
            });
            settle();
            consistent(click, "after a click on " + click);
        }
        // Quick clicks one after the other: the last one counts.
        onFx(() -> {
            pane.modeButton(Mode.CASES).fire();
            pane.modeButton(Mode.EVENTS).fire();
            pane.modeButton(Mode.MARKETS).fire();
            return null;
        });
        settle();
        consistent(Mode.MARKETS, "after three quick clicks");
        // The menu changes the same thing.
        onFx(() -> {
            pane.modeItems().stream().filter(item -> item.getText().equals("Karte: Termine")).findFirst().orElseThrow().fire();
            return null;
        });
        settle();
        consistent(Mode.EVENTS, "after the menu");
        onFx(() -> {
            pane.modeButton(Mode.MARKETS).fire();
            return null;
        });
        // Ahead there are no prices, so the events are shown; back at now the prices are there again.
        for (double day : new double[] {2, 0, -6, 0, 3, -1, 0}) {
            onFx(() -> {
                pane.time().showDay(day);
                return null;
            });
            settle();
            consistent(day > 0 ? Mode.CASES : Mode.MARKETS, "at day " + day);
        }
    }

    private void consistent(Mode expected, String when) throws Exception {
        onFx(() -> {
            GlobeView globe = pane.globe();
            assertEquals(expected, pane.mode(), when);
            for (Mode value : Mode.values()) {
                assertEquals(value == expected, pane.modeButton(value).isSelected(), when + ": button " + value);
                assertEquals(value == expected, ((RadioMenuItem) pane.modeItems().get(value.ordinal())).isSelected(), when + ": menu " + value);
            }
            boolean prices = expected == Mode.MARKETS;
            assertEquals(prices ? "moves" : "heat", globe.legendLook(), when + ": scale");
            String word = switch (expected) {
                case MARKETS -> "Kurse: ";
                case CASES -> "Kräftig: ";
                case EVENTS -> "Termine: ";
                case INDUSTRIES -> throw new AssertionError("no companies in this test");
            };
            assertTrue(globe.legendMeaning().startsWith(word), when + ": tooltip " + globe.legendMeaning());
            assertEquals(prices, globe.legendMeaning().contains("−2 %"), when + ": tooltip " + globe.legendMeaning());
            // The colours on the map are those of the same mode: prices colour every country that has an index
            // in reds, greys and greens, the two counting modes warm the land colour towards orange.
            java.awt.Color germany = globe.modeColour("DE");
            if (prices && germany != null) {
                assertTrue(germany.getBlue() <= Math.max(germany.getRed(), germany.getGreen()) + 20 && !warm(germany), when + ": colour of prices " + germany);
            } else if (germany != null) {
                assertTrue(warm(germany), when + ": colour of a count " + germany);
            }
            assertTrue(globe.mapCurrent(), when + ": the globe wears the map of this mode");
            return null;
        });
    }

    /** On the way from the land colour (42, 74, 99) to the orange (214, 108, 42): red rises as blue falls. */
    private static boolean warm(java.awt.Color colour) {
        double share = (colour.getRed() - 42) / 172.0;
        return share > 0 && Math.abs(colour.getGreen() - (74 + 34 * share)) < 3 && Math.abs(colour.getBlue() - (99 - 57 * share)) < 3;
    }

    /**
     * A country is clicked while the prices are still on their way: the card stands there at once with what is
     * known, says what is still being read, and the figure takes that place when it arrives.
     */
    @Test void theCardStandsThereAtOnceAndSaysWhatIsStillLoading() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        DemoWorldMarkets prices = new DemoWorldMarkets(CLOCK);
        try {
            open((index, sessions) -> {
                await(release);
                return prices.closes(index, sessions);
            }, Mode.MARKETS, 900, 600);
            Thread.sleep(300);
            onFx(() -> {
                pane.globe().select("DE");
                return null;
            });
            Thread.sleep(120);
            List<Node> rows = onFx(() -> {
                Region card = (Region) pane.lookup(".globe-card");
                assertTrue(card.isVisible() && card.getWidth() > 100 && card.getHeight() > 60, "the card stands there while loading");
                List<String> texts = texts("globe-card");
                assertTrue(texts.contains("Deutschland") && texts.contains("Frankfurt · Xetra"), texts.toString());
                assertTrue(texts.contains("Kurs wird geladen …"), texts.toString());
                assertFalse(texts.contains("kein Kurs"), texts.toString());
                // The line carries the small turning sign.
                List<Label> waiting = waiting();
                assertEquals(1, waiting.size(), "lines with a loading sign");
                assertTrue(waiting.get(0).getGraphic().getBoundsInParent().getWidth() > 6, "the sign has a size");
                return List.copyOf(cardRows().getChildren());
            });
            double angle = onFx(() -> sign(waiting().get(0)).getRotate());
            Thread.sleep(200);
            onFx(() -> {
                assertTrue(sign(waiting().get(0)).getRotate() != angle, "the sign turns");
                return null;
            });
            release.countDown();
            settle();
            onFx(() -> {
                List<String> texts = texts("globe-card");
                assertTrue(texts.stream().anyMatch(text -> text.startsWith("DAX  ") && text.endsWith("\u00a0%")), texts.toString());
                assertFalse(texts.stream().anyMatch(text -> text.contains("geladen")), texts.toString());
                assertTrue(waiting().isEmpty(), "no loading sign is left when all is read");
                // The rows that stayed are the same nodes: the index line was rewritten where it stood.
                List<Node> after = cardRows().getChildren();
                for (int row = 0; row < 2; row++) assertSame(rows.get(row), after.get(row), "row " + row + " was rebuilt");
                return null;
            });
        } finally {
            release.countDown();
        }
    }

    /** A mode that cannot be chosen says why, and which index has no price is told for the very country. */
    @Test void aGreyModeSaysWhyAndEachCountryItsOwnReason() throws Exception {
        open((index, sessions) -> {
            throw new IllegalStateException(index.countryCode().equals("CN") ? "Näheres zu diesem Wertpapier ist gerade nicht zu bekommen."
                    : "Die gespeicherten Kurse stehen noch nicht bereit.");
        }, Mode.MARKETS, 900, 600);
        settle();
        onFx(() -> {
            assertTrue(pane.modeButton(Mode.MARKETS).isDisabled());
            assertEquals("Kurse: Keine Kurse der Leitindizes: Die gespeicherten Kurse stehen noch nicht bereit", pane.reason(Mode.MARKETS));
            assertFalse(pane.modeButton(Mode.EVENTS).isDisabled());
            pane.visit("CN");
            return null;
        });
        settle();
        List<String> china = onFx(() -> texts("globe-card"));
        assertTrue(china.contains("kein Kurs: comdirect liefert dazu keinen Kurs"), china.toString());
        onFx(() -> {
            pane.visit("DE");
            return null;
        });
        settle();
        List<String> germany = onFx(() -> texts("globe-card"));
        assertTrue(germany.contains("kein Kurs: Die gespeicherten Kurse stehen noch nicht bereit"), germany.toString());
    }

    /** As the desk shows it: in a window whose title bar carries the map modes, wide and narrow. */
    @Test void theMapModesStandInTheMiddleOfTheTitleBar() throws Exception {
        open(new DemoWorldMarkets(CLOCK), Mode.CASES, 900, 600);
        demo.ui.fx.window.DockWidget window = onFx(() -> {
            stage.getScene().setRoot(new Pane());
            demo.ui.fx.window.DockWidget widget = new demo.ui.fx.window.DockWidget("Weltlage", pane);
            widget.setHeaderContent(pane.modes(), List.of(), List.of());
            ((Pane) stage.getScene().getRoot()).getChildren().add(widget);
            widget.resizeRelocate(0, 0, 900, 600);
            return widget;
        });
        settle();
        onFx(() -> {
            Node bar = window.lookup(".panel-header");
            Bounds modes = pane.modes().localToScene(pane.modes().getLayoutBounds());
            assertEquals(bar.localToScene(bar.getLayoutBounds()).getCenterX(), modes.getCenterX(), 1.0, "in the middle of the bar");
            assertTrue(modes.getMaxY() <= bar.localToScene(bar.getLayoutBounds()).getMaxY(), "no higher than the bar");
            window.resizeRelocate(0, 0, 300, 420);
            return null;
        });
        settle();
        onFx(() -> {
            // In a narrow window the buttons stay in the bar and inside the window.
            Bounds place = pane.modes().localToScene(pane.modes().getLayoutBounds());
            assertTrue(pane.modes().isVisible() && place.getMinX() >= 0 && place.getMaxX() <= 300, place.toString());
            return null;
        });
    }

    // ── Help ────────────────────────────────────────────────────

    /** The text of the sign on Germany; without a 3D scene there are none, so the test asks what would stand there. */
    private String standsOnGermany() throws Exception {
        assumeTrue(onFx(() -> pane.globe().threeD()), "no 3D scene on this machine");
        return onFx(() -> pane.globe().signs().shown().stream().filter(sign -> sign.code().equals("DE")).findFirst().orElseThrow().text());
    }

    private String status() throws Exception {
        return onFx(() -> pane.status().stream().map(line -> line.text() + " " + line.more()).collect(java.util.stream.Collectors.joining("\n")));
    }

    private List<String> texts(String styleClass) {
        return pane.lookup("." + styleClass).lookupAll(".label").stream()
                .map(node -> ((Label) node).getText()).filter(text -> text != null && !text.isEmpty()).toList();
    }

    private VBox cardRows() {
        return (VBox) ((javafx.scene.control.ScrollPane) pane.lookup(".globe-card-body")).getContent();
    }

    /** The lines of the card that carry the turning loading sign. */
    private List<Label> waiting() {
        List<Label> found = new ArrayList<>();
        for (Node node : pane.lookup(".globe-card").lookupAll(".label")) {
            if (node instanceof Label label && label.getGraphic() instanceof Group) found.add(label);
        }
        return found;
    }

    private static Node sign(Label line) {
        return ((Group) line.getGraphic()).getChildren().get(1);
    }

    /** Waits until the hand rests, the sources have answered and the globe wears its map. */
    private void settle() throws Exception {
        Thread.sleep(260);
        for (int quiet = 0, round = 0; quiet < 3 && round < 60; round++) {
            Thread.sleep(60);
            for (int thread = 0; thread < 2; thread++) worker.submit(() -> { }).get(60, TimeUnit.SECONDS);
            quiet = onFx(() -> pane.globe().mapCurrent() && pane.status().stream().map(WorldStatus.Line::text).noneMatch(line -> line.contains("lädt") || line.contains("geladen"))) ? quiet + 1 : 0;
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
