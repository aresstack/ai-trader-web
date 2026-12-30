package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Stagehand;
import javafx.geometry.Bounds;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The number of a depot at the bank stands in several windows; it reaches no language model, and an advisor still can choose the depot. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DepotNumberTest {
    private static final String NUMBER = "DEMO-DEPOT-";
    @TempDir Path home;

    @Test void noAnswerAndNoPictureOfAToolHoldsIt() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            desk.call("view_open", Map.of("window", "portfolio"));
            desk.call("view_open", Map.of("window", "order"));
            await("the window offers the depots", () -> Stagehand.get().read("portfolio", 1, 1, "").contains(NUMBER + "2"));

            String portfolio = desk.call("view_read", Map.of("window", "portfolio"));
            assertTrue(portfolio.contains("Depot = Depot …T-1 · zur Wahl: Depot …T-1, Depot …T-2, "), portfolio);
            assertEquals("Depot steht jetzt auf „Depot …T-2“.", desk.call("view_set", Map.of("window", "portfolio", "setting", "Depot", "value", "Depot …T-2")));
            assertEquals(NUMBER + "2", onFx(() -> desk.context().accountOverview().selectedProperty().get().value()));
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                    () -> desk.call("view_set", Map.of("window", "portfolio", "setting", "Depot", "value", "Hausbank")));
            assertTrue(refused.getMessage().contains("Depot …T-1"), refused.getMessage());

            List<String> said = new ArrayList<>(List.of(portfolio, refused.getMessage(), desk.call("depot_read", Map.of()), desk.call("desk_state", Map.of()),
                    desk.call("view_point", Map.of("window", Stagehand.PROGRAM, "target", "…T-2"))));
            for (String window : List.of("portfolio", "order", Stagehand.PROGRAM)) said.add(desk.call("view_read", Map.of("window", window)));
            for (String text : said) assertFalse(text.contains(NUMBER), text);

            DeskToolResult.Picture picture = (DeskToolResult.Picture) desk.application().toolbox().find("desk_screenshot").orElseThrow().call(Map.of("max_width", 1000));
            assertTrue(picture.caption().contains("abgedeckt"), picture.caption());
            List<Bounds> areas = onFx(() -> {
                List<Bounds> found = new ArrayList<>();
                DeskTools.saying(desk.stage().getScene().getRoot(), desk.application().toolbox().discretion(), found);
                return found;
            });
            assertEquals(3, areas.size(), "in the depot window, in the order window and in the status bar: " + areas);
            BufferedImage seen = ImageIO.read(new ByteArrayInputStream(picture.png()));
            double scale = seen.getWidth() / onFx(() -> desk.stage().getScene().getWidth());
            for (Bounds area : areas) {
                for (double part : new double[] {0.1, 0.5, 0.9}) {
                    int colour = seen.getRGB((int) ((area.getMinX() + area.getWidth() * part) * scale), (int) (area.getCenterY() * scale));
                    assertEquals(java.awt.Color.GRAY.getRGB(), colour, area.toString());
                }
            }
        }
    }
}
