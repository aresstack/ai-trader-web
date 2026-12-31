package demo.ui.fx.toolwindow;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import demo.ui.fx.assistant.AdvisorStack;
import demo.ui.fx.tool.AssistantTool;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.PanelHeader;
import demo.ui.fx.window.DockWidget;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Clock;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The advisors are a stack of cards in the middle of the window's title bar: a click or the arrow keys bring
 * another one to the front and rename the window, nothing about an advisor is written into the window, and a
 * narrow window first drops the panel's buttons, then cuts the name, never the stack or the window buttons.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorTitleBarTest {
    private AssistantTool tool;
    private AdvisorDesk desk;
    private Stage stage;
    private Pane root;

    @Test void theTitleBarChoosesTheAdvisor() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        onFx(() -> {
            desk = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
            tool = new AssistantTool(desk);
            ToolWindow window = new ToolWindow("assistant", "KI-Assistent", Icons.CHAT, ToolPlacement.RIGHT_TOP,
                    tool::node, tool::options,
                    () -> new ToolHeader(tool.title(), tool.titleControls(), tool.headerCentre(), tool.headerControls()));
            ToolWindowPane pane = new ToolWindowPane(window, () -> { }, () -> { });
            pane.fill(tool.node());
            root = new Pane(pane) {
                @Override protected void layoutChildren() {
                    // The test sets the window's size itself.
                }
            };
            stage = new Stage();
            Scene scene = new Scene(root, 412, 300);
            scene.getStylesheets().setAll(
                    AssistantTool.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
                    AssistantTool.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm());
            stage.setScene(scene);
            stage.show();
            desk.ask(Advisor.POLITICS, "Was bedeutet der neue Zoll für die Autobauer?");
            desk.say(Advisor.POLITICS, "Kurzfristig Druck auf die Margen der Exporteure, vor allem bei den "
                    + "Herstellern mit hohem Anteil in den USA. Die Zulieferer trifft es mit Verzögerung.");
            return null;
        });
        onFx(() -> null);
        onFx(() -> {
            // No service is set up here that tells a credit.
            Label credit = (Label) root.lookup("#advisor-credit");
            credit.setText("74,75 $");
            credit.setManaged(true);
            credit.setVisible(true);
            size(412);
            PanelHeader header = (PanelHeader) root.lookup(".tool-header");
            AdvisorStack stack = (AdvisorStack) root.lookup("#advisor-stack");
            assertEquals("Politikberater", header.titleLabel().getText(), "the window is named after the advisor");
            assertEquals(Advisor.POLITICS, stack.chosen());
            assertNull(root.lookup(".advisor-field"), "the field of an advisor is not written into the window");
            assertNull(root.lookup(".advisor-heading"), "no heading besides the title bar");

            // In the middle of the bar and inside it: the pictures only choose.
            Bounds bar = header.localToScene(header.getLayoutBounds());
            Bounds cards = stack.localToScene(stack.getLayoutBounds());
            assertEquals(bar.getCenterX(), cards.getCenterX(), 1.0);
            assertTrue(cards.getMinY() >= bar.getMinY() && cards.getMaxY() <= bar.getMaxY(), "the cards stay in the bar");
            assertTrue(root.lookup("#advisor-credit").getParent().isVisible());
            snapshot("advisor-titlebar-politics");

            double placeOfTrade = root.lookup("#advisor-card-" + Advisor.TRADE).getBoundsInParent().getCenterX();
            click(root.lookup("#advisor-card-" + Advisor.RESEARCH));
            size(412);
            assertEquals("Forschungsberater", header.titleLabel().getText());
            assertTrue(header.titleLabel().getWidth() >= header.titleLabel().prefWidth(-1) - 0.5, "the longest name is whole");
            assertTrue(root.lookup("#advisor-credit").getParent().isVisible());
            assertEquals(placeOfTrade, root.lookup("#advisor-card-" + Advisor.TRADE).getBoundsInParent().getCenterX(), 0.5,
                    "every card keeps its place");
            desk.say(Advisor.POLITICS, "Nachtrag: die Gegenzölle sind vom Tisch.");
            return null;
        });
        onFx(() -> null);
        Thread.sleep(400); // the cards have moved
        onFx(() -> {
            PanelHeader header = (PanelHeader) root.lookup(".tool-header");
            AdvisorStack stack = (AdvisorStack) root.lookup("#advisor-stack");
            assertTrue(stack.isUnread(Advisor.POLITICS), "an answer behind the chosen card marks its card");
            snapshot("advisor-titlebar-research-unread");

            key(stack, KeyCode.LEFT);
            assertEquals("Handelsberater", header.titleLabel().getText());
            return null;
        });
        Thread.sleep(400);
        onFx(() -> {
            PanelHeader header = (PanelHeader) root.lookup(".tool-header");
            AdvisorStack stack = (AdvisorStack) root.lookup("#advisor-stack");
            snapshot("advisor-titlebar-trade");
            key(stack, KeyCode.LEFT);
            assertEquals("Politikberater", header.titleLabel().getText());
            assertFalse(stack.isUnread(Advisor.POLITICS));
            key(stack, KeyCode.LEFT);
            assertEquals("Politikberater", header.titleLabel().getText(), "the first advisor is the end of the row");
            key(stack, KeyCode.END);
            assertEquals("Forschungsberater", header.titleLabel().getText());

            // The same from the options menu, which stays when the buttons give way; the credit is one of them.
            assertEquals(4, tool.options().size());
            return null;
        });
        Thread.sleep(400);
        onFx(() -> {
            PanelHeader header = (PanelHeader) root.lookup(".tool-header");
            AdvisorStack stack = (AdvisorStack) root.lookup("#advisor-stack");
            size(250);
            assertFalse(root.lookup("#advisor-credit").getParent().isVisible(), "narrow: the panel's buttons give way first");
            assertEquals(stack.prefWidth(-1), stack.getWidth(), 0.5);
            snapshot("advisor-titlebar-narrow");
            size(170);
            assertTrue(header.titleLabel().getWidth() < header.titleLabel().prefWidth(-1), "then the name is cut");
            Bounds cards = stack.localToScene(stack.getLayoutBounds());
            Node hide = header.lookupAll(".icon-button").stream()
                    .filter(node -> "Ausblenden".equals(((IconButton) node).getTooltip().getText())).findFirst().orElseThrow();
            assertTrue(cards.getMaxX() <= hide.localToScene(hide.getBoundsInLocal()).getMinX() - 20,
                    "the stack does not lie over the window buttons");
            snapshot("advisor-titlebar-very-narrow");
            size(412);
            assertTrue(root.lookup("#advisor-credit").getParent().isVisible());

            // A window of the centre carries the same bar.
            ToolWindowPane pane = (ToolWindowPane) root.getChildren().get(0);
            pane.release();
            DockWidget widget = new DockWidget(tool.title().getValue(), tool.node());
            tool.title().addListener((observable, old, value) -> widget.setTitle(value));
            widget.setHeaderContent(tool.headerCentre(), tool.titleControls(), tool.headerControls());
            root.getChildren().setAll(widget);
            widget.resizeRelocate(0, 0, 560, 300);
            root.applyCss();
            widget.layout();
            Node bar = widget.lookup(".panel-header");
            assertEquals(bar.localToScene(bar.getLayoutBounds()).getCenterX(),
                    stack.localToScene(stack.getLayoutBounds()).getCenterX(), 1.0);
            click(root.lookup("#advisor-card-" + Advisor.POLITICS));
            assertEquals("Politikberater", ((Label) bar.lookup(".title")).getText());
            return null;
        });
        Thread.sleep(400);
        onFx(() -> {
            snapshot("advisor-titlebar-centre-window");
            stage.close();
            tool.close();
            return null;
        });
    }

    private void size(double width) {
        Region pane = (Region) root.getChildren().get(0);
        pane.resizeRelocate(0, 0, width, 300);
        root.applyCss();
        pane.layout();
        pane.layout();
    }

    private static void click(Node node) {
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, true, false, true, null));
    }

    private static void key(Node node, KeyCode code) {
        Event.fireEvent(node, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private void snapshot(String name) throws Exception {
        File directory = new File("build/ui-preview");
        directory.mkdirs();
        javafx.scene.SnapshotParameters parameters = new javafx.scene.SnapshotParameters();
        parameters.setTransform(javafx.scene.transform.Transform.scale(2, 2));
        parameters.setFill(javafx.scene.paint.Color.web("#15181d"));
        WritableImage image = root.snapshot(parameters, null);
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
