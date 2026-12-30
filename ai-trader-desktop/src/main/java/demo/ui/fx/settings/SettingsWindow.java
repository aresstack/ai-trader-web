package demo.ui.fx.settings;

import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.event.ActionEvent;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.List;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/**
 * The settings: the pages as tabs below each other on the left, the chosen page on the right, "Speichern" and
 * "Abbrechen" below. What a page looks like is decided in {@link SettingsPage}, so all of them share one design.
 *
 * <p>The window opens as tall as its tallest page needs, never larger than the screen, and can be resized at its
 * edges. It comes back on the page and in the size it was left with.
 */
public final class SettingsWindow {
    /** The window cannot be made smaller than this; every page still shows whole lines then. */
    static final double MIN_WIDTH = 700;
    static final double MIN_HEIGHT = 320;
    private static final double WIDTH = 880;
    /** Kept free around the window on a small screen. */
    private static final double SCREEN_MARGIN = 12;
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
     * @param pageId the page to open, see {@link SettingsPage#id()}, with "/" and the id of one of its controls to go
     *               to exactly that one, e.g. "access/access-finnhub"; null or unknown: the page used last
     */
    public void show(Window owner, String pageId) {
        build(owner, pageId).showAndWait();
    }

    private Dialog<Void> build(Window owner, String pageId) {
        return build(owner, pageId, screen(owner));
    }

    /** The window, ready to be shown on a screen with this free area. */
    Dialog<Void> build(Window owner, String pageId, Rectangle2D screen) {
        return new View(owner, pages.get(), screen).open(pageId);
    }

    private final class View {
        private final List<SettingsPage> pages;
        private final Dialog<Void> dialog = new Dialog<>();
        private final DialogPane pane = dialog.getDialogPane();
        private final SettingsNav nav;
        private final StackPane deck = new StackPane();
        /** Why the last attempt to save failed, until another page is chosen or saving is tried again. */
        private final ReadOnlyStringWrapper failure = new ReadOnlyStringWrapper("");
        private final Label message = new Label();
        private final Rectangle2D screen;

        View(Window owner, List<SettingsPage> pages, Rectangle2D screen) {
            this.pages = List.copyOf(pages);
            this.screen = screen;
            nav = new SettingsNav(this.pages);
            this.pages.forEach(page -> page.turnWith(id -> nav.choose(find(id, page))));
            if (owner != null) dialog.initOwner(owner);
            Dialogs.decorate(dialog);
            dialog.setTitle("Einstellungen");
            pane.getStyleClass().add("settings-window");
            pane.getStylesheets().add(SettingsWindow.class.getResource("/demo/ui/fx/settings.css").toExternalForm());
            deck.getStyleClass().add("settings-deck");
            deck.setMinSize(0, 0);
            message.setId("settings-message");
            message.getStyleClass().add("settings-message");
            message.setWrapText(true);
            message.setMinHeight(Region.USE_PREF_SIZE);
            message.setMaxWidth(Double.MAX_VALUE);
            message.managedProperty().bind(message.textProperty().isNotEmpty());
            message.visibleProperty().bind(message.managedProperty());
            BorderPane content = new BorderPane(deck);
            content.setLeft(nav);
            content.setBottom(message);
            pane.setContent(content);
            addButtons();
            pane.addEventHandler(KeyEvent.KEY_PRESSED, this::switchByKey);
        }

        Dialog<Void> open(String place) {
            int slash = place == null ? -1 : place.indexOf('/');
            String pageId = slash < 0 ? place : place.substring(0, slash);
            size();
            nav.getSelectionModel().selectedItemProperty().addListener((observable, before, page) -> {
                if (page != null) turnTo(page);
            });
            nav.choose(find(pageId, find(store.get(PAGE, ""), pages.get(0))));
            Stage stage = (Stage) pane.getScene().getWindow();
            // Not the dialog's own "shown": a dialog that waits for its end sends that before the window has a size.
            stage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
                stage.setMinWidth(Math.min(MIN_WIDTH, stage.getWidth()));
                stage.setMinHeight(Math.min(MIN_HEIGHT, stage.getHeight()));
                // Over an owner that lies partly outside, the window itself still stays on the screen.
                stage.setX(within(stage.getX(), screen.getMinX(), screen.getMaxX() - stage.getWidth()));
                stage.setY(within(stage.getY(), screen.getMinY(), screen.getMaxY() - stage.getHeight()));
                WindowEdges.install(stage, pane, () -> {
                    store.putDouble(SIZE_WIDTH, stage.getWidth());
                    store.putDouble(SIZE_HEIGHT, stage.getHeight());
                });
                if (slash < 0) nav.requestFocus();
                // Once the window has its size, so that there is something to scroll.
                else Platform.runLater(() -> nav.chosen().point(place.substring(slash + 1)));
            });
            dialog.setOnHidden(event -> pages.forEach(SettingsPage::closed));
            return dialog;
        }

