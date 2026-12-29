package demo.ui.fx.toolwindow;

import com.aresstack.aitrader.adapter.models.OpenRouterCredits;
import com.aresstack.aitrader.adapter.models.OpenRouterCredits.Reading;
import com.aresstack.aitrader.adapter.models.OpenRouterCredits.State;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import com.aresstack.aitrader.application.port.AccessKeyVault;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.tool.AssistantTool;
import demo.ui.fx.ui.KeyPage;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The credit at OpenRouter stands where the settings button was: a dash until the key for it is set up, then the
 * amount, which opens the page to buy more; gone when another service is chosen. The settings are an entry of
 * the options menu, whose entries carry their signs. The keys are synthetic and nothing leaves the machine.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorCreditTest {
    private static final String MANAGEMENT = "synthetic-management-key";

    @TempDir Path directory;
    private final Map<String, String> entries = new ConcurrentHashMap<>();
    private final AtomicReference<String> opened = new AtomicReference<>();
    private AssistantTool tool;
    private ModelSettings settings;
    private Stage stage;
    private Pane root;

    @Test void theCreditStandsWhereTheSettingsButtonWas() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        entries.put("OpenRouter", "synthetic-model-key");
        settings = new ModelSettings(directory.resolve("assistant/models.json"), new AccessKeyVault() {
            @Override public Optional<String> read(String entry) {
                return Optional.ofNullable(entries.get(entry));
            }

            @Override public void store(String entry, String location, String key) {
                entries.put(entry, key);
            }
        });
        settings.save("", "", "fast/one", "", false, "");
        // As OpenRouter answers: only the management key is told the credit.
        settings.creditsFrom((address, key) -> key.isEmpty() ? Reading.of(State.NO_KEY)
                : key.equals(MANAGEMENT) ? new Reading(State.KNOWN, 100.5, 25.75) : Reading.of(State.NOT_ALLOWED));
        KeyPage.openWith(opened::set);
        try {
            onFx(() -> {
                AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
                tool = new AssistantTool(desk, new AdvisorReplies(desk, null, null), () -> settings);
                ToolWindow window = new ToolWindow("assistant", "KI-Assistent", Icons.CHAT, ToolPlacement.RIGHT_TOP,
                        tool::node, tool::options,
                        () -> new ToolHeader(tool.title(), tool.titleControls(), tool.headerCentre(), tool.headerControls()));
                ToolWindowPane pane = new ToolWindowPane(window, tool.node(), () -> { }, () -> { });
                root = new Pane(pane) {
                    @Override protected void layoutChildren() {
                        // The test sets the window's size itself.
                    }
                };
                stage = new Stage();
                Scene scene = new Scene(root, 460, 320);
                scene.getStylesheets().setAll(
                        AssistantTool.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
                        AssistantTool.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm());
                stage.setScene(scene);
                stage.show();
                return null;
            });
            awaitText("– $");
            onFx(() -> {
                size();
                Label credit = credit();
                assertNull(root.lookup("#advisor-model"), "the settings button is gone from the title bar");
                assertTrue(credit.isVisible());
                assertTrue(credit.getStyleClass().contains("missing"), "no amount without the key for it");
                assertTrue(credit.getTooltip().getText().contains("Verwaltungsschlüssel"));

                List<MenuItem> options = tool.options();
                assertEquals(List.of("Mit dem Berater sprechen", "Einstellungen …", "Textansicht", "Guthaben: – $"),
                        options.stream().map(MenuItem::getText).toList());
                assertTrue(options.stream().allMatch(option -> option.getGraphic() != null), "every entry has its sign");
                snapshot("advisor-credit-missing");

                // Without the key a click leads to where it is set up, not to the shop.
                click(credit);
                assertNull(opened.get());
                DialogPane dialog = dialog();
                Button ok = (Button) dialog.lookupButton(ButtonType.OK);
                assertTrue(ok.isDisabled(), "nothing to store yet");
                Event.fireEvent(dialog.lookup("#credit-key-page"), new javafx.event.ActionEvent());
                assertEquals(OpenRouterCredits.KEY_PAGE, opened.getAndSet(null));

                // The key the models are asked with is noticed and not kept.
                ((TextField) dialog.lookup("#credit-key")).setText("synthetic-model-key");
                ok.fire();
                return null;
            });
            await(() -> ((Label) dialog().lookup("#credit-key-status")).getText().contains("Billing: Read Only"));
            assertFalse(entries.containsKey(ModelSettings.CREDIT_ENTRY));
            onFx(() -> {
                ((TextField) dialog().lookup("#credit-key")).setText(" " + MANAGEMENT + " ");
                ((Button) dialog().lookupButton(ButtonType.OK)).fire();
                return null;
            });
            awaitText("74,75 $");
            assertEquals(MANAGEMENT, entries.get(ModelSettings.CREDIT_ENTRY), "the key lives in KeePass");
            onFx(() -> {
                assertNull(dialog(), "the dialog closes once the key is kept");
                size();
                Label credit = credit();
                assertFalse(credit.getStyleClass().contains("missing"));
                assertTrue(credit.getTooltip().getText().contains("gekauft 100,50 $, verbraucht 25,75 $"));
                snapshot("advisor-credit");
                credit.pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), true);
                root.applyCss();
                assertTrue(credit.isUnderline(), "under the mouse it is a link");
                snapshot("advisor-credit-hover");
                credit.pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), false);

                click(credit);
                assertEquals("https://openrouter.ai/settings/credits", opened.getAndSet(null));
                assertEquals("Guthaben: 74,75 $", tool.options().get(3).getText());

                ContextMenu menu = new ContextMenu();
                menu.getItems().setAll(tool.options());
                menu.show(stage, stage.getX() + 250, stage.getY() + 60);
                return null;
            });
            Thread.sleep(500);
            onFx(() -> {
                WritableImage shot = new javafx.scene.robot.Robot().getScreenCapture(null,
                        stage.getX(), stage.getY(), 560, 320, false);
                write(shot, "advisor-credit-menu");
                // A service that tells no credit: nothing is shown, and nothing in the menu.
                settings.save("http://localhost:11434/v1", "", "fast/one", "", false, "");
                ((demo.ui.fx.assistant.CreditView) credit()).refresh();
                assertFalse(credit().isVisible());
                assertFalse(credit().isManaged());
                assertEquals(3, tool.options().size());
                stage.close();
                tool.close();
                return null;
            });
        } finally {
            KeyPage.openWith(null);
        }
    }

    private Label credit() {
        return (Label) root.lookup("#advisor-credit");
    }

    /** The pane of the dialog that is open besides the test's window, or null. */
    private DialogPane dialog() {
        return Window.getWindows().stream().filter(window -> window != stage && window.isShowing())
                .map(window -> window.getScene().getRoot()).filter(DialogPane.class::isInstance)
                .map(DialogPane.class::cast).findFirst().orElse(null);
    }

    private void awaitText(String text) throws Exception {
        await(() -> text.equals(credit().getText()));
    }

    private static void await(Callable<Boolean> reached) throws Exception {
        long end = System.currentTimeMillis() + 10_000;
        while (!onFx(reached)) {
            assertTrue(System.currentTimeMillis() < end, "not reached in time");
            Thread.sleep(50);
        }
    }

    private void size() {
        Region pane = (Region) root.getChildren().get(0);
        pane.resizeRelocate(0, 0, 460, 320);
        root.applyCss();
        pane.layout();
        pane.layout();
    }

    private static void click(Node node) {
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, true, false, true, null));
    }

    private void snapshot(String name) throws Exception {
        javafx.scene.SnapshotParameters parameters = new javafx.scene.SnapshotParameters();
        parameters.setTransform(javafx.scene.transform.Transform.scale(2, 2));
        parameters.setFill(javafx.scene.paint.Color.web("#15181d"));
        write(root.snapshot(parameters, null), name);
    }

    private static void write(WritableImage image, String name) throws Exception {
        File directory = new File("build/ui-preview");
        directory.mkdirs();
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
        return task.get(30, TimeUnit.SECONDS);
    }
}
