package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.MarketCentres;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.SubScene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The globe in a small window: drawn inside it, names clear of the panel, and turning only as far as the hand moves. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class GlobeViewTest {
    /** A Monday at 15:00 UTC: Europe and America trade, so open places with rings and bold names are on screen. */
    private static final Instant NOW = Instant.parse("2026-12-14T15:00:00Z");

    static {
        // The software pipeline of a virtual Linux display has no 3D scene; Mesa's OpenGL has one where it is
        // installed. Each interactive test class runs in its own JVM, so this reaches no other test.
        if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux")
                && System.getProperty("prism.order") == null) {
            System.setProperty("prism.order", "es2,sw");
            System.setProperty("prism.forceGPU", "true");
        }
    }

    private GlobeView globe;
    private StackPane frame;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        fx(() -> {
            globe = new GlobeView(MarketCentres.major(), () -> NOW, Runnable::run);
            frame = new StackPane(globe);
            stage = new Stage();
            stage.setScene(new Scene(frame, 330, 700));
            stage.show();
            return null;
        });
        settle();
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            globe.close();
            stage.close();
            return null;
        });
    }

    @Test void nothingIsDrawnOutsideTheWindow() throws Exception {
        Bounds clip = fx(() -> globe.getClip().getBoundsInLocal());
        assertEquals(330, clip.getWidth(), 0.5);
        assertEquals(700, clip.getHeight(), 0.5);
        fx(() -> {
            UiPreview.write(frame, "world-narrow.png");
            return null;
        });
        assumeTrue(fx(globe::threeD), "no 3D scene on this machine");
        assertTrue(fx(globe::haloRadius) * 2 <= 330, "the rim of light fits the narrow side: " + fx(globe::haloRadius));
        fx(() -> {
            stage.setWidth(900);
            stage.setHeight(260);
            return null;
        });
        settle();
        double flat = fx(() -> Math.min(globe.getWidth(), globe.getHeight()));
        assertTrue(fx(globe::haloRadius) * 2 <= flat, "the rim of light fits the flat side: " + fx(globe::haloRadius));
        fx(() -> {
            UiPreview.write(frame, "world-flat-window.png");
            return null;
        });
    }

    @Test void namesKeepClearOfTheCardAndOfTheEdges() throws Exception {
        assumeTrue(fx(globe::threeD), "no 3D scene on this machine");
        // New York and Toronto lie under the card at the top right when America faces the camera from the south.
        fx(() -> {
            globe.select("US");
            globe.flyTo(25, -92);
            return null;
        });
        Thread.sleep(900);
        settle();
        fx(() -> {
            Node card = globe.lookup(".globe-card");
            assertTrue(card.isVisible());
            Bounds panel = card.getBoundsInParent();
            int shown = 0;
            for (Node label : globe.lookupAll(".globe-label")) {
                if (!label.isVisible()) continue;
                shown++;
                Bounds bounds = label.getBoundsInParent();
                assertFalse(bounds.intersects(panel), "a name lies under the card: " + bounds);
                assertTrue(bounds.getMinX() >= 0 && bounds.getMaxX() <= globe.getWidth() && bounds.getMinY() >= 0
                        && bounds.getMaxY() <= globe.getHeight(), "a name is cut off at the edge: " + bounds);
            }
            assertTrue(shown > 0, "some trading place is named");
            UiPreview.write(frame, "world-narrow-america.png");
            return null;
        });
    }

    @Test void theGlobeFollowsTheHandAndNothingElse() throws Exception {
        assumeTrue(fx(globe::threeD), "no 3D scene on this machine");
        SubScene scene = fx(() -> (SubScene) globe.getChildren().stream().filter(SubScene.class::isInstance).findFirst().orElseThrow());
        double[] start = fx(globe::turn);

        // A drag whose press went elsewhere (the window frame took it) turns nothing.
        fx(() -> {
            mouse(scene, MouseEvent.MOUSE_DRAGGED, 400, 300);
            return null;
        });
        assertArrayEquals(start, fx(globe::turn), 0, "a drag without a press on the globe");

        // A press on the window's resize edge belongs to the window.
        fx(() -> {
            frame.setCursor(Cursor.E_RESIZE);
            mouse(scene, MouseEvent.MOUSE_PRESSED, 320, 300);
            mouse(scene, MouseEvent.MOUSE_DRAGGED, 250, 300);
            mouse(scene, MouseEvent.MOUSE_RELEASED, 250, 300);
            frame.setCursor(null);
            return null;
        });
        assertArrayEquals(start, fx(globe::turn), 0, "resizing the window");

        // An ordinary drag turns the globe; the window shrinking under the pointer meanwhile adds no jump.
        fx(() -> {
            mouse(scene, MouseEvent.MOUSE_PRESSED, 160, 300);
            mouse(scene, MouseEvent.MOUSE_DRAGGED, 190, 300);
            return null;
        });
        double[] turned = fx(globe::turn);
        assertNotEquals(start[0], turned[0], "the drag turned the globe");
        fx(() -> {
            stage.setWidth(260);
            stage.setHeight(420);
            return null;
        });
        settle();
        fx(() -> {
            // The pointer has not moved on screen.
            mouse(scene, MouseEvent.MOUSE_DRAGGED, 190, 300);
            mouse(scene, MouseEvent.MOUSE_RELEASED, 190, 300);
            return null;
        });
        assertArrayEquals(turned, fx(globe::turn), 1e-9, "the pointer stood still while the window changed");
    }

    @Test void namesAndCountsArePlacedForTheTurnOfTheSameFrame() throws Exception {
        assumeTrue(fx(globe::threeD), "no 3D scene on this machine");
        SubScene scene = fx(() -> (SubScene) globe.getChildren().stream().filter(SubScene.class::isInstance).findFirst().orElseThrow());
        // As in the application: inside a window of the desk, with a country's card open and data arriving meanwhile.
        fx(() -> {
            frame.getChildren().clear();
            demo.ui.fx.window.DockWidget widget = new demo.ui.fx.window.DockWidget("Weltlage", new javafx.scene.layout.BorderPane(globe));
            widget.resizeRelocate(10, 10, 800, 600);
            frame.getChildren().add(new javafx.scene.layout.Pane(widget));
            stage.setWidth(900);
            stage.setHeight(700);
            globe.select("US");
            return null;
        });
        settle();
        fx(() -> {
            mouse(scene, MouseEvent.MOUSE_PRESSED, 300, 300);
            return null;
        });
        for (int step = 1; step <= 40; step++) {
            int moved = step;
            // Ask from inside the next frame's own turn: the event and the frame that draws it belong together.
            double[] seen = new double[4];
            java.util.concurrent.CountDownLatch drawn = new java.util.concurrent.CountDownLatch(1);
            fx(() -> {
                mouse(scene, MouseEvent.MOUSE_DRAGGED, 300 + moved * 4, 300 + moved);
                if (moved % 5 == 0) globe.refresh();
                if (moved % 7 == 0) globe.showSigns(java.util.List.of());
                // Runs after the frame that follows this event has been put together.
                globe.getScene().addPostLayoutPulseListener(new Runnable() {
                    @Override public void run() {
                        globe.getScene().removePostLayoutPulseListener(this);
                        double[] turn = globe.turn();
                        double[] placed = globe.overlayTurn();
                        seen[0] = turn[0];
                        seen[1] = turn[1];
                        seen[2] = placed[0];
                        seen[3] = placed[1];
                        drawn.countDown();
                    }
                });
                return null;
            });
            assertTrue(drawn.await(60, TimeUnit.SECONDS), "a frame follows the drag");
            assertEquals(seen[0], seen[2], 0, "names placed for the spin of this frame, step " + step);
            assertEquals(seen[1], seen[3], 0, "names placed for the tilt of this frame, step " + step);
        }
        fx(() -> {
            mouse(scene, MouseEvent.MOUSE_RELEASED, 460, 340);
            return null;
        });
    }

    @Test void theMapIsPaintedOnlyWhenItChangesAndNotPutOnWhileTheHandTurns() throws Exception {
        SubScene scene = fx(() -> (SubScene) globe.getChildren().stream().filter(SubScene.class::isInstance).findFirst().orElse(null));
        settle();
        int[] start = fx(globe::surfaces);
        assertEquals(1, start[0], "one map at the start");
        // Thirty updates that change nothing about the colours, as when indexes arrive one after the other.
        for (int update = 0; update < 30; update++) {
            fx(() -> {
                globe.showSigns(java.util.List.of());
                globe.showColours(code -> "DE".equals(code) ? java.awt.Color.GREEN : null);
                globe.refresh();
                return null;
            });
        }
        settle();
        assertArrayEquals(new int[] {start[0] + 1, start[1] + 1}, fx(globe::surfaces), "one new map for one new look");
        assumeTrue(scene != null, "no 3D scene on this machine");
        // While the button is down a finished map waits; it is put on when the hand lets go.
        fx(() -> {
            mouse(scene, MouseEvent.MOUSE_PRESSED, 160, 300);
            mouse(scene, MouseEvent.MOUSE_DRAGGED, 190, 300);
            globe.showColours(code -> "FR".equals(code) ? java.awt.Color.RED : null);
            return null;
        });
        settle();
        assertArrayEquals(new int[] {start[0] + 2, start[1] + 1}, fx(globe::surfaces), "painted, but not put on during the drag");
        fx(() -> {
            mouse(scene, MouseEvent.MOUSE_RELEASED, 190, 300);
            return null;
        });
        assertArrayEquals(new int[] {start[0] + 2, start[1] + 2}, fx(globe::surfaces), "put on at the release");
    }

    /** From America to China and Germany: home and all ends are in sight, each named, and nothing of it is left afterwards. */
    @Test void theCountriesOfACompanyAreInSightTogether() throws Exception {
        assumeTrue(fx(globe::threeD), "no 3D scene on this machine");
        GlobeArcs.Company company = new GlobeArcs.Company("Beispiel", "US", java.util.List.of(new GlobeArcs.Way("CN", "China 40 %", 0.4, false),
                new GlobeArcs.Way("CN", "China: Einkauf 30 %", 0.3, true), new GlobeArcs.Way("DE", "Deutschland 8 %", 0.08, false)));
        fx(() -> {
            stage.setWidth(1000);
            stage.setHeight(800);
            globe.connect(company);
            globe.survey(company.countries());
            return null;
        });
        Thread.sleep(900);
        settle();
        assertEquals(3, fx(() -> globe.arcs().drawn()));
        assertEquals(java.util.List.of("China 40 %", "China: Einkauf 30 %", "Deutschland 8 %"), fx(() -> globe.arcs().named()));
        fx(() -> {
            assertTrue(globe.lookupAll(".globe-label.pin").stream().anyMatch(label -> label.isVisible() && ((Label) label).getText().equals("Beispiel")), "its home");
            java.util.List<Node> names = globe.lookupAll(".globe-label").stream().filter(Node::isVisible).toList();
            for (Node one : names) {
                Bounds bounds = one.getBoundsInParent();
                assertTrue(bounds.getMinX() >= 0 && bounds.getMaxX() <= globe.getWidth(), "cut off: " + ((Label) one).getText());
                for (Node other : names) assertTrue(one == other || !bounds.intersects(other.getBoundsInParent()), ((Label) one).getText() + " over " + ((Label) other).getText());
            }
            globe.connect(GlobeArcs.Company.NONE);
            assertEquals(0, globe.arcs().drawn());
            assertTrue(globe.lookupAll(".globe-label.arc").isEmpty() && globe.lookupAll(".globe-arc").isEmpty());
            return null;
        });
    }

    @Test void theCardKeepsItsRowsWhenNothingOrOnlyATextChanges() throws Exception {
        fx(() -> {
            // On a narrower globe the card says less.
            stage.setWidth(760);
            return null;
        });
        settle();
        fx(() -> {
            globe.select("US");
            return null;
        });
        settle();
        Node card = fx(() -> globe.lookup(".globe-card"));
        java.util.List<Node> rows = fx(this::cardRows);
        assertTrue(rows.size() >= 1, "trading place");
        fx(() -> {
            globe.refresh();
            globe.showSigns(java.util.List.of());
            globe.showFacts(code -> facts(java.util.List.of()));
            return null;
        });
        java.util.List<Node> after = fx(this::cardRows);
        assertEquals(rows.size(), after.size());
        for (int row = 0; row < rows.size(); row++) assertTrue(rows.get(row) == after.get(row), "row " + row + " was rebuilt");
        // A section arriving changes the set of rows; one of its texts changing afterwards changes only that label.
        fx(() -> {
            globe.showFacts(code -> facts(java.util.List.of(new CountryCard.Section("Leitindex",
                    java.util.List.of(new CountryCard.Row("S&P 500  7.398,06  -0,28 %", "Stand Di. 29.12."))))));
            return null;
        });
        java.util.List<Node> withIndex = fx(this::cardRows);
        assertEquals(rows.size() + 2, withIndex.size());
        fx(() -> {
            globe.showFacts(code -> facts(java.util.List.of(new CountryCard.Section("Leitindex",
                    java.util.List.of(new CountryCard.Row("S&P 500  7.401,10  -0,24 %", "Stand Di. 29.12."))))));
            return null;
        });
        java.util.List<Node> moved = fx(this::cardRows);
        for (int row = 0; row < withIndex.size(); row++) assertTrue(withIndex.get(row) == moved.get(row), "row " + row + " was rebuilt");
        assertTrue(fx(() -> card.lookupAll(".label").stream().anyMatch(label -> "S&P 500  7.401,10  -0,24\u00a0%".equals(((javafx.scene.control.Label) label).getText()))));
    }

    private static GlobeView.CountryFacts facts(java.util.List<CountryCard.Section> sections) {
        return new GlobeView.CountryFacts(true, sections, "", "Nichts hinterlegt.");
    }

    private java.util.List<Node> cardRows() {
        return java.util.List.copyOf(((VBox) ((ScrollPane) globe.lookup(".globe-card-body")).getContent()).getChildren());
    }

    @Test void theCardFoldsUpToItsNameAndStaysSoForEveryOtherCountry() throws Exception {
        java.util.List<Boolean> told = new java.util.ArrayList<>();
        fx(() -> {
            stage.setWidth(1000);
            globe.card().onFold(told::add);
            globe.showFacts(code -> facts(java.util.List.of(new CountryCard.Section("Leitindex", java.util.List.of(new CountryCard.Row("Index " + code, "Stand heute"))))));
            globe.select("CN");
            return null;
        });
        settle();
        Region card = fx(() -> (Region) globe.lookup(".globe-card"));
        Button arrow = fx(() -> (Button) card.lookup(".icon-button"));
        double whole = fx(card::getHeight);
        assertTrue(whole > 80, "whole at first: " + whole);

        fx(() -> {
            arrow.fire();
            return null;
        });
        settle();
        double name = fx(card::getHeight);
        assertTrue(name < 48, "folded up it is its name: " + name);
        assertEquals("Aufklappen", fx(() -> arrow.getTooltip().getText()));
        // Another country changes the name and nothing else.
        fx(() -> {
            globe.select("DE");
            return null;
        });
        settle();
        assertEquals("Deutschland", fx(() -> ((Label) card.lookup(".globe-card-title")).getText()));
        assertEquals(name, fx(card::getHeight), 0.5);

        // The mouse resting on it shows it whole, and only for as long.
        fx(() -> {
            mouse(card, MouseEvent.MOUSE_ENTERED, 900, 30);
            return null;
        });
        Thread.sleep((long) demo.ui.fx.ui.TooltipDelay.get().millis() + 200);
        settle();
        assertTrue(fx(card::getHeight) > 80, "whole while the mouse is there");
        assertTrue(fx(globe.card()::folded), "and still folded for good");
        fx(() -> {
            mouse(card, MouseEvent.MOUSE_EXITED, 500, 500);
            return null;
        });
        Thread.sleep(400);
        settle();
        assertEquals(name, fx(card::getHeight), 0.5, "gone with the mouse");
        fx(() -> {
            arrow.fire();
            return null;
        });
        settle();
        assertTrue(fx(card::getHeight) > 80);
        assertEquals(java.util.List.of(true, false), told, "the window keeps what the user wants");
    }

    @Test void aRowOfTheCardOpensWhatItNamesAndALongCardStaysInTheWindow() throws Exception {
        java.util.List<String> opened = new java.util.ArrayList<>();
        fx(() -> {
            stage.setWidth(1000);
            stage.setHeight(420);
            globe.card().onRow(opened::add);
            java.util.List<CountryCard.Row> rows = java.util.stream.IntStream.range(0, 20)
                    .mapToObj(number -> new CountryCard.Row("Vorgang " + number, "läuft seit gestern", "case-" + number)).toList();
            globe.showFacts(code -> facts(java.util.List.of(new CountryCard.Section("20 laufende Vorgänge", rows))));
            globe.select("US");
            return null;
        });
        settle();
        fx(() -> {
            Region card = (Region) globe.lookup(".globe-card");
            assertTrue(card.getBoundsInParent().getMaxY() <= globe.getHeight(), "the card ends inside the window: " + card.getBoundsInParent());
            Node row = globe.lookupAll(".globe-card-link").stream().filter(link -> "case-1".equals(link.getUserData())).findFirst().orElseThrow();
            Node words = row.lookup(".label");
            Event.fireEvent(words, new MouseEvent(MouseEvent.MOUSE_CLICKED, 3, 3, 3, 3, MouseButton.PRIMARY, 1,
                    false, false, false, false, false, false, false, true, false, true, new javafx.scene.input.PickResult(words, 3, 3)));
            return null;
        });
        assertEquals(java.util.List.of("case-1"), opened);
    }

    /**
     * The globe does not rely on the window around it to be laid out. Inside a host that drops every request for
     * a layout pass, a clicked country's card still stands there with the next frame, every name on the globe
     * shows its text, and the note under the pointer has the size of its text.
     */
    @Test void cardNamesAndNoteAppearThoughTheHostDropsLayoutRequests() throws Exception {
        assumeTrue(fx(globe::threeD), "no 3D scene on this machine");
        boolean[] deaf = {false};
        fx(() -> {
            frame.getChildren().clear();
            javafx.scene.layout.Pane host = new javafx.scene.layout.Pane(globe) {
                @Override public void requestLayout() {
                    if (!deaf[0]) super.requestLayout();
                }

                @Override protected void layoutChildren() {
                    globe.resizeRelocate(0, 0, getWidth(), getHeight());
                }
            };
            frame.getChildren().add(host);
            stage.setWidth(900);
            stage.setHeight(700);
            return null;
        });
        settle();
        deaf[0] = true;
        String[] countries = {"RU", "CN", "US", "DE", "JP", "BR", "GB", "FR"};
        for (int round = 0; round < countries.length; round++) {
            String country = countries[round];
            int turn = round;
            fx(() -> {
                // Data arriving, the clock ticking and the hand turning the globe, all between two frames.
                globe.flyTo(20 + turn * 5, -150 + turn * 45);
                globe.showSigns(java.util.List.of());
                globe.showFacts(code -> facts(java.util.List.of(new CountryCard.Section("Leitindex",
                        java.util.List.of(new CountryCard.Row("Index " + turn, "Kurs wird geladen …"))))));
                globe.refresh();
                globe.select(country);
                return null;
            });
            // One frame later, not after the flight: the card must not wait for anything.
            frames(2);
            fx(() -> {
                javafx.scene.layout.Region card = (javafx.scene.layout.Region) globe.lookup(".globe-card");
                assertTrue(card.isVisible() && card.getWidth() > 100 && card.getHeight() > 40,
                        country + ": the card stands there, " + card.getWidth() + " x " + card.getHeight());
                for (Node line : card.lookupAll(".label")) written((javafx.scene.control.Label) line, country + " card");
                return null;
            });
            Thread.sleep(750);
            frames(2);
            fx(() -> {
                int named = 0;
                for (Node name : globe.lookupAll(".globe-label")) {
                    if (!name.isVisible()) continue;
                    named++;
                    written((javafx.scene.control.Label) name, country + " name");
                }
                assertTrue(named > 0, country + ": some trading place is named");
                for (Node count : globe.lookupAll(".globe-badge")) {
                    if (count.isVisible()) written((javafx.scene.control.Label) count, country + " count");
                }
                return null;
            });
        }
        // The note under the pointer: a short name, then a long one.
        SubScene scene = fx(() -> (SubScene) globe.getChildren().stream().filter(SubScene.class::isInstance).findFirst().orElseThrow());
        for (double[] place : new double[][] {{48, 2}, {62, 95}, {-10, -52}, {60, 100}, {36, 138}, {64, 90}}) {
            fx(() -> {
                globe.flyTo(place[0], place[1]);
                return null;
            });
            Thread.sleep(750);
            frames(2);
            robot(scene, 0.5, 0.5);
            frames(3);
            fx(() -> {
                javafx.scene.control.Label note = (javafx.scene.control.Label) globe.lookup(".globe-hover");
                assertTrue(note.isVisible(), "a country lies under the pointer at " + place[0] + ", " + place[1]);
                written(note, "note");
                return null;
            });
            robot(scene, 0.05, 0.95);
        }
    }

    /** The label shows its whole text inside its own box. */
    private static void written(javafx.scene.control.Label label, String what) {
        javafx.scene.text.Text text = (javafx.scene.text.Text) label.lookup(".text");
        String where = what + " '" + label.getText() + "'";
        assertTrue(text != null, where + ": no text node");
        if (!label.isWrapText()) assertEquals(label.getText(), text.getText(), where + ": shows another text");
        assertFalse(text.getText().isEmpty(), where + ": empty");
        Bounds drawn = text.getBoundsInParent();
        // Two pixels of room: the bounds of a bold text reach a little beyond its advance width.
        assertTrue(drawn.getWidth() > 0 && drawn.getMinX() >= -2 && drawn.getMaxX() <= label.getWidth() + 2
                && drawn.getMinY() >= -2 && drawn.getMaxY() <= label.getHeight() + 2,
                where + ": text " + drawn + " outside its box " + label.getWidth() + " x " + label.getHeight());
        // The name on the card takes the whole line up to the arrow.
        double room = label.isWrapText() || label.getStyleClass().contains("globe-card-title") ? 400 : 1.0;
        assertEquals(label.prefWidth(-1), label.getWidth(), room, where + ": box not the size of the text");
    }

    /** Move the real pointer to a place of the scene, given as shares of its width and height. */
    private static void robot(SubScene scene, double shareX, double shareY) throws Exception {
        fx(() -> {
            Bounds onScreen = scene.localToScreen(scene.getBoundsInLocal());
            new javafx.scene.robot.Robot().mouseMove(onScreen.getMinX() + onScreen.getWidth() * shareX,
                    onScreen.getMinY() + onScreen.getHeight() * shareY);
            return null;
        });
    }

    /** Wait until so many whole frames have been put together. */
    private static void frames(int count) throws Exception {
        java.util.concurrent.CountDownLatch drawn = new java.util.concurrent.CountDownLatch(1);
        fx(() -> {
            new javafx.animation.AnimationTimer() {
                private int started;

                @Override public void handle(long now) {
                    // A timer runs at the start of a frame: the frame before it is complete by then.
                    if (++started <= count) return;
                    stop();
                    drawn.countDown();
                }
            }.start();
            return null;
        });
        assertTrue(drawn.await(60, TimeUnit.SECONDS), "frames are put together");
    }

    private static void mouse(Node target, EventType<MouseEvent> type, double screenX, double screenY) {
        boolean down = type != MouseEvent.MOUSE_RELEASED;
        Event.fireEvent(target, new MouseEvent(type, screenX, screenY, screenX, screenY, MouseButton.PRIMARY, 1,
                false, false, false, false, down, false, false, false, false, false, null));
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private static void settle() throws Exception {
        for (int pulse = 0; pulse < 4; pulse++) {
            Thread.sleep(60);
            fx(() -> null);
        }
    }
}
