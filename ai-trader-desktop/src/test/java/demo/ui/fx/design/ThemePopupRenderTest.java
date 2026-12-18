package demo.ui.fx.design;

import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.VBox;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Popups and dialogs are separate windows; they must follow the theme like the main scene. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ThemePopupRenderTest {
    @Test void menusCombosAndDialogsFollowTheDarkTheme() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        Stage[] stage = new Stage[1];
        ContextMenu[] menu = new ContextMenu[1];
        ComboBox<String>[] combo = new ComboBox[1];
        run(() -> {
            Button anchor = new Button("Menü");
            combo[0] = new ComboBox<>();
            combo[0].getItems().addAll("5 Tage", "1 Monat", "1 Jahr");
            combo[0].setValue("5 Tage");
            VBox root = new VBox(10, anchor, combo[0]);
            root.setPadding(new javafx.geometry.Insets(20));
            Scene scene = new Scene(root, 400, 300);
            stage[0] = new Stage();
            stage[0].setScene(scene);
            Theme.DARK.apply(scene);
            stage[0].show();
            menu[0] = new ContextMenu(new MenuItem("Mit comdirect verbinden"), new MenuItem("Einstellungen …"));
            menu[0].show(anchor, javafx.geometry.Side.BOTTOM, 0, 0);
            combo[0].show();
            return null;
        });
        // Popups appear asynchronously; on a virtual display they may take a moment.
        boolean popupsShown = false;
        for (int attempt = 0; attempt < 25 && !popupsShown; attempt++) {
            popupsShown = run(() -> Window.getWindows().stream().anyMatch(window -> window instanceof PopupWindow popup
                    && popup.getScene() != null && popup.isShowing()
                    && (popup.getScene().getRoot().lookup(".context-menu") != null
                    || popup.getScene().getRoot().lookup(".list-view") != null)));
            if (!popupsShown) Thread.sleep(200);
        }
        List<String> written = run(() -> {
            List<String> names = new java.util.ArrayList<>();
            int index = 0;
            for (Window window : List.copyOf(Window.getWindows())) {
                if (window instanceof PopupWindow popup && popup.getScene() != null) {
                    // Measure the themed control itself; the popup root is transparent on some platforms.
                    popup.getScene().getRoot().applyCss();
                    javafx.scene.Node content = popup.getScene().getRoot().lookup(".context-menu");
                    if (content == null) content = popup.getScene().getRoot().lookup(".list-view");
                    if (content == null) continue;
                    String name = "popup-dark-" + index++ + ".png";
                    UiPreview.write(content, name);
                    names.add(name);
                    WritableImage image = content.snapshot(null, null);
                    javafx.scene.paint.Color centre = image.getPixelReader().getColor(
                            (int) image.getWidth() / 2, (int) image.getHeight() / 2);
                    assertTrue(centre.getOpacity() < 0.5 || centre.getBrightness() < 0.5,
                            name + " must be dark, was " + centre);
                }
            }
            menu[0].hide();
            combo[0].hide();
            return names;
        });
        // Headless virtual displays may not open popup windows at all; the dialog check below still runs.
        if (popupsShown) assertFalse(written.isEmpty(), "at least one popup window was rendered");
        else System.out.println("ThemePopupRenderTest: no popup windows on this display, popup check skipped");

        // Dialog: own title bar, themed pane.
        run(() -> {
            Dialog<Void> dialog = Dialogs.decorate(new Dialog<>());
            dialog.initOwner(stage[0]);
            dialog.setTitle("Einstellungen");
            dialog.getDialogPane().setContent(new VBox(8, new Label("Thema"), new Label("Dark")));
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            dialog.show();
            dialog.getDialogPane().applyCss();
            dialog.getDialogPane().layout();
            UiPreview.write(dialog.getDialogPane(), "dialog-dark.png");
            WritableImage image = dialog.getDialogPane().snapshot(null, null);
            javafx.scene.paint.Color top = image.getPixelReader().getColor(10, 10);
            assertTrue(top.getBrightness() < 0.5, "dialog title bar must follow the theme, was " + top);
            dialog.close();
            stage[0].close();
            return null;
        });
        assertEquals(Theme.DARK, ThemeManager.get().theme());
    }

    private static <T> T run(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
