package demo.ui.fx.settings;

import demo.ui.fx.ui.Dialogs;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.event.ActionEvent;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.List;

/**
 * A window made of pages: their tabs below each other on the left, the chosen page on the right, and below them what
 * keeps the window from going on. The settings and the setup are such windows; what a page looks like is decided in
 * {@link SettingsPage}, so everything in both shares one design.
 *
 * <p>The window opens as tall as its tallest page needs, never larger than the screen, and can be resized at its edges.
 */
abstract class PagesDialog {
    /** The window cannot be made smaller than this; every page still shows whole lines then. */
    static final double MIN_WIDTH = 700;
    static final double MIN_HEIGHT = 320;
    static final double WIDTH = 880;
    /** Kept free around the window on a small screen. */
    private static final double SCREEN_MARGIN = 12;

    final List<SettingsPage> pages;
    final Dialog<Void> dialog = new Dialog<>();
    final DialogPane pane = dialog.getDialogPane();
    final SettingsNav nav;
    /** Why the last attempt to save failed, until another page is chosen or saving is tried again. */
    final ReadOnlyStringWrapper failure = new ReadOnlyStringWrapper("");
    private final BorderPane content = new BorderPane();
    private final StackPane deck = new StackPane();
    private final Label message = new Label();
    private final Rectangle2D screen;

    /**
     * @param steps  whether the pages are steps one goes through, whose tabs show which are done
     * @param screen the free area of the screen the window opens on
     */
    PagesDialog(Window owner, String title, List<SettingsPage> pages, boolean steps, Rectangle2D screen) {
        this.pages = List.copyOf(pages);
        this.screen = screen;
        nav = new SettingsNav(this.pages, steps);
        this.pages.forEach(page -> page.turnWith(place -> go(place, page)));
        if (owner != null) dialog.initOwner(owner);
        Dialogs.decorate(dialog);
        dialog.setTitle(title);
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
        content.setCenter(deck);
        content.setLeft(nav);
        content.setBottom(message);
        pane.setContent(content);
        pane.addEventHandler(KeyEvent.KEY_PRESSED, this::switchByKey);
        // Whatever the user does on a page begins with a press in it, also a choice from a list that opens above it.
        deck.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> handled(nav.chosen()));
        deck.addEventFilter(KeyEvent.KEY_PRESSED, event -> handled(nav.chosen()));
        // Somebody whose screen is read to them neither clicks nor types.
        deck.addEventFilter(ActionEvent.ACTION, event -> handled(nav.chosen()));
    }

    /** Puts something below the tabs, at the bottom of their column. */
    final void belowTabs(Node node) {
        VBox column = new VBox(nav, node);
        VBox.setVgrow(nav, Priority.ALWAYS);
        column.getStyleClass().add("settings-side");
        content.setLeft(column);
    }

    /** Called when the user does something on a page. */
    void handled(SettingsPage page) {
    }

    /** Called when another page is chosen, for the one that was in front until now. */
    void left(SettingsPage page) {
    }

    /** Called after a page came to the front, before the page itself is told. */
    abstract void turned(SettingsPage page);

    final SettingsPage find(String id, SettingsPage otherwise) {
        return pages.stream().filter(page -> page.id().equals(id)).findFirst().orElse(otherwise);
    }

    /** Goes to a page, and with "/" and the id of one of its controls to exactly that one. */
    final void go(String place) {
        go(place, nav.chosen());
    }

    private void go(String place, SettingsPage otherwise) {
        int slash = place.indexOf('/');
        nav.choose(find(slash < 0 ? place : place.substring(0, slash), otherwise));
        if (slash >= 0) nav.chosen().point(place.substring(slash + 1));
    }

    /**
     * Makes the window ready to be shown.
     *
     * @param first  the page it opens on
     * @param width  how wide it was left; 0 for the usual width
     * @param height how tall it was left; 0 for as tall as the tallest page needs
     */
    final void prepare(SettingsPage first, double width, double height) {
        size(width, height);
        nav.getSelectionModel().selectedItemProperty().addListener((observable, before, page) -> {
            if (page == null) return;
            if (before != null) left(before);
            // The one before may have come back, because it could not be stored.
            if (nav.chosen() == page) turnTo(page);
        });
        nav.choose(first);
        Stage stage = (Stage) pane.getScene().getWindow();
        // Not the dialog's own "shown": a dialog that waits for its end sends that before the window has a size.
        stage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            stage.setMinWidth(Math.min(MIN_WIDTH, stage.getWidth()));
            stage.setMinHeight(Math.min(MIN_HEIGHT, stage.getHeight()));
            // Over an owner that lies partly outside, the window itself still stays on the screen.
            stage.setX(within(stage.getX(), screen.getMinX(), screen.getMaxX() - stage.getWidth()));
            stage.setY(within(stage.getY(), screen.getMinY(), screen.getMaxY() - stage.getHeight()));
            WindowEdges.install(stage, pane, () -> resized(stage.getWidth(), stage.getHeight()));
            opened();
        });
        dialog.setOnHidden(event -> {
            closed();
            pages.forEach(SettingsPage::closed);
        });
    }

    /** How tall the pages may be at least, for pages that grow while they are used. */
    double least() {
        return 0;
    }

    /** Called once the window is on screen in its size. */
    void opened() {
        nav.requestFocus();
    }

    /** Called when the window is gone, before its pages are told. */
    void closed() {
    }

    /** Called when the user gave the window another size. */
    void resized(double width, double height) {
    }

    private void turnTo(SettingsPage page) {
        failure.set("");
        message.textProperty().bind(Bindings.createStringBinding(
                () -> failure.get().isEmpty() ? page.problemProperty().get() : failure.get(), failure, page.problemProperty()));
        deck.getChildren().setAll(page.view());
        turned(page);
        page.shown();
    }

    /** Whether a page still keeps something; the window waits for it. */
    final BooleanBinding busy() {
        return Bindings.createBooleanBinding(() -> pages.stream().anyMatch(page -> page.busyProperty().get()),
                pages.stream().map(SettingsPage::busyProperty).toArray(javafx.beans.Observable[]::new));
    }

    /** Stores a page; when that is impossible, the page comes to the front with the reason. */
    final boolean store(SettingsPage page) {
        try {
            page.save();
            return true;
        } catch (RuntimeException reason) {
            nav.choose(page);
            failure.set(reason.getMessage() == null ? reason.toString() : reason.getMessage());
            return false;
        }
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
    private void size(double keptWidth, double keptHeight) {
        double tallest = Math.max(least(), nav.getPrefHeight());
        double beside = WIDTH - SettingsNav.WIDTH;
        deck.setPrefWidth(beside);
        pane.applyCss();
        for (SettingsPage page : pages) {
            if (page.longList()) continue;
            deck.getChildren().setAll(page.view());
            pane.applyCss();
            tallest = Math.max(tallest, page.heightFor(beside - 2));
        }
        deck.getChildren().clear();
        deck.setPrefHeight(tallest);
        double height = keptHeight > 0 ? keptHeight : pane.prefHeight(WIDTH);
        double width = keptWidth > 0 ? keptWidth : WIDTH;
        pane.setMinSize(0, 0);
        pane.setPrefSize(Math.min(Math.max(width, MIN_WIDTH), screen.getWidth() - 2 * SCREEN_MARGIN),
                Math.min(Math.max(height, MIN_HEIGHT), screen.getHeight() - 2 * SCREEN_MARGIN));
    }

    /** The part of the screen that is free for windows, of the screen the owner stands on. */
    static Rectangle2D screen(Window owner) {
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
