package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;

import java.util.ArrayList;
import java.util.List;

/**
 * Perspective tabs in the title bar: click activates, double click renames inline, the close
 * glyph closes, drag-and-drop reorders, and the plus button opens templates.
 */
public final class PerspectiveTabs extends HBox {
    private static final String DRAG_PREFIX = "aitrader/perspective:";
    private final FxPerspectives perspectives;

    public PerspectiveTabs(FxPerspectives perspectives) {
        super(2);
        this.perspectives = perspectives;
        getStyleClass().add("perspective-tabs");
        setAlignment(Pos.CENTER_LEFT);
        perspectives.tabs().addListener((ListChangeListener<FxPerspectives.Tab>) change -> rebuild());
        perspectives.activeIdProperty().addListener((observable, oldValue, value) -> rebuild());
        rebuild();
    }

    /** The least all tabs and the plus button can show side by side. */
    double leastWidth() {
        return computeMinWidth(-1);
    }

    private void rebuild() {
        getChildren().clear();
        for (FxPerspectives.Tab tab : perspectives.tabs()) getChildren().add(tab(tab));
        Button add = new Button();
        add.setGraphic(Icons.of(Icons.PLUS, 14));
        add.getStyleClass().addAll("icon-button", "tab-add");
        add.setTooltip(new Tooltip("Neue Perspektive (Strg+T)"));
        add.setFocusTraversable(false);
        add.setOnAction(event -> templateMenu().show(add, Side.BOTTOM, 0, 0));
        demo.ui.fx.present.AdvisorMay.open(add, () -> templateMenu().getItems());
        getChildren().add(add);
    }

