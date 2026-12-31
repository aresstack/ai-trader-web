package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.TabStrip;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Popup;

/**
 * Takes a tab by the hand: pulled along its row it changes its place, pulled out of it it goes where {@link DropTargets} finds
 * a place for it. Its name follows the pointer meanwhile. Escape lets everything be as it was. A click stays a click: the
 * tab comes along only after a clear pull. All windows with a {@link TabStrip} share this one gesture.
 */
final class TabDrag {
    private static final double PULL = 8;
    /** Where the name hangs, so that it does not hide what lies under the pointer. */
    private static final double RIGHT = 14, DOWN = 14;
    /** Nothing happens where the pointer is. */
    private static final PseudoClass IDLE = PseudoClass.getPseudoClass("idle");

    private enum Phase { PRESSED, MOVING, GIVEN_UP }

    /** @param button what the press has begun to push; it must not take it for a click once the tab was moved */
    private record Grip(String panelId, TabStrip row, String tab, double x, double y, ButtonBase button) { }

    private final DropTargets targets;
    private final Label name = new Label();
    private final Popup label = new Popup();
    private final EventHandler<InputEvent> giveUp = this::giveUp;
    /** Null while no tab is pressed. */
    private Grip grip;
    private Phase phase;
    private Scene scene;

    TabDrag(DropTargets targets) {
        this.targets = targets;
        name.getStyleClass().add("tab-in-hand");
        name.setGraphicTextGap(6);
        label.getContent().add(name);
        label.setAutoFix(false);
        label.setHideOnEscape(false);
    }

    /** The tabs of this window can be moved from now on. */
    void watch(String panelId, TabStrip row) {
        row.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> press(panelId, row, event));
        row.addEventFilter(MouseEvent.MOUSE_DRAGGED, this::pull);
        row.addEventFilter(MouseEvent.MOUSE_RELEASED, this::release);
    }

    private void press(String panelId, TabStrip row, MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) {
            // A second button in the middle of a move means nothing.
            if (phase == Phase.MOVING) event.consume();
            return;
        }
        end();
        String tab = row.taken(event);
        if (tab == null) return;
        grip = new Grip(panelId, row, tab, event.getScreenX(), event.getScreenY(), button(event));
        phase = Phase.PRESSED;
    }

    private static ButtonBase button(MouseEvent event) {
        for (Node at = event.getTarget() instanceof Node node ? node : null; at != null; at = at.getParent()) if (at instanceof ButtonBase button) return button;
        return null;
    }

    private void pull(MouseEvent event) {
        if (grip == null || !event.isPrimaryButtonDown()) return;
        double x = event.getScreenX(), y = event.getScreenY();
        if (phase == Phase.PRESSED && Math.hypot(x - grip.x(), y - grip.y()) >= PULL) begin();
        if (phase == Phase.PRESSED) return;
        event.consume();
        if (phase == Phase.MOVING) follow(x, y);
    }

    private void begin() {
        phase = Phase.MOVING;
        letGo();
        grip.row().lift(grip.tab());
        name.setText(grip.row().label(grip.tab()));
        scene = grip.row().getScene();
        scene.addEventFilter(KeyEvent.KEY_PRESSED, giveUp);
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, giveUp);
    }

    private void follow(double x, double y) {
        WorkspaceCommand command = targets.hover(grip.panelId(), grip.tab(), x, y).orElse(null);
        name.pseudoClassStateChanged(IDLE, command == null);
        boolean apart = command instanceof WorkspaceCommand.TakeOutTab;
        if (apart != (name.getGraphic() != null)) name.setGraphic(apart ? Icons.of(Icons.UNDOCK, 12) : null);
        if (label.isShowing()) {
            label.setX(x + RIGHT);
            label.setY(y + DOWN);
        } else {
            label.show(scene.getWindow(), x + RIGHT, y + DOWN);
        }
    }

    /** The event goes on to what was pressed: without it JavaFX takes the whole window for pressed until the next click. */
    private void release(MouseEvent event) {
        if (grip == null || event.getButton() != MouseButton.PRIMARY) return;
        Grip held = grip;
        Phase last = phase;
        if (last != Phase.PRESSED) letGo();
        end();
        if (last == Phase.MOVING) targets.drop(held.panelId(), held.tab(), event.getScreenX(), event.getScreenY());
    }

    /** With Escape, and when the pointer moves without a pressed button: then nobody has told that it was let go. */
    private void giveUp(Event event) {
        if (phase != Phase.MOVING || event instanceof KeyEvent key && key.getCode() != KeyCode.ESCAPE) return;
        event.consume();
        putDown();
        phase = Phase.GIVEN_UP;
    }

    /** The pointer comes back over the button while it is still pressed, and pushes it again. */
    private void letGo() {
        if (grip.button() != null) grip.button().disarm();
    }

    private void end() {
        if (phase == Phase.MOVING) putDown();
        grip = null;
        phase = null;
    }

    private void putDown() {
        targets.clear();
        grip.row().lift(null);
        label.hide();
        scene.removeEventFilter(KeyEvent.KEY_PRESSED, giveUp);
        scene.removeEventFilter(MouseEvent.MOUSE_MOVED, giveUp);
        scene = null;
    }
}
