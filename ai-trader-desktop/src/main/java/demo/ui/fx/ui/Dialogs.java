package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Screen;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.List;

/**
 * Give dialogs the application's own title bar instead of the operating system's. The native
 * frame ignores the theme and stays white on Windows; an undecorated dialog with a chrome
 * header follows Metallic and Dark like every other window.
 */
public final class Dialogs {
    private Dialogs() {
    }

    /** Call once before the dialog is shown. */
    public static <T> Dialog<T> decorate(Dialog<T> dialog) {
        dialog.initStyle(StageStyle.UNDECORATED);
        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().add("themed-dialog");
        // Style the dialog's scene as soon as it exists; the window list alone reacts too late on some platforms.
        pane.sceneProperty().addListener((observable, oldScene, scene) -> {
            if (scene != null) demo.ui.fx.theme.ThemeManager.get().style(scene);
        });
        if (pane.getScene() != null) demo.ui.fx.theme.ThemeManager.get().style(pane.getScene());
        Label title = new Label();
        title.textProperty().bind(dialog.titleProperty());
        title.getStyleClass().add("app-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        IconButton close = new IconButton(Icons.CLOSE, "Schließen", "Esc");
        close.getStyleClass().addAll("win-btn", "win-close");
        close.setOnAction(event -> {
            Window window = pane.getScene().getWindow();
            window.fireEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSE_REQUEST));
        });
        HBox bar = new HBox(4, title, spacer, close);
        bar.getStyleClass().add("title-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setMinHeight(Ui.HEADER_HEIGHT + 4);
        drag(bar);
        pane.setHeader(bar);
        // What a button does is never cut, whatever the font: "Abbrechen", not "Abbrec…".
        pane.getButtonTypes().addListener((ListChangeListener<ButtonType>) change -> wholeButtons(pane));
        wholeButtons(pane);
        return dialog;
    }

    /** The part of the screen that is free for windows, of the screen the owner stands on. */
    public static Rectangle2D screen(Window owner) {
        if (owner != null && owner.getWidth() > 0 && owner.getHeight() > 0) {
            List<Screen> below = Screen.getScreensForRectangle(owner.getX() + owner.getWidth() / 2,
                    owner.getY() + owner.getHeight() / 2, 1, 1);
            if (!below.isEmpty()) return below.get(0).getVisualBounds();
        }
        return Screen.getPrimary().getVisualBounds();
    }

    /** Over an owner that lies partly outside, the dialog itself still stays on the screen. */
    public static void keepOn(Rectangle2D screen, Window dialog) {
        dialog.setX(Math.max(screen.getMinX(), Math.min(dialog.getX(), screen.getMaxX() - dialog.getWidth())));
        dialog.setY(Math.max(screen.getMinY(), Math.min(dialog.getY(), screen.getMaxY() - dialog.getHeight())));
    }

    private static void wholeButtons(DialogPane pane) {
        for (ButtonType type : pane.getButtonTypes()) {
            if (pane.lookupButton(type) instanceof Region button) button.setMinWidth(Region.USE_PREF_SIZE);
        }
    }

    /** The header moves the dialog, as the main window's title bar does. */
    private static void drag(HBox bar) {
        double[] offset = new double[2];
        bar.setOnMousePressed(event -> {
            Window window = bar.getScene().getWindow();
            offset[0] = event.getScreenX() - window.getX();
            offset[1] = event.getScreenY() - window.getY();
        });
        bar.setOnMouseDragged(event -> {
            Window window = bar.getScene().getWindow();
            window.setX(event.getScreenX() - offset[0]);
            window.setY(event.getScreenY() - offset[1]);
        });
    }
}
