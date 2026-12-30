package demo.ui.fx.settings;

import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A window made of pages as its tests use it: its tabs, its controls, and what has to hold for every page at every size. */
abstract class PagesOnScreen {
    static {
        MemoryPreferences.use();
    }

    static final Rectangle2D LARGE = new Rectangle2D(0, 0, 1920, 1040);
    /** A laptop with 1366 × 768 pixels at a scale of 150 %, less the task bar. */
    static final Rectangle2D SMALL = new Rectangle2D(0, 0, 910, 472);

    @TempDir Path directory;
    SettingsFixture stores;
    Dialog<Void> dialog;

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @BeforeEach void freshStores() throws Exception {
        MemoryPreferences.forget();
        stores = onFx(() -> new SettingsFixture(directory));
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (dialog != null && dialog.isShowing()) dialog.close();
            ThemeManager.get().preview(Theme.METAL);
            PatternRules.use(PatternSettings.defaults());
            return null;
        });
    }

    /**
     * The same scroll container on every page: vertical only, shown only where the window is too low, everything
     * reachable, nothing cut off at the side.
     *
     * @param roomForEverything whether the window is as tall as it wants to be, so that no page may scroll
     */
    final void checkEveryPage(boolean roomForEverything) throws Exception {
        for (SettingsPage page : pages()) {
            choose(page.id());
            onFx(() -> {
                Labeled tab = control("settings-tab-" + page.id());
                assertEquals(page.title(), ((Text) tab.lookup(".text")).getText(), "the tab in bold is not shortened");
                return null;
            });
            for (int sheet = 0; sheet < page.sheets().size(); sheet++) {
                select(page, sheet);
                ScrollPane scroll = (ScrollPane) page.sheets().get(sheet).view();
                String where = page.title() + " at " + stage().getWidth() + " x " + stage().getHeight();
                onFx(() -> {
                    assertEquals(1, below(scroll, ScrollPane.class).size(), where + ": one scroll container, not one inside another");
                    for (ScrollBar bar : below(dialog.getDialogPane(), ScrollBar.class)) {
                        if (bar.getOrientation() == Orientation.HORIZONTAL) assertFalse(shown(bar), where + ": no horizontal scroll bar");
                    }
                    Bounds port = scroll.localToScene(scroll.getLayoutBounds());
                    Parent cards = (Parent) scroll.getContent();
                    double needed = cards.getLayoutBounds().getHeight();
                    boolean tooLow = needed > scroll.getViewportBounds().getHeight() + 0.5;
                    boolean bar = scroll.lookupAll(".scroll-bar").stream().map(ScrollBar.class::cast)
                            .anyMatch(each -> each.getOrientation() == Orientation.VERTICAL && shown(each));
                    assertEquals(tooLow, bar, where + ": a vertical bar exactly when the page is taller than the window");
                    if (roomForEverything && !page.longList()) assertFalse(bar, where + ": on a normal screen everything is in sight");
                    double right = port.getMinX() + scroll.getViewportBounds().getWidth();
                    for (Node node : below(cards, Node.class)) {
                        // A text field shows as much of its text as fits.
                        if (!shown(node) || node.getParent() != null && inside(node.getParent(), TextInputControl.class)) continue;
                        Bounds bounds = node.localToScene(node.getLayoutBounds());
                        assertTrue(bounds.getMaxX() <= right + 0.5, where + ": cut off at the side: " + node);
                    }
                    for (Labeled text : below(cards, Labeled.class)) {
                        // A choice may shorten its entry, its list shows it whole.
                        if (!shown(text) || text.getText() == null || inside(text, ComboBox.class) || inside(text, ColorPicker.class)) continue;
                        // A path may be shortened in its middle, its tooltip shows it whole.
                        if (text.getTextOverrun() == OverrunStyle.CENTER_ELLIPSIS && text.getTooltip() != null) continue;
                        if (text.lookup(".text") instanceof Text drawn) {
                            assertEquals(text.getText().replaceAll("\\s", ""), drawn.getText().replaceAll("\\s", ""), where + ": shortened");
                        }
                    }
                    // The end of the page can be reached.
                    scroll.setVvalue(scroll.getVmax());
                    scroll.layout();
                    double end = cards.localToScene(cards.getLayoutBounds()).getMaxY();
                    assertTrue(end <= port.getMaxY() + 0.5, where + ": the last card is reachable");
                    scroll.setVvalue(0);
                    return null;
                });
            }
        }
    }

    /** The texts of one sheet of the page in front, from top to bottom. */
    final List<String> texts(int sheet) throws Exception {
        return onFx(() -> below(nav().chosen().sheets().get(sheet).view(), Label.class).stream().filter(PagesOnScreen::shown).map(Label::getText).toList());
    }

    /** Every page in both themes, large and small, as pictures to look at. */
    final void pictures(String name) throws Exception {
        for (SettingsPage page : pages()) {
            choose(page.id());
            for (int sheet = 0; sheet < page.sheets().size(); sheet++) {
                select(page, sheet);
                picture(name + "-" + page.id() + (page.sheets().size() > 1 ? "-" + (sheet + 1) : ""));
            }
        }
    }

    final void picture(String name) throws Exception {
        onFx(() -> {
            UiPreview.write(dialog.getDialogPane(), name + ".png");
            return null;
        });
    }

    /** Does something on the UI thread and lets everything run that follows from it. */
    final void act(Runnable action) throws Exception {
        onFx(() -> {
            action.run();
            return null;
        });
        settle();
    }

    final Button button(String text) {
        return below(dialog.getDialogPane(), Button.class).stream().filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    final Stage stage() {
        return (Stage) dialog.getDialogPane().getScene().getWindow();
    }

    final SettingsNav nav() {
        return (SettingsNav) dialog.getDialogPane().lookup("#settings-nav");
    }

    final List<SettingsPage> pages() {
        return nav().getItems();
    }

    final SettingsPage page(String id) {
        return pages().stream().filter(page -> page.id().equals(id)).findFirst().orElseThrow();
    }

    final void choose(String id) throws Exception {
        onFx(() -> {
            nav().choose(page(id));
            return null;
        });
        settle();
    }

    final void select(SettingsPage page, int sheet) throws Exception {
        onFx(() -> {
            page.select(sheet);
            return null;
        });
        settle();
    }

    final void press(KeyCode code, boolean control, boolean shift) throws Exception {
        onFx(() -> {
            Node focus = dialog.getDialogPane().getScene().getFocusOwner();
            focus.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, control, false, false));
            return null;
        });
        settle();
    }

    final Node find(String id) {
        return dialog.getDialogPane().lookup("#" + id);
    }

    @SuppressWarnings("unchecked")
    final <T extends Node> T control(String id) {
        Node node = find(id);
        assertNotNull(node, id);
        return (T) node;
    }

    static boolean shown(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (!at.isVisible()) return false;
        }
        return true;
    }

    static boolean inside(Node node, Class<?> type) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (type.isInstance(at)) return true;
        }
        return false;
    }

    /** The node itself and everything below it of this type. */
    static <T> List<T> below(Node node, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (type.isInstance(node)) found.add(type.cast(node));
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) found.addAll(below(child, type));
        }
        return found;
    }

    /** Lets everything run that was put off, and two layout passes. */
    static void settle() throws Exception {
        for (int i = 0; i < 2; i++) {
            java.util.concurrent.CountDownLatch pulse = new java.util.concurrent.CountDownLatch(2);
            onFx(() -> {
                new javafx.animation.AnimationTimer() {
                    @Override public void handle(long now) {
                        pulse.countDown();
                        if (pulse.getCount() == 0) stop();
                    }
                }.start();
                Platform.requestNextPulse();
                return null;
            });
            assertTrue(pulse.await(10, TimeUnit.SECONDS));
        }
    }

    static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            return task.get(30, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            if (failure.getCause() instanceof AssertionError assertion) throw assertion;
            throw failure;
        }
    }
}
