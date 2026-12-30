package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.collections.ListChangeListener;
import javafx.geometry.HPos;
import javafx.geometry.Side;
import javafx.geometry.VPos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Perspective tabs in the title bar: click activates, double click renames inline, the close
 * glyph closes, drag-and-drop reorders, and the plus button opens templates.
 *
 * <p>A tab is as wide as its name. When there is too little room for all of them, the longest names are
 * shortened first, so that "Depot" and "Trading" stay whole next to a shortened "Marktüberblick".
 */
public final class PerspectiveTabs extends Region {
    private static final String DRAG_PREFIX = "aitrader/perspective:";
    private static final double GAP = 2;
    private final FxPerspectives perspectives;
    private final List<Tab> tabs = new ArrayList<>();
    private final Button add = new Button();

    public PerspectiveTabs(FxPerspectives perspectives) {
        this.perspectives = perspectives;
        getStyleClass().add("perspective-tabs");
        add.setGraphic(Icons.of(Icons.PLUS, 14));
        add.getStyleClass().addAll("icon-button", "tab-add");
        add.setTooltip(new Tooltip("Neue Perspektive (Strg+T)"));
        add.setFocusTraversable(false);
        add.setOnAction(event -> templateMenu().show(add, Side.BOTTOM, 0, 0));
        demo.ui.fx.present.AdvisorMay.open(add, () -> templateMenu().getItems());
        perspectives.tabs().addListener((ListChangeListener<FxPerspectives.Tab>) change -> rebuild());
        perspectives.activeIdProperty().addListener((observable, oldValue, value) -> rebuild());
        rebuild();
    }

    /** The width in which every name can be read, without room for the crosses of the tabs behind. */
    double readableWidth() {
        return together(tabs.stream().mapToDouble(Tab::readable).toArray());
    }

    private double together(double[] widths) {
        double sum = snappedLeftInset() + snappedRightInset() + snapSizeX(add.prefWidth(-1));
        for (double width : widths) sum += width + GAP;
        return sum;
    }

    @Override protected double computePrefWidth(double height) {
        return together(tabs.stream().mapToDouble(Tab::wanted).toArray());
    }

    @Override protected double computeMinWidth(double height) {
        return together(tabs.stream().mapToDouble(tab -> Math.min(Tab.LEAST, tab.readable())).toArray());
    }

    @Override protected double computePrefHeight(double width) {
        double height = add.prefHeight(-1);
        for (Tab tab : tabs) height = Math.max(height, tab.prefHeight(-1));
        return snappedTopInset() + snapSizeY(height) + snappedBottomInset();
    }

    @Override protected void layoutChildren() {
        double top = snappedTopInset(), height = getHeight() - top - snappedBottomInset(), x = snappedLeftInset();
        double plus = snapSizeX(add.prefWidth(-1));
        double room = getWidth() - x - snappedRightInset() - plus - tabs.size() * GAP;
        double[] widths = widths(tabs.stream().mapToDouble(Tab::wanted).toArray(), tabs.stream().mapToDouble(Tab::readable).toArray(), room);
        for (int i = 0; i < widths.length; i++) {
            double width = snapSizeX(widths[i]);
            layoutInArea(tabs.get(i), x, top, width, height, 0, HPos.LEFT, VPos.CENTER);
            x += width + GAP;
        }
        layoutInArea(add, x, top, plus, height, 0, HPos.LEFT, VPos.CENTER);
    }

    /**
     * How wide each tab gets.
     *
     * @param wanted   the name and the cross
     * @param readable the whole name; for the tab in front with its cross
     * @param room     what all of them have together
     */
    static double[] widths(double[] wanted, double[] readable, double room) {
        double wants = Arrays.stream(wanted).sum(), reads = Arrays.stream(readable).sum();
        if (room >= wants) return wanted;
        double[] widths = new double[wanted.length];
        if (room >= reads) {
            // The crosses that do not show give their room, all in the same measure.
            double share = wants > reads ? (room - reads) / (wants - reads) : 0;
            for (int i = 0; i < widths.length; i++) widths[i] = Math.floor(readable[i] + share * (wanted[i] - readable[i]));
            return widths;
        }
        // One width nobody exceeds: what the short names do not need goes to the long ones.
        double[] sorted = readable.clone();
        Arrays.sort(sorted);
        double left = room, most = 0;
        for (int i = 0; i < sorted.length; i++) {
            most = left / (sorted.length - i);
            if (sorted[i] > most) break;
            left -= sorted[i];
        }
        for (int i = 0; i < widths.length; i++) widths[i] = Math.floor(Math.max(Math.min(Tab.LEAST, readable[i]), Math.min(readable[i], most)));
        return widths;
    }

