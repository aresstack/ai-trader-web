package demo.ui.fx.settings;

import demo.ui.fx.present.GuidedWindow;
import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
    /** Between the settings and the advisors, when they stand beside each other. */
    private static final double GAP = 12;
    static final String SAVE = "Speichern", CANCEL = "Abbrechen";

    private final Supplier<List<SettingsPage>> pages;
    private final Preferences store;
    /** The one on the screen; null while there is none. */
    private View open;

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
        if (open != null) {
            // An advisor opened them; from now on they are the user's.
            open.comeBack(place, true);
            return;
        }
        View view = new View(owner, pages.get(), Dialogs.screen(owner), place, false);
        view.dialog.showAndWait();
        view.after.run();
    }

    /**
     * Opens the settings for an advisor that shows where something stands: beside the desk, so that the user can go on
     * talking and working. Settings that are open already turn to the place.
     *
     * @param talk where on the screen the user talks with the advisor, left free where there is room; may be null
     */
    void beside(Window owner, String place, Bounds talk) {
        if (open != null) open.comeBack(place, false);
        else new View(owner, pages.get(), Dialogs.screen(owner), place, true).appear(owner, talk);
    }

    /** The window on the screen; empty while there is none. */
    Optional<View> open() {
        return Optional.ofNullable(open);
    }

    /** New pages with the values that hold now; whoever takes them calls {@link SettingsPage#closed} on each. */
    List<SettingsPage> pages() {
        return pages.get();
    }

    /** The window, ready to be shown on a screen with this free area. */
    Dialog<Void> build(Window owner, String place, Rectangle2D screen) {
        return new View(owner, pages.get(), screen, place, false).dialog;
    }

    final class View extends PagesDialog {
        /** The id of the control to go to, or null. */
        private final String control;
        /** Whether an advisor opened it beside the desk. */
        private final boolean beside;
        /** Whether the user has pressed anything in it. */
        private boolean used;
        /** The pages the user has done something on. */
        private final Set<SettingsPage> handled = new HashSet<>();
        /** What a page leads to that begins once the settings are stored and closed. */
        private Runnable after = () -> { };

        private View(Window owner, List<SettingsPage> pages, Rectangle2D screen, String place, boolean beside) {
            super(owner, "Einstellungen", pages, false, screen);
            this.beside = beside;
            if (beside) dialog.initModality(Modality.NONE);
            pane.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> used |= GuidedWindow.own(event));
            pane.addEventFilter(KeyEvent.KEY_PRESSED, event -> used |= GuidedWindow.own(event));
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
            open = this;
            if (control == null) nav.requestFocus();
            // Once the window has its size, so that there is something to scroll.
            else Platform.runLater(() -> nav.chosen().point(control));
        }

        @Override void closed() {
            if (open == this) open = null;
            if (beside) Platform.runLater(after);
        }

        @Override void resized(double width, double height) {
            store.putDouble(SIZE_WIDTH, width);
            store.putDouble(SIZE_HEIGHT, height);
        }

        @Override void handled(SettingsPage page) {
            handled.add(page);
        }

        /** Comes on the screen over the middle of its owner, or moves to the side as far as it takes to leave the talk free. */
        private void appear(Window owner, Bounds talk) {
            double width = pane.getPrefWidth(), middle = owner.getX() + (owner.getWidth() - width) / 2;
            if (talk != null && middle < talk.getMaxX() + GAP && middle + width > talk.getMinX() - GAP) {
                boolean roomOnTheLeft = talk.getMinX() - owner.getX() > owner.getX() + owner.getWidth() - talk.getMaxX();
                dialog.setX(roomOnTheLeft ? talk.getMinX() - GAP - width : talk.getMaxX() + GAP);
                dialog.setY(owner.getY() + (owner.getHeight() - pane.getPrefHeight()) / 2);
            }
            open = this;
            dialog.show();
        }

        /** Is on the screen already: turns to the place and comes to the front. */
        private void comeBack(String place, boolean users) {
            used |= users;
            if (place != null) go(place);
            ((Stage) pane.getScene().getWindow()).toFront();
        }

        /**
         * Brings something into sight and gives what is to be framed.
         *
         * @param sheet null for the page itself, which is its tab on the left
         * @param node  null for the sheet itself, which is its tab above the page
         */
        Node bring(SettingsPage page, SettingsSheet sheet, Node node) {
            nav.choose(page);
            if (sheet == null) return nav.tab(page);
            if (node == null) return page.tab(sheet);
            page.bring(sheet, node);
            return node;
        }

        Node button(String name) {
            return pane.getButtonTypes().stream().filter(type -> type.getText().equals(name)).findFirst().map(pane::lookupButton).orElseThrow();
        }

        /** Whether an advisor opened it and the user has not taken it up. */
        boolean untouched() {
            return beside && !used;
        }

        /** Closes the window, unless the user has done something on a page. @return whether it is closed */
        boolean leave() {
            if (!handled.isEmpty() || busy().get()) return false;
            dialog.close();
            return true;
        }

        /** @return the button that stores everything */
        private Button buttons() {
            ButtonType save = new ButtonType(SAVE, ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType(CANCEL, ButtonBar.ButtonData.CANCEL_CLOSE);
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
            // Beside the desk the user may have changed something there meanwhile, e.g. an advisor's model: a page nobody
            // did anything on would bring back what was there before.
            List<SettingsPage> stored = pages.stream().filter(page -> !beside || handled.contains(page)).toList();
            for (SettingsPage page : stored) {
                if (page.problemProperty().get().isEmpty()) continue;
                nav.choose(page);
                return false;
            }
            for (SettingsPage page : stored) if (!store(page)) return false;
            return true;
        }
    }

    /** The size the user gave the window; 0 when they never did. */
    private double remembered(String key) {
        double value = store.getDouble(key, 0);
        return Double.isFinite(value) ? value : 0;
    }
}
