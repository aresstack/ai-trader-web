package demo.ui.fx.settings;

import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.stage.Window;

import java.util.List;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/**
 * The settings: the pages as tabs below each other on the left, the chosen page on the right, "Speichern" and
 * "Abbrechen" below. It comes back on the page and in the size it was left with.
 */
public final class SettingsWindow {
    static final double MIN_WIDTH = PagesDialog.MIN_WIDTH;
    static final double MIN_HEIGHT = PagesDialog.MIN_HEIGHT;
    private static final String PAGE = "settings.page";
    private static final String SIZE_WIDTH = "settings.width";
    private static final String SIZE_HEIGHT = "settings.height";

    private final Supplier<List<SettingsPage>> pages;
    private final Preferences store;

    /** @param pages builds the pages anew for each opening, with the values that hold then */
    public SettingsWindow(Supplier<List<SettingsPage>> pages) {
        this(pages, Preferences.userNodeForPackage(SettingsWindow.class));
    }

    SettingsWindow(Supplier<List<SettingsPage>> pages, Preferences store) {
        this.pages = pages;
        this.store = store;
    }

    /** Opens the settings on the page used last and waits until they are closed. */
    public void show(Window owner) {
        show(owner, null);
    }

    /**
     * @param place the page to open, see {@link SettingsPage#id()}, with "/" and the id of one of its controls to go
     *              to exactly that one, e.g. "access/access-finnhub"; null or unknown: the page used last
     */
    public void show(Window owner, String place) {
        View view = new View(owner, pages.get(), Dialogs.screen(owner), place);
        view.dialog.showAndWait();
        view.after.run();
    }

    /** The window, ready to be shown on a screen with this free area. */
    Dialog<Void> build(Window owner, String place, Rectangle2D screen) {
        return new View(owner, pages.get(), screen, place).dialog;
    }

    private final class View extends PagesDialog {
        /** The id of the control to go to, or null. */
        private final String control;
        /** What a page leads to that begins once the settings are stored and closed. */
        private Runnable after = () -> { };

        View(Window owner, List<SettingsPage> pages, Rectangle2D screen, String place) {
            super(owner, "Einstellungen", pages, false, screen);
            int slash = place == null ? -1 : place.indexOf('/');
            control = slash < 0 ? null : place.substring(slash + 1);
            Button save = buttons();
            this.pages.forEach(page -> page.leaveWith(next -> {
                after = next;
                save.fire();
                // Something keeps the settings open.
                if (dialog.isShowing()) after = () -> { };
            }));
            String pageId = slash < 0 ? place : place.substring(0, slash);
            prepare(find(pageId, find(store.get(PAGE, ""), this.pages.getFirst())), remembered(SIZE_WIDTH), remembered(SIZE_HEIGHT));
        }

        @Override void turned(SettingsPage page) {
            store.put(PAGE, page.id());
        }

        @Override void opened() {
            if (control == null) nav.requestFocus();
            // Once the window has its size, so that there is something to scroll.
            else Platform.runLater(() -> nav.chosen().point(control));
        }

        @Override void resized(double width, double height) {
            store.putDouble(SIZE_WIDTH, width);
            store.putDouble(SIZE_HEIGHT, height);
        }

        /** @return the button that stores everything */
        private Button buttons() {
            ButtonType save = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
            pane.getButtonTypes().addAll(save, cancel);
            Button saveButton = (Button) pane.lookupButton(save);
            saveButton.disableProperty().bind(busy());
            pane.lookupButton(cancel).disableProperty().bind(busy());
            saveButton.addEventFilter(ActionEvent.ACTION, event -> {
                if (!save()) event.consume();
            });
            return saveButton;
        }

        /** Stores every page. A page that cannot be stored comes to the front with the reason, and the window stays. */
        private boolean save() {
            failure.set("");
            for (SettingsPage page : pages) {
                if (page.problemProperty().get().isEmpty()) continue;
                nav.choose(page);
                return false;
            }
            for (SettingsPage page : pages) if (!store(page)) return false;
            return true;
        }
    }

    /** The size the user gave the window; 0 when they never did. */
    private double remembered(String key) {
        double value = store.getDouble(key, 0);
        return Double.isFinite(value) ? value : 0;
    }
}
