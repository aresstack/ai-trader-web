package demo.ui.fx.research.product;

import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;

import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Whole sentences only, never more lines than there is room for, and nothing below jumps with the prices. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductSentencesTest {
    private static final String MOVE = "Die Aktie muss bis 20. März noch 13 % steigen, damit du im Plus bist.";
    private static final String DAY = "Jeder Tag ohne Bewegung kostet dich etwa 2,04 €.";
    private static final String BARRIER = "Fällt die Aktie vorher um 12 % auf 80,00 €, ist der Schein wertlos.";

    private final Region below = new Region();
    private ProductSentences sentences;
    private Stage stage;

    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started it.
        }
    }

    private Label label() {
        return (Label) sentences.lookup(".label");
    }

    private void open(int most, double width) {
        sentences = new ProductSentences(most);
        VBox column = new VBox(sentences, below);
        stage = new Stage();
        stage.setScene(new Scene(column, width, 300));
        ThemeManager.get().style(stage.getScene());
        stage.show();
    }

    private double laidOut() {
        stage.getScene().getRoot().applyCss();
        stage.getScene().getRoot().layout();
        return below.getLayoutY();
    }

    private void width(double width) {
        stage.getScene().getRoot().resize(width, 300);
    }

    @Test void whatHasNoRoomWaitsInTheTooltip() throws Exception {
        onFx(() -> {
            open(3, 700);
            sentences.show(List.of(MOVE, DAY, BARRIER), "Call auf Demo AG");
            laidOut();
            assertEquals(MOVE + " " + DAY + " " + BARRIER, label().getText());
            assertEquals("Call auf Demo AG", label().getTooltip().getText());
            width(270);
            double height = laidOut();
            assertEquals(MOVE + " " + DAY, label().getText());
            assertEquals(BARRIER + "\nCall auf Demo AG", label().getTooltip().getText());
            assertEquals(3, Math.round(height / line()), "as many lines as asked for");
            assertEquals(label().prefHeight(270), height, 3, "no line is cut off, none is empty");
            width(90);
            laidOut();
            assertEquals(MOVE, label().getText(), "the most important one stays whole in any case");
            width(700);
            laidOut();
            assertEquals(MOVE + " " + DAY + " " + BARRIER, label().getText());
            stage.close();
            return null;
        });
    }

    private double line() {
        Text one = new Text("X");
        one.setFont(label().getFont());
        return one.getLayoutBounds().getHeight();
    }

    @Test void theRoomOnceNeededStays() throws Exception {
        onFx(() -> {
            open(Integer.MAX_VALUE, 270);
            sentences.show(List.of(MOVE, DAY), "");
            double height = laidOut();
            assertNull(label().getTooltip());
            sentences.show(List.of(DAY), "");
            assertEquals(height, laidOut(), "a price with fewer figures moves nothing");
            sentences.show(List.of(MOVE, DAY, BARRIER), "");
            assertTrue(laidOut() > height);
            sentences.another();
            sentences.show(List.of(DAY), "");
            assertTrue(laidOut() < height, "another product");
            sentences.show(List.of(), "");
            sentences.another();
            assertEquals(0, laidOut());
            stage.close();
            return null;
        });
    }
}
