package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** A term is explained where it stands, and one can reach "Mehr" with the mouse. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TermCardTest {
    private final List<String> opened = new CopyOnWriteArrayList<>();
    private Stage stage;
    private Label omega, unknown, own;

    @BeforeEach void show() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        onFx(() -> {
            Terms.setGlossary(term -> term.equals("Omega") ? Optional.of("Wie stark der Schein mitgeht.") : Optional.empty());
            Terms.setMore(opened::add);
            omega = Terms.explain(new Label("Omega"), "Omega");
            unknown = Terms.explain(new Label("Quatsch"), "Quatsch");
            own = Terms.explain(new Label("Omega"), "Omega");
            own.setTooltip(new Tooltip("Sagt selbst, was es ist"));
            stage = new Stage();
            stage.setScene(new Scene(new HBox(40, omega, unknown, own), 400, 80));
            stage.show();
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            stage.close();
            Terms.setGlossary(null);
            Terms.setMore(null);
            return null;
        });
    }

    @Test void theCardExplainsAndLeadsToTheWholeEntry() throws Exception {
        mouse(omega, MouseEvent.MOUSE_ENTERED);
        await(() -> TermCard.showing() != null);
        VBox card = TermCard.showing();
        assertEquals(List.of("Omega", "Wie stark der Schein mitgeht."), onFx(() -> card.getChildren().stream()
                .filter(node -> node instanceof Label).map(node -> ((Label) node).getText()).toList()));
        // On the way from the field to the card, and as long as the mouse rests on the card, it stays.
        mouse(omega, MouseEvent.MOUSE_EXITED);
        mouse(card, MouseEvent.MOUSE_ENTERED);
        Thread.sleep(500);
        assertNotNull(TermCard.showing());
        onFx(() -> {
            ((Hyperlink) card.getChildren().getLast()).fire();
            return null;
        });
        assertEquals(List.of("Omega"), opened);
        assertNull(TermCard.showing());
    }

    @Test void theCardGoesWithTheMouse() throws Exception {
        mouse(omega, MouseEvent.MOUSE_ENTERED);
        await(() -> TermCard.showing() != null);
        mouse(omega, MouseEvent.MOUSE_EXITED);
        await(() -> TermCard.showing() == null);
    }

    @Test void nothingAppearsWithoutAnExplanationOrBesideATooltipOfItsOwn() throws Exception {
        mouse(unknown, MouseEvent.MOUSE_ENTERED);
        Thread.sleep(400);
        assertNull(TermCard.showing());
        mouse(own, MouseEvent.MOUSE_ENTERED);
        Thread.sleep(400);
        assertNull(TermCard.showing());
    }

    @Test void inAListTheCardStandsBesideAndGoesWithIt() throws Exception {
        Label first = new Label("Omega"), second = new Label("Zweiter Eintrag");
        VBox entries = new VBox(first, second);
        Popup list = new Popup();
        onFx(() -> {
            entries.setMinWidth(180);
            Terms.explain(first, "Omega", entries);
            list.getContent().add(entries);
            list.show(stage, stage.getX() + 20, stage.getY() + 40);
            return null;
        });
        mouse(first, MouseEvent.MOUSE_ENTERED);
        await(() -> TermCard.showing() != null);
        double[] sides = onFx(() -> new double[]{entries.localToScreen(entries.getLayoutBounds()).getMaxX(),
                TermCard.showing().localToScreen(TermCard.showing().getLayoutBounds()).getMinX()});
        assertTrue(sides[1] >= sides[0], "the other entries stay free");
        onFx(() -> {
            ((Hyperlink) TermCard.showing().getChildren().getLast()).fire();
            return null;
        });
        assertEquals(List.of("Omega"), opened);
        assertFalse(list.isShowing(), "the list would lie on top of the entry");
    }

    @Test void besideAListTheUserReadsWhatTheyHaveOpenedThere() throws Exception {
        Label entry = new Label("Omega");
        Popup list = new Popup(), figures = new Popup();
        onFx(() -> {
            Terms.explain(entry, "Omega", entry);
            list.getContent().add(entry);
            list.show(stage, stage.getX() + 20, stage.getY() + 40);
            figures.getContent().add(new Label("Alle Zahlen"));
            figures.show(entry, stage.getX() + 200, stage.getY() + 40);
            return null;
        });
        mouse(entry, MouseEvent.MOUSE_ENTERED);
        Thread.sleep(400);
        assertNull(TermCard.showing());
        onFx(() -> {
            list.hide();
            return null;
        });
    }

    @Test void aMenuLeadsToTheWholeEntry() throws Exception {
        onFx(() -> {
            Terms.question("Omega").fire();
            return null;
        });
        assertEquals(List.of("Omega"), opened);
        onFx(() -> {
            Terms.setMore(null);
            return null;
        });
        assertTrue(onFx(() -> Terms.question("Omega").isDisable()), "nobody there who could open it");
    }

    private static void mouse(Node node, EventType<MouseEvent> type) throws Exception {
        onFx(() -> {
            Event.fireEvent(node, new MouseEvent(type, 3, 3, 0, 0, MouseButton.NONE, 0, false, false, false, false,
                    false, false, false, false, false, false, null));
            return null;
        });
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (!onFx(condition)) {
            assertTrue(System.currentTimeMillis() < deadline, "not in time");
            Thread.sleep(20);
        }
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
