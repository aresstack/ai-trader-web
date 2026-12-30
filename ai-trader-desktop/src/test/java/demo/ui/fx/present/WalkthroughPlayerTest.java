package demo.ui.fx.present;

import demo.ui.fx.DemoDesk;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A tour through the windows of the assembled application in demo mode: its order, its pace and how the user steers it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WalkthroughPlayerTest {
    @TempDir Path home;
    private DemoDesk desk;

    /** Says a sentence as soon as the test lets it, and remembers what it was asked. */
    private static final class Said implements Narrator {
        final List<String> texts = new CopyOnWriteArrayList<>();
        final AtomicBoolean quick = new AtomicBoolean(true);
        final AtomicInteger stopped = new AtomicInteger();

        @Override public Saying say(String text) {
            texts.add(text);
            return new Saying() {
                @Override public boolean over() {
                    return quick.get();
                }

                @Override public void stop() {
                    stopped.incrementAndGet();
                }
            };
        }

        @Override public Saying again(String text) {
            Saying said = say(text);
            texts.set(texts.size() - 1, "noch einmal: " + text);
            return said;
        }
    }

    @BeforeEach void start() throws Exception {
        desk = DemoDesk.open(home);
    }

    @AfterEach void stop() throws Exception {
        desk.close();
    }

    @Test void theStepsFollowEachOtherAndTheUserDoesTheirPart() throws Exception {
        Stagehand hands = Stagehand.get();
        Said said = new Said();
        List<String> states = new CopyOnWriteArrayList<>();
        AtomicInteger drawn = new AtomicInteger();
        Walkthrough tour = new Walkthrough("Zeitraum", List.of(
                Step.of("Das ist der Chart.", Move.open("chart", "Demo Bank AG"), Move.point("chart", "Chart-Einstellungen")),
                Step.of("Hier stelle ich ein halbes Jahr ein.", Move.set("chart", "Zeitraum", "6 Monate"), Move.run("Zählen", drawn::incrementAndGet)),
                Step.of("Jetzt du: Nimm die Linie.", Move.point("chart", "Darstellung")).until(Until.stands("chart", "Darstellung", "Linie")),
                Step.of("Öffne die Nachrichten.").until(Until.opened("news")),
                Step.of("Fertig.").until(Until.click())));
        assertEquals(List.of(), tour.problems());
        hands.close("news");
        // The desk comes with charts of its own: the one the tour opens is meant.
        String chart = hands.open("chart", "Demo Bank AG");
        hands.set(chart, "Zeitraum", "3 Monate");
        hands.set(chart, "Darstellung", "Kerzen");

        WalkthroughPlayer player = new WalkthroughPlayer(tour, said)
                .onChange(now -> states.add(now.step() + " " + now.state() + (now.waited().isZero() ? "" : " …")));
        player.start();
        await("the third step waits", () -> states.contains("3 WAITING"));
        assertEquals(Optional.of("6 Monate"), hands.value(chart, "Zeitraum"));
        assertTrue(Stagehand.menuOpen(), "the way to the setting is shown in the open menu");
        assertEquals(Optional.of(player), WalkthroughPlayer.running());
        await("it says how long it has been waiting", () -> states.contains("3 WAITING …"));

        hands.set(chart, "Darstellung", "Linie");
        await("what the user did is seen", () -> states.contains("3 MET"));
        await("the fourth step waits", () -> states.contains("4 WAITING"));
        hands.open("news", "");
        await("the last step waits", () -> states.contains("5 WAITING"));

        player.back();
        await("the step before is shown once more and is over at once", () -> states.stream().filter("5 WAITING"::equals).count() == 2);
        player.next();
        WalkthroughPlayer.Report report = player.await(() -> false);
        assertEquals(WalkthroughPlayer.Ending.COMPLETE, report.ending());
        assertEquals(List.of(), report.problems());
        assertEquals(List.of(), report.skipped());
        assertEquals(List.of("Das ist der Chart.", "Hier stelle ich ein halbes Jahr ein.", "Jetzt du: Nimm die Linie.", "Öffne die Nachrichten.",
                "Fertig.", "noch einmal: Öffne die Nachrichten.", "noch einmal: Fertig."), said.texts);
        assertEquals(1, drawn.get());
        assertEquals("5 DONE", states.get(states.size() - 1));
        assertEquals(Optional.empty(), WalkthroughPlayer.running());
        assertFalse(onFx(() -> Spotlight.get().showing()), "the frame goes with the tour");
    }

    @Test void theUserPausesSkipsAndEndsIt() throws Exception {
        Stagehand hands = Stagehand.get();
        String chart = hands.open("chart", "Demo Bank AG");
        Said said = new Said();
        said.quick.set(false);
        List<String> states = new CopyOnWriteArrayList<>();
        AtomicInteger once = new AtomicInteger();
        Walkthrough tour = new Walkthrough("", List.of(
                Step.of("Eins.", Move.point("chart", "Chart-Einstellungen")),
                Step.of("Zwei.", Move.run("Zählen", once::incrementAndGet), Move.set("chart", "Zeitraum", "1 Monat"), Move.point("chart", "Indikatoren")),
                Step.of("Drei.").until(Until.when("Warte.", () -> false)),
                Step.of("Vier.")));
        WalkthroughPlayer player = new WalkthroughPlayer(tour, said).onChange(now -> states.add(now.step() + " " + now.state()));
        player.start();
        await("the first step is framed", () -> onFx(() -> Spotlight.get().bounds() != null));

        player.pause();
        await("it stands still", () -> states.contains("1 PAUSED"));
        assertEquals(1, said.stopped.get(), "silent at once");
        assertTrue(onFx(() -> Spotlight.get().showing()), "the frame stays");
        player.resume();
        await("its sentence is said again", () -> said.texts.contains("noch einmal: Eins."));

        player.next();
        await("the second step is shown", () -> said.texts.contains("Zwei."));
        // Whoever goes on early still gets what later steps build on.
        player.next();
        await("the third step", () -> said.texts.contains("Drei."));
        assertEquals(Optional.of("1 Monat"), hands.value(chart, "Zeitraum"), () -> player.problems().toString());
        player.back();
        await("the second step again", () -> said.texts.contains("noch einmal: Zwei."));
        player.next();
        await("the third step again", () -> said.texts.contains("noch einmal: Drei."));
        assertEquals(1, once.get(), "what draws is not done twice");
        player.next();
        await("the fourth step", () -> said.texts.contains("Vier."));

        player.end();
        WalkthroughPlayer.Report report = player.await(() -> false);
        assertEquals(WalkthroughPlayer.Ending.STOPPED, report.ending());
        assertEquals(4, report.step());
        assertEquals(List.of(3), report.skipped());
    }

    @Test void aLessonPutsItsQuestionOnTheCard() throws Exception {
        Button answer = onFx(() -> new Button("Zwölf"));
        Rectangle picture = onFx(() -> new Rectangle(440, 200));
        Walkthrough tour = new Walkthrough("", List.of(
                Step.of("Wie viele Monate hat ein Jahr?", Move.open("chart", "Demo Bank AG"), Move.point("chart", "Chart-Einstellungen")).until(Until.told()),
                Step.of("So sieht es aus.").until(Until.click()),
                Step.of("Und so ohne Bild.").until(Until.click())));
        Said said = new Said();
        WalkthroughPlayer player = new WalkthroughPlayer(tour, said);
        onFx(() -> {
            answer.setOnAction(event -> player.next());
            return null;
        });
        StepCard.show(player, now -> now.step() == 1 ? answer : now.step() == 2 ? picture : null);
        player.start();

        await("the question waits for its answer", () -> player.now().state() == WalkthroughPlayer.State.WAITING);
        await("the answer stands between the sentence and the buttons", () -> onFx(() -> answer.getParent() != null
                && answer.getParent().getChildrenUnmodifiable().indexOf(answer) == 1 && Spotlight.get().bounds() != null));
        Region card = onFx(() -> (Region) answer.getParent());
        assertEquals(320, onFx(card::getWidth));
        onFx(() -> {
            answer.fire();
            return null;
        });
        await("the picture has the room it needs", () -> onFx(() -> answer.getParent() == null && picture.getParent() == card && card.getWidth() > 440));
        assertTrue(onFx(() -> picture.localToScene(picture.getLayoutBounds()).getMaxX() < card.localToScene(card.getLayoutBounds()).getMaxX()));
        player.next();
        await("the card is as small as before", () -> onFx(() -> picture.getParent() == null && card.getWidth() == 320));
        player.end();
        player.await(() -> false);
        await("it goes with the tour", () -> onFx(() -> card.getScene() == null));
    }

    /** Words beside the frame of the step before would be about something else. */
    @Test void theFrameComesWithTheWords() throws Exception {
        Stagehand hands = Stagehand.get();
        String chart = hands.open("chart", "Demo Bank AG");
        hands.close("news");
        List<Optional<Node>> framed = new CopyOnWriteArrayList<>();
        Walkthrough tour = new Walkthrough("", List.of(
                Step.of("Das sind die Einstellungen des Charts.", Move.point("chart", "Chart-Einstellungen")),
                Step.of("Das sind die Indikatoren.", Move.point("chart", "Indikatoren")),
                Step.of("Hier wähle ich ein halbes Jahr.", Move.set("chart", "Zeitraum", "6 Monate")),
                Step.of("Und hier stehen die Nachrichten.", Move.open("news"), Move.point("news", "Suchen"))));
        WalkthroughPlayer player = new WalkthroughPlayer(tour, new Said());
        player.onChange(now -> {
            if (now.state() == WalkthroughPlayer.State.SHOWING) framed.add(Stagehand.onFx(() -> Optional.ofNullable(Spotlight.get().target())));
        });
        player.start();
        assertEquals(WalkthroughPlayer.Ending.COMPLETE, player.await(() -> false).ending(), () -> player.problems().toString());
        assertEquals(Optional.empty(), framed.get(0), "at the beginning there is nothing the words could be mistaken for, so they come at once");
        assertTrue(framed.get(1).isPresent());
        assertTrue(framed.get(2).isPresent());
        assertNotEquals(framed.get(1), framed.get(2), "each step has its own frame when its words begin");
        assertEquals(Optional.of("6 Monate"), hands.value(chart, "Zeitraum"));
        assertEquals(Optional.empty(), framed.get(3), "while a window opens its words can be read, and the old frame is gone");
    }

    /** Looks at every picture that reaches the screen: which words stood there with which frame. */
    @Test void noPictureMixesTwoSteps() throws Exception {
        Stagehand.get().open("chart", "Demo Bank AG");
        Walkthrough tour = new Walkthrough("", List.of(
                Step.of("Das sind die Einstellungen des Charts.", Move.point("chart", "Chart-Einstellungen")),
                Step.of("Das sind die Indikatoren.", Move.point("chart", "Indikatoren")),
                Step.of("Das ist der Zeitraum.", Move.point("chart", "Zeitraum"))));
        WalkthroughPlayer player = new WalkthroughPlayer(tour, new Said());
        Map<String, Set<Node>> seen = new LinkedHashMap<>();
        Runnable look = () -> {
            Node card = desk.stage().getScene().lookup("#step-card");
            Node frame = desk.stage().getScene().lookup("#advisor-spotlight");
            if (card == null || frame == null || !frame.isVisible() || frame.getOpacity() == 0) return;
            seen.computeIfAbsent(((Label) card.lookup(".step-text")).getText(), words -> new HashSet<>()).add(Spotlight.get().target());
        };
        StepCard.show(player);
        onFx(() -> {
            desk.stage().getScene().addPostLayoutPulseListener(look);
            return null;
        });
        player.start();
        assertEquals(WalkthroughPlayer.Ending.COMPLETE, player.await(() -> false).ending(), () -> player.problems().toString());
        onFx(() -> {
            desk.stage().getScene().removePostLayoutPulseListener(look);
            return null;
        });
        assertEquals(List.of("Das sind die Einstellungen des Charts.", "Das sind die Indikatoren.", "Das ist der Zeitraum."), List.copyOf(seen.keySet()));
        seen.forEach((words, frames) -> assertEquals(1, frames.size(), () -> "\"" + words + "\" stood beside " + frames));
    }

    @Test void theCardGetsNarrowBesideAWindowThatLeavesOnlyAStrip() throws Exception {
        Walkthrough tour = new Walkthrough("", List.of(Step.of("Hier oben links steht das Menü mit allen Fenstern und den Einstellungen.",
                Move.point("programm", "Menü")).until(Until.click())));
        WalkthroughPlayer player = new WalkthroughPlayer(tour, new Said());
        StepCard.show(player);
        player.start();
        await("the card is there", () -> onFx(() -> Spotlight.get().bounds() != null && desk.stage().getScene().getRoot().lookup("#step-card") != null));
        Region card = onFx(() -> (Region) desk.stage().getScene().getRoot().lookup("#step-card"));
        await("it is as wide as ever", () -> onFx(card::getWidth) == 320);
        Stage over = onFx(() -> {
            Stage stage = new Stage(StageStyle.UNDECORATED);
            stage.initOwner(desk.stage());
            stage.setScene(new Scene(new Pane()));
            stage.setX(desk.stage().getX() + desk.stage().getScene().getX() + 240);
            stage.setY(desk.stage().getY());
            stage.setWidth(desk.stage().getWidth() - 480);
            stage.setHeight(desk.stage().getHeight());
            stage.show();
            return stage;
        });
        await("it stands beside the window", () -> onFx(() -> card.localToScene(card.getLayoutBounds()).getMaxX() <= 240 && card.getWidth() >= 200));
        onFx(() -> {
            over.close();
            return null;
        });
        await("it has its width back", () -> onFx(card::getWidth) == 320);
        player.end();
        player.await(() -> false);
    }

    /** Framing something at the very edge of a window is no reason to move the window. */
    @Test void aWindowStaysWhereItIsWhenSomethingInItIsFramed() throws Exception {
        Stagehand hands = Stagehand.get();
        String window = hands.open("screener", "");
        await("its list is filled", () -> hands.missing(window, "Zeile 1").isEmpty());
        Bounds before = onFx(() -> hands.place(window, hands.scene()));
        hands.point(window, "Zeile 1", "");
        assertTrue(onFx(() -> Spotlight.get().wanted().getMinX()) < before.getMinX() + 8, "the row begins at the window's own edge");
        Thread.sleep(300);
        assertEquals(before, onFx(() -> hands.place(window, hands.scene())));
    }

    /** The last part of a page may take seconds to arrive. A sentence about the page does not wait for it, work in it does. */
    @Test void onlyAWindowOneWorksInIsWaitedFor() throws Exception {
        String window = Stagehand.get().open("alerts", "");
        ProgressIndicator fetching = onFx(ProgressIndicator::new);
        onFx(() -> {
            ((BorderPane) Stagehand.get().panel(window).node()).setTop(fetching);
            return null;
        });
        Said said = new Said();
        WalkthroughPlayer look = new WalkthroughPlayer(new Walkthrough("", List.of(Step.of("Hier stehen deine Alarme.", Move.open("alerts", "")).until(Until.click()))), said);
        long begun = System.nanoTime();
        look.start();
        await("it speaks", () -> !said.texts.isEmpty());
        assertTrue(Duration.ofNanos(System.nanoTime() - begun).toMillis() < 4500, "nobody listens to silence until everything is there");

        AtomicBoolean fetched = new AtomicBoolean();
        AtomicReference<Boolean> worked = new AtomicReference<>();
        WalkthroughPlayer work = new WalkthroughPlayer(new Walkthrough("", List.of(Step.of("Hier trage ich etwas ein.", Move.open("alerts", ""), Move.run("Eintragen", () -> {
            worked.set(fetched.get());
            return null;
        })).until(Until.click()))), said);
        work.start();
        Thread.sleep(2000);
        onFx(() -> {
            fetched.set(true);
            fetching.setProgress(1);
            return null;
        });
        await("it works in the window", () -> worked.get() != null);
        assertTrue(worked.get(), "not before everything is there");
        work.end();
        work.await(() -> false);
    }

    /** A window at the side is hardly wider than the card, which would hide the very list it speaks about. */
    @Test void theCardStandsBesideANarrowWindow() throws Exception {
        Stagehand hands = Stagehand.get();
        String list = hands.open("watchlist", "");
        await("its rows are there", () -> hands.missing(list, "Zeile 2").isEmpty());
        WalkthroughPlayer player = new WalkthroughPlayer(new Walkthrough("", List.of(
                Step.of("Hier stehen deine Werte.", Move.open("watchlist", ""), Move.point("watchlist", "Zeile 2")).until(Until.click()),
                Step.of("Klick irgendeinen davon an.").until(Until.selected("watchlist", "Diesen gibt es nicht")))), new Said());
        StepCard.show(player);
        player.start();
        await("the row is framed", () -> player.now().step() == 1 && player.now().state() == WalkthroughPlayer.State.WAITING && onFx(() -> Spotlight.get().bounds() != null));
        Thread.sleep(300);
        desk.shot("card-beside-narrow-window.png");
        assertEquals(List.of(), onFx(() -> covered(hands, list)));
        player.next();
        await("it is the user's turn", () -> player.now().step() == 2 && player.now().state() == WalkthroughPlayer.State.WAITING);
        Thread.sleep(300);
        assertEquals(List.of(), onFx(() -> covered(hands, list)), "nor while the user has something to do in it");
        player.end();
        player.await(() -> false);
    }

    /** Where the card hides something of this window; on the JavaFX thread. */
    private static List<Bounds> covered(Stagehand hands, String window) {
        Node card = hands.scene().getRoot().lookup("#step-card");
        Bounds words = card.localToScene(card.getLayoutBounds()), place = hands.place(window, hands.scene());
        return words.intersects(place) ? List.of(words, place) : List.of();
    }

    @Test void whatIsNotThereIsFoundBeforeAnythingIsSaid() throws Exception {
        Walkthrough tour = new Walkthrough("", List.of(
                Step.of("Der Chart.", Move.open("chart", "Demo Bank AG")),
                new Step("falsch", "Hier ist die Zeitmaschine.", List.of(Move.point("chart", "Zeitmaschine")), null),
                Step.of("Und hier geht es weiter.", Move.set("chart", "Zeitraum", "100 Jahre"), Move.tool("gibt_es_nicht", Map.of()))));
        List<Walkthrough.Problem> problems = tour.problems();
        assertEquals(List.of(2, 3, 3), problems.stream().map(Walkthrough.Problem::step).toList(), problems.toString());
        assertEquals("falsch", problems.get(0).id());
        assertTrue(problems.get(0).text().contains("Zeitmaschine"), problems.toString());

        Said said = new Said();
        WalkthroughPlayer strict = new WalkthroughPlayer(tour, said).stopAtProblem(true);
        strict.start();
        WalkthroughPlayer.Report report = strict.await(() -> false);
        assertEquals(WalkthroughPlayer.Ending.PROBLEM, report.ending());
        assertEquals(2, report.step());
        assertEquals(List.of("Der Chart."), said.texts, "nothing is said about what is not there");

        said.texts.clear();
        WalkthroughPlayer lenient = new WalkthroughPlayer(tour, said);
        lenient.start();
        report = lenient.await(() -> false);
        assertEquals(WalkthroughPlayer.Ending.COMPLETE, report.ending());
        assertEquals(3, report.problems().size(), report.problems().toString());
        assertEquals(3, said.texts.size());
    }

    @Test void aTaskNobodyDoesEndsAfterAWhileAndTheNextTourTakesOver() throws Exception {
        Said said = new Said();
        WalkthroughPlayer waiting = new WalkthroughPlayer(new Walkthrough("", List.of(
                Step.of("Drück auf Aktualisieren.", Move.open("chart", "Demo Bank AG"), Move.point("chart", "Aktualisieren")).until(Until.pressed("chart", "Aktualisieren")))), said)
                .patience(Duration.ofSeconds(1));
        waiting.start();
        assertEquals(WalkthroughPlayer.Ending.NOBODY, waiting.await(() -> false).ending());
        assertEquals(List.of(), waiting.problems());

        WalkthroughPlayer first = new WalkthroughPlayer(new Walkthrough("", List.of(
                Step.of("Drück auf Aktualisieren.", Move.point("chart", "Aktualisieren")).until(Until.pressed("chart", "Aktualisieren")))), said);
        first.start();
        await("the frame is up", () -> onFx(() -> Spotlight.get().bounds() != null));
        await("it waits", () -> first.now().state() == WalkthroughPlayer.State.WAITING);
        onFx(() -> {
            ((javafx.scene.control.ButtonBase) Spotlight.get().target()).fire();
            return null;
        });
        assertEquals(WalkthroughPlayer.Ending.COMPLETE, first.await(() -> false).ending());

        WalkthroughPlayer endless = new WalkthroughPlayer(new Walkthrough("", List.of(Step.of("Warte.").until(Until.told()))), said);
        endless.start();
        WalkthroughPlayer after = new WalkthroughPlayer(new Walkthrough("", List.of(Step.of("Neu.", Move.point("chart", "Aktualisieren")).until(Until.click()))), said);
        after.start();
        assertEquals(WalkthroughPlayer.Ending.STOPPED, endless.await(() -> false).ending());
        await("the new one has the frame", () -> after.now().state() == WalkthroughPlayer.State.WAITING);
        assertTrue(onFx(() -> Spotlight.get().showing()));
        AtomicBoolean cancelled = new AtomicBoolean(true);
        assertEquals(WalkthroughPlayer.Ending.STOPPED, after.await(cancelled::get).ending());
    }
}
