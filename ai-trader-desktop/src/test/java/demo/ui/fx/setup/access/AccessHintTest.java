package demo.ui.fx.setup.access;

import demo.ui.fx.setup.access.AccessState.Kind;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A window that lacks an access says so in one sentence, and the click beside it leads to what helps. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AccessHintTest {
    private static final String SENTENCE = "Ohne sie bleibt die Tabelle leer.";
    private final AtomicInteger there = new AtomicInteger();
    private Stage stage;
    private AccessHint hint;

    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this run started it.
        }
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (stage != null) stage.close();
            return null;
        });
    }

    @Test void aMissingKeyLeadsToItsLineOfThePageAndTheWindowLoadsOnceItIsThere() throws Exception {
        FakeAccess access = new FakeAccess("news", Kind.MISSING);
        Accesses accesses = access.alone();
        List<String> opened = new ArrayList<>();
        accesses.openWith((owner, id) -> opened.add((owner == stage) + " " + id));
        show(accesses, "news");
        assertEquals(SENTENCE + " [Einrichten]", said());

        click();
        assertEquals(List.of("true news"), opened);
        assertEquals(0, there.get());

        access.answers(Kind.WORKS);
        assertEquals("", said());
        assertEquals(1, there.get(), "what was missing is loaded without another click");
        access.answers(Kind.WORKS);
        onFx(() -> null);
        assertEquals(1, there.get(), "a second check of what works is no news");
    }

    @Test void whatWorksOrIsNotWorthALineSaysNothing() throws Exception {
        FakeAccess access = new FakeAccess("news", Kind.WORKS);
        show(access.alone(), "news");
        assertEquals("", said());
        assertEquals(1, access.asked.get(), "asked once, because nobody had asked before");
        assertEquals(0, there.get(), "it never was missing for this window");
        access.answers(Kind.SILENT);
        assertEquals("", said(), "a provider that does not answer is not the user's to repair");
        access.answers(Kind.REFUSED);
        assertEquals("Quelle news lehnt den Schlüssel ab. [Einrichten]", said());

        onFx(() -> {
            stage.close();
            hint = new AccessHint(null, "news", SENTENCE);
            stage.setScene(new Scene(new VBox(hint)));
            return null;
        });
        assertEquals("", said(), "a window that is tested alone has no accesses");
        onFx(() -> {
            hint = new AccessHint(access.alone(), "unknown", SENTENCE);
            stage.setScene(new Scene(new VBox(hint)));
            return null;
        });
        assertEquals("", said());
    }

    @Test void theLoginStartsRightHere() throws Exception {
        AtomicInteger started = new AtomicInteger();
        FakeAccess access = new FakeAccess("comdirect", Kind.SIGNED_OUT);
        access.with("Anmelden", () -> {
            started.incrementAndGet();
            throw new IllegalStateException("Der Browser lässt sich nicht starten.");
        });
        show(access.alone(), "comdirect");
        assertEquals(SENTENCE + " [Anmelden]", said());
        click();
        assertEquals(1, started.get());
        assertEquals("Der Browser lässt sich nicht starten. [Anmelden]", said(), "and says why it did not work");
    }

    @Test void whatIsSwitchedOffIsSwitchedOn() throws Exception {
        FakeAccess access = new FakeAccess("yahoo", Kind.OFF).optional();
        show(access.alone(), "yahoo");
        assertEquals(SENTENCE + " [Einschalten]", said());
        click();
        assertEquals("", said());
        assertEquals(1, there.get());
    }

    @Test void aClosedKeePassIsAskedAgainTogetherWithTheAccess() throws Exception {
        TestVault vault = new TestVault();
        vault.keys.put("Quelle", "synthetic");
        vault.closed();
        KeePassAccess keePass = new KeePassAccess(vault.coupling());
        Access access = new Access(new Access.Offer("news", "Quelle", "", "", "", List.of())) {
            @Override protected AccessState ask() {
                return vault.find("Quelle").key().isPresent() ? AccessState.of(Kind.WORKS) : AccessState.of(Kind.CLOSED);
            }
        };
        show(new Accesses(keePass, List.of(new Accesses.Group("test", "Test", List.of(keePass, access))), Runnable::run), "news");
        assertEquals("KeePass ist zu, darum fehlt der Schlüssel für Quelle. [Erneut prüfen]", said());
        click();
        assertEquals("KeePass ist zu, darum fehlt der Schlüssel für Quelle. [Erneut prüfen]", said());
        vault.open();
        click();
        assertEquals("", said());
        assertEquals(1, there.get());
    }

    /** The access lives as long as the program; whoever it still told after closing would stay in memory for good. */
    @Test void aClosedWindowIsNotToldAnyMoreAndCatchesUpWhenItOpensAgain() throws Exception {
        FakeAccess access = new FakeAccess("news", Kind.MISSING);
        show(access.alone(), "news");
        onFx(() -> {
            stage.close();
            return null;
        });
        access.answers(Kind.WORKS);
        assertEquals(SENTENCE + " [Einrichten]", said());
        assertEquals(0, there.get(), "nobody needs what a closed window would load");
        onFx(() -> {
            stage.show();
            return null;
        });
        assertEquals("", said());
        assertEquals(1, there.get());
    }

    @Test void aListThatDropsDownIsToldOnlyWhileItIsOpen() throws Exception {
        FakeAccess access = new FakeAccess("news", Kind.WORKS);
        Popup list = onFx(() -> {
            stage = new Stage();
            stage.setScene(new Scene(new VBox(), 500, 120));
            stage.show();
            hint = new AccessHint(access.alone(), "news", SENTENCE).then(there::incrementAndGet);
            Popup popup = new Popup();
            popup.getContent().add(hint);
            return popup;
        });
        access.answers(Kind.MISSING);
        assertEquals("", said());
        assertTrue(onFx(hint::lacking), "whoever asks before the list opens is told what holds now");
        assertEquals(SENTENCE + " [Einrichten]", said());

        onFx(() -> {
            list.show(stage);
            return null;
        });
        access.answers(Kind.WORKS);
        assertEquals("", said());
        assertEquals(1, there.get());
        assertFalse(onFx(hint::lacking));
        onFx(() -> {
            list.hide();
            return null;
        });
        access.answers(Kind.MISSING);
        assertEquals("", said());
    }

    private void show(Accesses accesses, String id) throws Exception {
        onFx(() -> {
            hint = new AccessHint(accesses, id, SENTENCE).then(there::incrementAndGet);
            stage = new Stage();
            stage.setScene(new Scene(new VBox(hint), 500, 120));
            stage.show();
            return null;
        });
    }

    /** What stands there, with the words to click in brackets; empty when the hint is not to be seen. */
    private String said() throws Exception {
        // What an access told on another thread, or for the next pulse, has arrived after two rounds.
        onFx(() -> null);
        return onFx(() -> {
            if (!hint.isVisible()) return "";
            assertTrue(hint.isManaged());
            Label text = (Label) hint.getChildren().get(0);
            Hyperlink way = (Hyperlink) hint.getChildren().get(1);
            assertFalse(way.isVisited());
            return text.getText() + (way.isVisible() ? " [" + way.getText() + "]" : "");
        });
    }

    private void click() throws Exception {
        onFx(() -> {
            ((Hyperlink) hint.getChildren().get(1)).fire();
            return null;
        });
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