    private void rebuild() {
        tabs.clear();
        for (FxPerspectives.Tab tab : perspectives.tabs()) tabs.add(tab(tab));
        getChildren().setAll(tabs);
        getChildren().add(add);
    }

    private Tab tab(FxPerspectives.Tab tab) {
        boolean active = tab.id().equals(perspectives.activeId());
        Button close = null;
        if (perspectives.tabs().size() > 1) {
            close = new Button();
            close.setGraphic(Icons.of(Icons.CLOSE, 10));
            close.getStyleClass().addAll("icon-button", "tab-close");
            close.setFocusTraversable(false);
            close.setTooltip(new Tooltip("Perspektive schließen"));
            close.setOnAction(event -> perspectives.execute(new WorkspaceCommand.ClosePerspective(tab.id())));
        }
        Label name = new Label(tab.name());
        Confidential.mark(PerspectiveTemplates.all().stream().noneMatch(template -> template.name().equals(tab.name())), name);
        Tab box = new Tab(name, close, active);
        box.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY) return;
            if (event.getClickCount() == 2) rename(box, tab);
            else if (!active) perspectives.execute(new WorkspaceCommand.ActivatePerspective(tab.id()));
        });
        box.setOnContextMenuRequested(event -> contextMenu(tab, box).show(box, event.getScreenX(), event.getScreenY()));
        installDrag(box, tab);
        return box;
    }

    /** A name, and a cross that shows on the tab in front and, where it has room beside the name, on the one under the mouse. */
    private static final class Tab extends Region {
        /** Three letters and the dots. */
        static final double LEAST = 48;
        private static final double GAP = 4;
        private final Button close;
        private final boolean front;
        private Control name;

        /** @param close null for the last tab, which stays */
        Tab(Label name, Button close, boolean front) {
            this.name = name;
            this.close = close;
            this.front = front;
            getStyleClass().add("perspective-tab");
            if (front) getStyleClass().add("active");
            name.setMinWidth(0);
            getChildren().add(name);
            if (close == null) return;
            getChildren().add(close);
            hoverProperty().addListener((observable, was, under) -> requestLayout());
        }

        void rename(TextField field) {
            getChildren().set(0, field);
            name = field;
        }

        private double text() {
            return snappedLeftInset() + snapSizeX(name.prefWidth(-1)) + snappedRightInset();
        }

        private double cross() {
            return close == null ? 0 : GAP + snapSizeX(close.prefWidth(-1));
        }

        double wanted() {
            return text() + cross();
        }

        double readable() {
            return front ? wanted() : text();
        }

        @Override protected double computePrefWidth(double height) {
            return wanted();
        }

        @Override protected double computePrefHeight(double width) {
            return snappedTopInset() + snapSizeY(Math.max(name.prefHeight(-1), close == null ? 0 : close.prefHeight(-1))) + snappedBottomInset();
        }

        @Override protected void layoutChildren() {
            double x = snappedLeftInset(), y = snappedTopInset(), height = getHeight() - y - snappedBottomInset();
            double room = getWidth() - x - snappedRightInset();
            if (close != null) {
                double width = snapSizeX(close.prefWidth(-1));
                close.setVisible(front || isHover() && getWidth() >= wanted());
                layoutInArea(close, x + room - width, y, width, height, 0, HPos.LEFT, VPos.CENTER);
                if (close.isVisible()) room -= width + GAP;
            }
            layoutInArea(name, x, y, Math.max(0, room), height, 0, HPos.LEFT, VPos.CENTER);
        }
    }

    private void rename(Tab box, FxPerspectives.Tab tab) {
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
        box.rename(field);
        field.requestFocus();
        field.selectAll();
    }

    private ContextMenu contextMenu(FxPerspectives.Tab tab, Tab box) {
        MenuItem rename = new MenuItem("Umbenennen");
        rename.setOnAction(event -> rename(box, tab));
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

    private void installDrag(Tab box, FxPerspectives.Tab tab) {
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
