package demo.ui.fx;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.present.Narrator;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.present.WalkthroughPlayer;
import demo.ui.fx.tool.AssistantTool;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An advisor shows something in several steps: its sentences, its voice and the windows keep pace. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorStepsTest {
    @TempDir Path home;
    private DemoDesk desk;
    private final AdvisorDesk conversations = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
    private volatile String told;

    @BeforeEach void start() throws Exception {
        desk = DemoDesk.open(home);
    }

    @AfterEach void stop() throws Exception {
        desk.close();
    }

    /** An advisor whose model calls view_steps with these steps and then says one more sentence. */
    private AdvisorReplies showing(List<Map<String, Object>> steps) {
        return new AdvisorReplies(conversations, (request, onText, cancelled) -> {
            onText.accept("Ich zeige es dir.");
            try {
                told = desk.call("view_steps", Map.of("title", "Zeitraum umstellen", "steps", steps));
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
            onText.accept("Das war es.");
            return "Ich zeige es dir.\n\nDas war es.";
        }, Clock.systemUTC());
    }

    private static Node card() throws Exception {
        return onFx(() -> Stagehand.get() == null ? null : javafx.stage.Window.getWindows().stream()
                .filter(window -> window.getScene() != null).map(window -> window.getScene().getRoot().lookup("#step-card"))
                .filter(java.util.Objects::nonNull).findFirst().orElse(null));
    }

    private static String says() throws Exception {
        Node card = card();
        return card == null ? "" : onFx(() -> ((Label) card.lookup(".step-text")).getText());
    }

    private static void press(String id) throws Exception {
        Node card = card();
        onFx(() -> {
            ((Button) card.lookup(id)).fire();
            return null;
        });
    }

    @Test void theStepsBecomePartOfTheAnswerAndTheUserSteersThemOnTheCard() throws Exception {
        AdvisorReplies replies = showing(List.of(
                Map.of("say", "Das ist der Chart der Demo Bank.", "window", "chart", "instrument", "Demo Bank AG", "point", "Chart-Einstellungen"),
                Map.of("say", "Hier stelle ich ein halbes Jahr ein.", "set", "Zeitraum", "value", "6 Monate"),
                Map.of("say", "Und jetzt du: Nimm ein Jahr.", "set", "Zeitraum", "value", "1 Jahr", "user", true)));
        conversations.ask("handel", "Wie stelle ich den Zeitraum um?");
        CompletableFuture<AdvisorMessage> answer = CompletableFuture.supplyAsync(() -> replies.answer("handel", null));

        await("the first step is framed and read on the card", () -> says().startsWith("Das ist der Chart") && onFx(() -> Spotlight.get().bounds() != null));
        Thread.sleep(300);
        desk.shot("steps-1");
        Node card = card();
        Bounds frame = onFx(() -> Spotlight.get().bounds());
        Bounds place = onFx(() -> card.localToScene(card.getLayoutBounds()));
        assertFalse(place.intersects(frame), "the card leaves the framed thing free: " + place + " / " + frame);
        assertTrue(onFx(() -> card.getScene().getWidth() >= place.getMaxX() && place.getMinX() >= 0 && card.getScene().getHeight() >= place.getMaxY()));
        assertFalse(Stagehand.get().read("programm", 5, 1, "").contains("Das ist der Chart"), "the card is no part of the window");

        press("#step-pause");
        await("it stands still", () -> WalkthroughPlayer.running().orElseThrow().now().state() == WalkthroughPlayer.State.PAUSED);
        press("#step-pause");
        press("#step-next");
        await("the second step", () -> says().startsWith("Hier stelle ich"));
        await("the user's turn", () -> says().startsWith("Und jetzt du")
                && WalkthroughPlayer.running().orElseThrow().now().state() == WalkthroughPlayer.State.WAITING);
        Node waiting = card();
        assertTrue(onFx(() -> waiting.lookup(".step-turn").isVisible()));
        desk.shot("steps-3");
        // The desk comes with charts of its own: the one in front is meant.
        String chart = Stagehand.get().window("chart").orElseThrow();
        assertEquals(Optional.of("6 Monate"), Stagehand.get().value(chart, "Zeitraum"));
        Stagehand.get().set(chart, "Zeitraum", "1 Jahr");

        assertEquals("Ich zeige es dir.\nDas ist der Chart der Demo Bank.\nHier stelle ich ein halbes Jahr ein.\nUnd jetzt du: Nimm ein Jahr.\n\nDas war es.",
                answer.get(20, TimeUnit.SECONDS).text());
        assertTrue(told.startsWith("Alle 3 Schritte sind gezeigt."), told);
        await("the card goes with the tour", () -> card() == null);
        assertFalse(onFx(() -> Spotlight.get().showing()));
    }

    private static void fire(Stage window, String text) throws Exception {
        onFx(() -> {
            window.getScene().getRoot().lookupAll(".button").stream().map(Button.class::cast).filter(button -> text.equals(button.getText()))
                    .findFirst().orElseThrow().fire();
            return null;
        });
    }

    /** The settings stand beside the desk; the card goes with the frame, and the user alone enters and saves something. */
    @Test void theStepsLeadThroughTheSettings() throws Exception {
        AdvisorReplies replies = showing(List.of(
                Map.of("say", "Hier steht der Ton der Alarme.", "window", "einstellungen", "point", "Meldungen > Ton"),
                Map.of("say", "Nimm einmal die Harfe.", "set", "Meldungen > Ton", "value", "Harfe", "user", true),
                Map.of("say", "Und jetzt speichern.", "press", "Speichern", "user", true),
                Map.of("say", "Weiter geht es im Chart.", "window", "chart", "point", "Chart-Einstellungen")));
        conversations.ask("handel", "Wie ändere ich den Alarmton?");
        CompletableFuture<AdvisorMessage> answer = CompletableFuture.supplyAsync(() -> replies.answer("handel", null));

        await("the setting is framed beside the desk", () -> says().startsWith("Hier steht der Ton") && onFx(() -> Spotlight.get().bounds() != null));
        Stage settings = onFx(() -> (Stage) DemoDesk.control("notice-sound", ComboBox.class).orElseThrow().getScene().getWindow());
        assertNotSame(desk.stage(), settings);
        Node card = card();
        assertSame(settings, onFx(() -> card.getScene().getWindow()), "the card stands beside the frame");
        assertFalse(onFx(() -> card.localToScene(card.getLayoutBounds()).intersects(Spotlight.get().bounds())));
        assertTrue(desk.call("view_list", Map.of()).contains("„Einstellungen“ heißt einstellungen und ist offen"));
        press("#step-next");

        await("the user's turn", () -> says().startsWith("Nimm einmal"));
        onFx(() -> {
            @SuppressWarnings("unchecked") ComboBox<Object> sound = DemoDesk.control("notice-sound", ComboBox.class).orElseThrow();
            Object harp = sound.getItems().stream().filter(item -> sound.getConverter().toString(item).equals("Harfe")).findFirst().orElseThrow();
            sound.getSelectionModel().select(harp);
            return null;
        });
        await("it goes on once it is chosen", () -> says().startsWith("Und jetzt speichern.") && onFx(() -> Spotlight.get().target() instanceof Button));
        fire(settings, "Speichern");
        await("the desk again", () -> says().startsWith("Weiter geht es"));
        assertFalse(onFx(settings::isShowing));
        Node there = card();
        assertSame(desk.stage(), onFx(() -> there.getScene().getWindow()));
        answer.get(20, TimeUnit.SECONDS);
        assertTrue(told.startsWith("Alle 4 Schritte sind gezeigt."), told);
        assertFalse(told.contains("Übersprungen"), told);
        assertEquals("harfe", NoticeSettings.get().current().sound());

        // Nothing is entered for the user, and a choice there is not is said before the sentence.
        String refused = desk.call("view_steps", Map.of("steps", List.of(Map.of("say", "Ich stelle ihn um.", "window", "einstellungen",
                "set", "Meldungen > Ton", "value", "Glocke"))));
        assertTrue(refused.contains("stellt nur der Nutzer selbst etwas ein"), refused);
        String unknown = desk.call("view_steps", Map.of("steps", List.of(Map.of("say", "Nimm das Nebelhorn.", "window", "einstellungen",
                "set", "Meldungen > Ton", "value", "Nebelhorn", "user", true))));
        assertTrue(unknown.contains("„Ton“ kennt „Nebelhorn“ nicht. Zur Wahl: Kein Ton, "), unknown);

        // Whoever closes the settings is done with them; nobody waits for a choice in a window that is gone.
        desk.call("view_steps", Map.of("steps", List.of(Map.of("say", "Nimm die Glocke.", "window", "einstellungen",
                "set", "Meldungen > Ton", "value", "Glocke", "user", true))));
        await("the user's turn", () -> onFx(() -> Spotlight.get().target() != null));
        fire(onFx(() -> (Stage) DemoDesk.control("notice-sound", ComboBox.class).orElseThrow().getScene().getWindow()), "Abbrechen");
        await("over", () -> desk.call("view_steps", Map.of()).equals("Der Schritt ist gezeigt. Übersprungen, ohne es selbst zu tun, hat er Schritt 1."));
        desk.call("view_point", Map.of("panel", "einstellungen", "target", "Ton"));
        // Nobody touched it: shown on the desk again, the settings make room.
        desk.call("view_point", Map.of("panel", "chart", "target", "Chart-Einstellungen"));
        assertTrue(onFx(() -> DemoDesk.control("notice-sound", ComboBox.class).isEmpty()));
    }

    @Test void aStepThatDoesNotWorkIsNotSaidAndTheModelLearnsWhy() throws Exception {
        AdvisorReplies replies = showing(List.of(
                Map.of("say", "Der Chart.", "window", "chart", "instrument", "Demo Bank AG"),
                Map.of("say", "Hier ist die Zeitmaschine.", "point", "Zeitmaschine")));
        conversations.ask("handel", "Zeig mir etwas.");
        AdvisorMessage answer = replies.answer("handel", null);
        assertEquals("Ich zeige es dir.\nDer Chart.\n\nDas war es.", answer.text());
        assertTrue(told.startsWith("Schritt 2 von 2 geht so nicht: „Zeitmaschine“ finde ich in diesem Fenster nicht."), told);
        assertTrue(told.contains("ab 2 noch einmal"), told);
    }

    @Test void whoeverAsksOnOrPressesEscapeGetsTheWordBack() throws Exception {
        List<Map<String, Object>> endless = List.of(Map.of("say", "Sieh dich in Ruhe um.", "window", "news", "user", true));
        conversations.ask("handel", "Zeig mir etwas.");
        CompletableFuture<AdvisorMessage> answer = CompletableFuture.supplyAsync(() -> showing(endless).answer("handel", null));
        await("it is shown", () -> says().startsWith("Sieh dich"));
        conversations.ask("handel", "Was heißt das Wort da?");
        answer.get(10, TimeUnit.SECONDS);
        assertTrue(told.contains("etwas Neues gesagt oder gefragt"), told);
        await("gone", () -> card() == null);

        answer = CompletableFuture.supplyAsync(() -> showing(endless).answer("handel", null));
        await("it is shown again", () -> says().startsWith("Sieh dich"));
        onFx(() -> {
            Node root = desk.stage().getScene().getRoot();
            root.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
            return null;
        });
        answer.get(10, TimeUnit.SECONDS);
        assertTrue(told.startsWith("Der Nutzer hat bei Schritt 1 von 1 beendet."), told);

        // An assistant outside does not wait for the end; it may ask how far the steps are.
        String outside = desk.call("view_steps", Map.of("steps", List.of(
                Map.of("say", "Eins.", "window", "news"), Map.of("say", "Sieh dich um.", "user", true))));
        assertTrue(outside.startsWith("Die Schritte laufen"), outside);
        await("it waits for the user", () -> desk.call("view_steps", Map.of()).startsWith("Schritt 2 von 2 wartet"));
        press("#step-end");
        await("over, and it learns how", () -> desk.call("view_steps", Map.of()).startsWith("Der Nutzer hat bei Schritt 2 von 2 beendet."));
        await("the card goes with it", () -> card() == null);
    }

    /** Speaks every sentence for a moment and tells what it does. */
    private static final class Voice implements AdvisorVoice {
        final List<String> log = new CopyOnWriteArrayList<>();
        volatile long lasts = 400;

        @Override public String listen() {
            return "";
        }

        @Override public Speaking speak() {
            throw new AssertionError("somebody follows the voice");
        }

        @Override public Speaking speak(String voice, Consumer<String> saying) {
            throw new AssertionError("the end of a sentence is needed as well");
        }

        @Override public Speaking speak(String voice, Sounding sounding) {
            return new Speaking() {
                private volatile boolean silent;

                @Override public void say(String piece) {
                    for (String sentence : piece.strip().split("(?<=[.!?])\\s+")) {
                        if (silent || sentence.isBlank()) continue;
                        // Fixed before anybody hears of the sentence: the test sets another time for the next one as soon as it does.
                        long time = lasts;
                        log.add(sentence);
                        sounding.begins(sentence, new Sound(22_050, new short[100]));
                        long until = System.currentTimeMillis() + time;
                        while (!silent && System.currentTimeMillis() < until) {
                            try {
                                Thread.sleep(10);
                            } catch (InterruptedException stopped) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                        }
                        sounding.ends();
                    }
                }

                @Override public void finish() {
                    log.add("(fertig)");
                }

                @Override public void breakOff() {
                    silent = true;
                    log.add("(still)");
                }
            };
        }
    }

    @Test void whileTheAnswerIsReadAloudTheStepsWaitForTheVoice() throws Exception {
        Voice voice = new Voice();
        // Nobody reads this as fast as the voice here speaks it, however busy the computer is meanwhile.
        String first = "Das ist der Chart, und in ihm siehst du den Kurs der Demo Bank vom ersten bis zum letzten Handelstag, den wir kennen.";
        AdvisorReplies replies = showing(List.of(
                Map.of("say", first, "window", "chart", "instrument", "Demo Bank AG"),
                Map.of("say", "Das hier dauert lange.", "point", "Chart-Einstellungen"),
                Map.of("say", "Das hier auch. Es sind zwei Sätze.", "point", "Indikatoren")));
        AssistantTool window = onFx(() -> new AssistantTool(conversations, replies, () -> null, () -> voice));
        onFx(() -> {
            window.show("handel");
            // Reading aloud by itself is off until the user presses play.
            if (!window.readsAloud()) ((Button) window.node().lookup("#advisor-auto-aloud")).fire();
            return null;
        });
        conversations.ask("handel", "Zeig mir etwas.");
        CompletableFuture<AdvisorMessage> answer = CompletableFuture.supplyAsync(() -> replies.answer("handel", null));
        await("the first step is spoken", () -> voice.log.contains(first));
        long spoken = System.currentTimeMillis();
        voice.lasts = 60_000;
        await("the second step comes with the voice, not after the time to read", () -> voice.log.contains("Das hier dauert lange."));
        assertTrue(System.currentTimeMillis() - spoken < Narrator.readingTime(first) - 1_000, "faster than reading");
        Thread.sleep(3_500);
        assertTrue(says().startsWith("Das hier dauert"), "slower than reading");

        voice.lasts = 300;
        press("#step-next");
        await("the voice falls silent and goes on with the next step", () -> voice.log.contains("Es sind zwei Sätze."));
        answer.get(20, TimeUnit.SECONDS);
        await("the rest of the answer is spoken as well", () -> voice.log.contains("(fertig)"));
        assertEquals(List.of("Ich zeige es dir.", first, "Das hier dauert lange.", "(still)", "Das hier auch.", "Es sind zwei Sätze.",
                "Das war es.", "(fertig)"), voice.log);
        onFx(() -> {
            window.close();
            return null;
        });
    }
}
