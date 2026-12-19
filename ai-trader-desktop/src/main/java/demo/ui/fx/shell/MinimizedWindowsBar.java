package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.toolwindow.ToolRail;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;

import java.util.List;
import java.util.Map;

/**
 * The middle of the status bar used as a task bar: one square icon per minimized window of the
 * active perspective. A click restores the window, a drag carries it onto a side rail, an open
 * tool window or the central area, just like a rail button. Icons that do not fit move into a
 * compact overflow menu, so the account values and the connection state are never covered.
 */
public final class MinimizedWindowsBar extends HBox {
    static final double ICON_WIDTH = 18;
    static final double SPACING = 2;
    static final double OVERFLOW_WIDTH = 26;
    private static final double ICON = 12;
    private static final Map<String, String> SLOT_LABELS = Map.of(
            "LEFT_TOP", "Links oben", "LEFT_BOTTOM", "Links unten", "RIGHT_TOP", "Rechts oben", "RIGHT_BOTTOM", "Rechts unten");

    private final ObservableValue<PerspectiveView> active;
    private final ListChangeListener<PanelHost.MinimizedWindow> listener = change -> rebuild();
    private ObservableList<PanelHost.MinimizedWindow> windows;
    private int fitting = Integer.MAX_VALUE;

    public MinimizedWindowsBar(ObservableValue<PerspectiveView> active) {
        this.active = active;
        setId("minimized-windows");
        getStyleClass().add("minimized-bar");
        setSpacing(SPACING);
        setMinWidth(0);
        setFillHeight(false);
        setAlignment(javafx.geometry.Pos.CENTER);
        active.addListener((observable, oldValue, value) -> follow(value));
        widthProperty().addListener((observable, oldValue, value) -> {
            int fit = fitting(value.doubleValue(), windows == null ? 0 : windows.size());
            if (fit != fitting) rebuild();
        });
        follow(active.getValue());
    }

    /** Number of icons that fit beside the overflow button; all of them when there is room. */
    static int fitting(double width, int count) {
        if (count == 0 || width <= 0) return count;
        double all = count * ICON_WIDTH + (count - 1) * SPACING;
        if (all <= width) return count;
        double room = width - OVERFLOW_WIDTH - SPACING;
        return (int) Math.max(0, Math.floor((room + SPACING) / (ICON_WIDTH + SPACING)));
    }

    private void follow(PerspectiveView view) {
        if (windows != null) windows.removeListener(listener);
        windows = view == null ? null : view.panels().minimizedWindows();
        if (windows != null) windows.addListener(listener);
        rebuild();
    }

    private void rebuild() {
        getChildren().clear();
        List<PanelHost.MinimizedWindow> items = windows == null ? List.of() : List.copyOf(windows);
        fitting = fitting(getWidth(), items.size());
        int shown = Math.min(fitting, items.size());
        for (int i = 0; i < shown; i++) getChildren().add(button(items.get(i)));
        if (shown < items.size()) getChildren().add(overflow(items.subList(shown, items.size())));
    }

    private Button button(PanelHost.MinimizedWindow window) {
        Button button = new Button();
        button.getStyleClass().add("minimized-window");
        button.setId("minimized-" + window.panelId());
        button.setGraphic(Icons.of(PerspectiveView.icon(window.kind()), ICON));
        button.setFocusTraversable(false);
        button.setTooltip(new Tooltip(tooltip(window)));
        button.getProperties().put("panelId", window.panelId());
        button.setOnAction(event -> restore(window.panelId()));
        button.setContextMenu(contextMenu(window));
        button.setOnDragDetected(event -> {
            if (event.getButton() != MouseButton.PRIMARY) return;
            Dragboard dragboard = button.startDragAndDrop(TransferMode.MOVE);
            ClipboardContent content = new ClipboardContent();
            content.putString(ToolRail.DRAG_FORMAT_PREFIX + window.panelId());
            dragboard.setContent(content);
            dragboard.setDragView(button.snapshot(null, null));
            event.consume();
        });
        return button;
    }

    private Node overflow(List<PanelHost.MinimizedWindow> hidden) {
        Button more = new Button();
        more.getStyleClass().add("minimized-overflow");
        more.setId("minimized-overflow");
        more.setFocusTraversable(false);
        Label count = new Label("+" + hidden.size());
        more.setGraphic(count);
        more.setTooltip(new Tooltip(hidden.size() == 1 ? "1 weiteres minimiertes Fenster" : hidden.size() + " weitere minimierte Fenster"));
        ContextMenu menu = new ContextMenu();
        for (PanelHost.MinimizedWindow window : hidden) {
            MenuItem item = new MenuItem(tooltip(window), Icons.of(PerspectiveView.icon(window.kind()), ICON));
            item.setOnAction(event -> restore(window.panelId()));
            menu.getItems().add(item);
        }
        more.setOnAction(event -> menu.show(more, Side.TOP, 0, 0));
        return more;
    }

    private ContextMenu contextMenu(PanelHost.MinimizedWindow window) {
        MenuItem restore = new MenuItem("Wiederherstellen");
        restore.setOnAction(event -> restore(window.panelId()));
        Menu dock = new Menu("Anheften");
        for (String slot : ToolArrangement.SLOTS) {
            MenuItem item = new MenuItem(SLOT_LABELS.get(slot));
            item.setOnAction(event -> execute(new WorkspaceCommand.MoveTool(window.panelId(), slot, Integer.MAX_VALUE)));
            dock.getItems().add(item);
        }
        MenuItem close = new MenuItem("Schließen");
        close.setOnAction(event -> execute(new WorkspaceCommand.ClosePanel(window.panelId())));
        return new ContextMenu(restore, dock, new SeparatorMenuItem(), close);
    }

    private static String tooltip(PanelHost.MinimizedWindow window) {
        String label = window.kind().label();
        String title = window.title() == null || window.title().isBlank() ? label : window.title();
        return title.equals(label) || title.startsWith(label) ? title : label + ": " + title;
    }

    private void restore(String panelId) {
        execute(new WorkspaceCommand.MinimizePanel(panelId, false));
    }

    private void execute(WorkspaceCommand command) {
        PerspectiveView view = active.getValue();
        if (view != null) view.workspace().execute(command);
    }
}
