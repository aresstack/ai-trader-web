package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorArchive;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The text view of a conversation that came back from earlier days: the last day written is shown, a mark at the
 * top brings in one older day per click, and the mark of such a day folds it away again.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorDaysTest {
    private AssistantTool tool;
    private AdvisorDesk desk;
    private Pane root;
    private Region content;

    @Test void olderDaysAreFoldedAwayAndComeBackDayByDay() throws Exception {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        List<AdvisorMessage> kept = new ArrayList<>();
        String[][] said = {
                {"6", "Wie wirkt sich die Wahl in Frankreich aus?", "Kurzfristig kaum. Die Märkte hatten das Ergebnis erwartet."},
                {"2", "Was bedeutet der neue Zoll für die Autobauer?", "Er drückt auf die Margen, am stärksten bei Herstellern mit viel Geschäft in den USA."},
                {"1", "Und trifft das auch die Zulieferer?", "Ja, aber später: sie spüren es erst, wenn die Hersteller weniger bestellen."}};
        long number = 0;
        for (String[] day : said) {
            Instant time = today.minusDays(Long.parseLong(day[0])).atTime(LocalTime.of(10, 5)).atZone(zone).toInstant();
            kept.add(new AdvisorMessage(++number, Advisor.POLITICS, AdvisorMessage.Speaker.USER, day[1], time));
            kept.add(new AdvisorMessage(++number, Advisor.POLITICS, AdvisorMessage.Speaker.ADVISOR, day[2], time.plusSeconds(40)));
        }
        Platform.startup(() -> Platform.setImplicitExit(false));
        onFx(() -> {
            desk = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
            desk.keepIn(new AdvisorArchive() {
                @Override public List<AdvisorMessage> stored() { return kept; }
                @Override public void keep(AdvisorMessage message) { }
            });
            tool = new AssistantTool(desk);
            content = (Region) tool.node();
            root = new Pane(content) {
                @Override protected void layoutChildren() {
                    // The test sets the size itself.
                }
            };
            Stage stage = new Stage();
            Scene scene = new Scene(root, 412, 560);
            scene.getStylesheets().setAll(
                    AssistantTool.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
                    AssistantTool.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm());
            stage.setScene(scene);
            stage.show();
            tool.setReading(true);
            size(412, 560);
            // Nothing written today: the last day written is shown in full, the older ones are folded away.
            assertEquals(List.of("Ältere Nachrichten", "Gestern"), marks());
            assertTrue(shows("Zulieferer") && !shows("Zoll") && !shows("Frankreich"));
            snapshot("advisor-days-last-day");

            ((Button) root.lookup("#advisor-older")).fire();
            size(412, 560);
            assertEquals(3, marks().size());
            assertEquals("Gestern", marks().get(2));
            assertTrue(shows("Zoll") && !shows("Frankreich"), "one day per click");
            snapshot("advisor-days-one-older");

            ((Button) root.lookup("#advisor-older")).fire();
            size(412, 560);
            assertNull(root.lookup("#advisor-older"), "nothing older is left");
            assertTrue(shows("Frankreich"));

            // The mark of a day that was brought in folds it away again, with what is older.
            Button opened = (Button) root.lookupAll(".advisor-day-button").stream().skip(1).findFirst().orElseThrow();
            opened.fire();
            size(412, 560);
            assertTrue(shows("Zulieferer") && !shows("Zoll") && !shows("Frankreich"));
            assertNotNull(root.lookup("#advisor-older"));

            desk.ask(Advisor.POLITICS, "Guten Morgen, gibt es etwas Neues?");
            return null;
        });
        onFx(() -> null);
        onFx(() -> {
            size(412, 560);
            // A new day begins under its own mark; what was in view stays.
            assertEquals(List.of("Ältere Nachrichten", "Gestern", "Heute"), marks());
            snapshot("advisor-days-today");
            // The next time the window is opened, today is the running conversation.
            tool.show(Advisor.TRADE);
            tool.show(Advisor.POLITICS);
            size(412, 560);
            assertEquals(List.of("Ältere Nachrichten", "Heute"), marks());
            assertFalse(shows("Zulieferer"));
            tool.close();
            ((Stage) root.getScene().getWindow()).close();
            return null;
        });
    }

    /** The texts of the day marks, top to bottom. */
    private List<String> marks() {
        List<String> names = new ArrayList<>();
        for (Node name : root.lookupAll(".advisor-day-name")) names.add(((Labeled) name).getText());
        return names;
    }

    /** Whether the user's question with this word stands in the text view. */
    private boolean shows(String word) {
        return root.lookupAll(".chat-bubble .label").stream().anyMatch(label -> ((Labeled) label).getText().contains(word));
    }

    private void size(double width, double height) {
        content.resizeRelocate(0, 0, width, height);
        root.applyCss();
        content.layout();
        content.layout();
    }

    private void snapshot(String name) throws Exception {
        File directory = new File("build/ui-preview");
        directory.mkdirs();
        javafx.scene.SnapshotParameters parameters = new javafx.scene.SnapshotParameters();
        parameters.setTransform(javafx.scene.transform.Transform.scale(2, 2));
        parameters.setFill(javafx.scene.paint.Color.web("#252930"));
        WritableImage image = content.snapshot(parameters, null);
        int width = (int) image.getWidth(), height = (int) image.getHeight();
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) copy.setRGB(x, y, image.getPixelReader().getArgb(x, y));
        }
        ImageIO.write(copy, "png", new File(directory, name + ".png"));
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