    private Node tab(FxPerspectives.Tab tab) {
        boolean active = tab.id().equals(perspectives.activeId());
        Label name = new Label(tab.name());
        Button close = new Button();
        close.setGraphic(Icons.of(Icons.CLOSE, 10));
        close.getStyleClass().addAll("icon-button", "tab-close");
        close.setFocusTraversable(false);
        close.setTooltip(new Tooltip("Perspektive schließen"));
        close.setOnAction(event -> perspectives.execute(new WorkspaceCommand.ClosePerspective(tab.id())));
        HBox box = new TabBox(name, close, perspectives.tabs().size() > 1, active);
        box.getStyleClass().add("perspective-tab");
        if (active) box.getStyleClass().add("active");
        box.setAlignment(Pos.CENTER_LEFT);
        box.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY) return;
            if (event.getClickCount() == 2) rename(box, name, tab);
            else if (!active) perspectives.execute(new WorkspaceCommand.ActivatePerspective(tab.id()));
        });
        box.setOnContextMenuRequested(event -> contextMenu(tab, box, name).show(box, event.getScreenX(), event.getScreenY()));
        installDrag(box, tab);
        return box;
    }

    /**
     * A tab whose name comes first. Where the names of many tabs do not fit, only the chosen one keeps its width and its
     * closing glyph; the others are closed in their right-click menu.
     */
    private static final class TabBox extends HBox {
        private final Label name;
        private final Button close;
        private final boolean closable;
        private final boolean active;

        TabBox(Label name, Button close, boolean closable, boolean active) {
            super(4, name, close);
            this.name = name;
            this.close = close;
            this.closable = closable;
            this.active = active;
            close.setVisible(closable);
            if (active) setMinWidth(USE_PREF_SIZE);
        }

        @Override protected void layoutChildren() {
            super.layoutChildren();
            boolean cut = !active && name.getParent() == this && name.getWidth() < name.prefWidth(-1);
            close.setVisible(closable && !cut);
            if (cut) name.resize(getWidth() - snappedLeftInset() - snappedRightInset(), name.getHeight());
        }
    }

    private void rename(HBox box, Label name, FxPerspectives.Tab tab) {
        TextField field = new TextField(tab.name());
        field.getStyleClass().add("tab-rename");
        field.setPrefColumnCount(Math.max(6, tab.name().length()));
        Runnable commit = () -> {
            String value = field.getText().strip();
            if (!value.isEmpty() && !value.equals(tab.name())) {
                perspectives.execute(new WorkspaceCommand.RenamePerspective(tab.id(), value));
            } else {
                rebuild();
            }
        };
        field.setOnAction(event -> commit.run());
        field.focusedProperty().addListener((observable, was, focused) -> { if (!focused) commit.run(); });
        field.setOnKeyPressed(event -> { if (event.getCode() == javafx.scene.input.KeyCode.ESCAPE) rebuild(); });
        box.getChildren().set(0, field);
        field.requestFocus();
        field.selectAll();
    }

    private ContextMenu contextMenu(FxPerspectives.Tab tab, HBox box, Label name) {
        MenuItem rename = new MenuItem("Umbenennen");
        rename.setOnAction(event -> rename(box, name, tab));
        MenuItem duplicate = new MenuItem("Duplizieren");
        duplicate.setOnAction(event -> perspectives.execute(new WorkspaceCommand.DuplicatePerspective(tab.id())));
        MenuItem close = new MenuItem("Schließen");
        close.setDisable(perspectives.tabs().size() <= 1);
        close.setOnAction(event -> perspectives.execute(new WorkspaceCommand.ClosePerspective(tab.id())));
        return new ContextMenu(rename, duplicate, demo.ui.fx.menu.WindowMenu.reset(perspectives, tab.id()), new SeparatorMenuItem(), close);
    }

    private ContextMenu templateMenu() {
        ContextMenu menu = new ContextMenu();
        for (WorkspaceConfiguration template : PerspectiveTemplates.all()) {
            MenuItem item = new MenuItem(template.name());
            item.setOnAction(event -> perspectives.execute(new WorkspaceCommand.CreatePerspective(template.name(), template.id())));
            menu.getItems().add(item);
        }
        MenuItem blank = new MenuItem("Leer");
        blank.setOnAction(event -> perspectives.execute(new WorkspaceCommand.CreatePerspective("Neu", null)));
        menu.getItems().addAll(new SeparatorMenuItem(), blank);
        return menu;
    }

    private void installDrag(HBox box, FxPerspectives.Tab tab) {
        box.setOnDragDetected(event -> {
            Dragboard dragboard = box.startDragAndDrop(TransferMode.MOVE);
            ClipboardContent content = new ClipboardContent();
            content.putString(DRAG_PREFIX + tab.id());
            dragboard.setContent(content);
            dragboard.setDragView(box.snapshot(null, null));
            event.consume();
        });
        box.setOnDragOver(event -> {
            if (dragged(event.getDragboard()) != null) {
                event.acceptTransferModes(TransferMode.MOVE);
                if (!box.getStyleClass().contains("drop-target")) box.getStyleClass().add("drop-target");
            }
            event.consume();
        });
        box.setOnDragExited(event -> box.getStyleClass().remove("drop-target"));
        box.setOnDragDropped(event -> {
            String moved = dragged(event.getDragboard());
            if (moved != null && !moved.equals(tab.id())) {
                List<String> order = new ArrayList<>(perspectives.tabs().stream().map(FxPerspectives.Tab::id).toList());
                order.remove(moved);
                int target = order.indexOf(tab.id());
                if (event.getX() > box.getWidth() / 2) target++;
                order.add(target, moved);
                perspectives.execute(new WorkspaceCommand.ReorderPerspectives(order));
                event.setDropCompleted(true);
            }
            box.getStyleClass().remove("drop-target");
            event.consume();
        });
    }

    private static String dragged(Dragboard dragboard) {
        if (!dragboard.hasString() || !dragboard.getString().startsWith(DRAG_PREFIX)) return null;
        return dragboard.getString().substring(DRAG_PREFIX.length());
    }
}