        private SettingsPage find(String id, SettingsPage otherwise) {
            return pages.stream().filter(page -> page.id().equals(id)).findFirst().orElse(otherwise);
        }

        private void turnTo(SettingsPage page) {
            failure.set("");
            message.textProperty().bind(Bindings.createStringBinding(
                    () -> failure.get().isEmpty() ? page.problemProperty().get() : failure.get(), failure, page.problemProperty()));
            deck.getChildren().setAll(page.view());
            store.put(PAGE, page.id());
            page.shown();
        }

        private void addButtons() {
            ButtonType save = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
            pane.getButtonTypes().addAll(save, cancel);
            BooleanBinding busy = Bindings.createBooleanBinding(
                    () -> pages.stream().anyMatch(page -> page.busyProperty().get()),
                    pages.stream().map(SettingsPage::busyProperty).toArray(javafx.beans.Observable[]::new));
            Node saveButton = pane.lookupButton(save);
            saveButton.disableProperty().bind(busy);
            pane.lookupButton(cancel).disableProperty().bind(busy);
            saveButton.addEventFilter(ActionEvent.ACTION, event -> {
                if (!save()) event.consume();
            });
        }

        /** Stores every page. A page that cannot be stored comes to the front with the reason, and the window stays. */
        private boolean save() {
            failure.set("");
            for (SettingsPage page : pages) {
                if (page.problemProperty().get().isEmpty()) continue;
                nav.choose(page);
                return false;
            }
            for (SettingsPage page : pages) {
                try {
                    page.save();
                } catch (RuntimeException reason) {
                    nav.choose(page);
                    failure.set(reason.getMessage() == null ? reason.toString() : reason.getMessage());
                    return false;
                }
            }
            return true;
        }

        /** Ctrl+Tab and Ctrl+Page keys go through the pages from anywhere in the window, with Shift backwards. */
        private void switchByKey(KeyEvent event) {
            if (!event.isShortcutDown()) return;
            boolean tab = event.getCode() == KeyCode.TAB;
            if (event.getCode() == KeyCode.PAGE_DOWN || tab && !event.isShiftDown()) nav.step(1);
            else if (event.getCode() == KeyCode.PAGE_UP || tab) nav.step(-1);
            else return;
            event.consume();
        }

        /**
         * As tall as the tallest page needs, so that a scroll bar shows only where the screen is too small for it;
         * the size the user gave the window comes first.
         */
        private void size() {
            double width = WIDTH;
            double tallest = nav.getPrefHeight();
            deck.setPrefWidth(width - SettingsNav.WIDTH);
            pane.applyCss();
            for (SettingsPage page : pages) {
                if (page.longList()) continue;
                deck.getChildren().setAll(page.view());
                pane.applyCss();
                tallest = Math.max(tallest, page.heightFor(width - SettingsNav.WIDTH - 2));
            }
            deck.getChildren().clear();
            deck.setPrefHeight(tallest);
            double height = pane.prefHeight(width);
            width = remembered(SIZE_WIDTH, width);
            height = remembered(SIZE_HEIGHT, height);
            pane.setMinSize(0, 0);
            pane.setPrefSize(Math.min(Math.max(width, MIN_WIDTH), screen.getWidth() - 2 * SCREEN_MARGIN),
                    Math.min(Math.max(height, MIN_HEIGHT), screen.getHeight() - 2 * SCREEN_MARGIN));
        }
    }

    private double remembered(String key, double otherwise) {
        double value = store.getDouble(key, otherwise);
        return Double.isFinite(value) ? value : otherwise;
    }

    /** The part of the screen that is free for windows, of the screen the owner stands on. */
    private static Rectangle2D screen(Window owner) {
        if (owner != null && owner.getWidth() > 0 && owner.getHeight() > 0) {
            List<Screen> below = Screen.getScreensForRectangle(owner.getX() + owner.getWidth() / 2,
                    owner.getY() + owner.getHeight() / 2, 1, 1);
            if (!below.isEmpty()) return below.get(0).getVisualBounds();
        }
        return Screen.getPrimary().getVisualBounds();
    }

    private static double within(double value, double low, double high) {
        return Math.max(low, Math.min(value, high));
    }
}
