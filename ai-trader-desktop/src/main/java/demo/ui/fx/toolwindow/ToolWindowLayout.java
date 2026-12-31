package demo.ui.fx.toolwindow;

import demo.ui.fx.ui.PanelHeader;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.HashMap;
import java.util.Map;

/**
 * IntelliJ-style frame: left rail | left column | centre | right column | right rail.
 *
 * <p>Generic: knows nothing about the hosted tools. Content nodes are created once per tool
 * and reparented when the tool moves, so subscriptions and inputs survive a move. Column widths
 * and the split between top and bottom are remembered per side; the centre keeps a minimum width.
 *
 * <p>Sizes are taken over from the screen only when the user lets go of a divider. The split
 * panes also move their dividers on their own while they are laid out; those positions say
 * nothing about what the user wants and must never reach the model.
 */
public final class ToolWindowLayout extends BorderPane {
    public static final double MIN_TOOL_WIDTH = 200;
    public static final double MIN_TOOL_HEIGHT = 80;
    public static final double MIN_CENTER_WIDTH = 480;

    private final ToolWindowModel model;
    private final ToolRail leftRail;
    private final ToolRail rightRail;
    private final SplitPane split = new SplitPane();
    private final StackPane center = new StackPane();
    private final Map<String, Node> contents = new HashMap<>();
    private final Map<ToolPlacement.Side, SplitPane> columns = new HashMap<>();
    private final java.util.function.Consumer<String> onFloat;
    private final Turns turns;
    private java.util.function.Consumer<String> onWorkedIn = id -> { };
    private ToolRail.ExternalDrop externalDrop;

    /** Decides when the content of a tool is built whose window was just opened and stands at its place already. */
    public interface Turns {
        void build(String toolId, Runnable build);
    }

    public ToolWindowLayout(ToolWindowModel model, Node centerContent) {
        this(model, centerContent, null, (id, build) -> build.run());
    }

    /** @param onFloat takes the tool a button in its title bar hands over to the central area; null for no such button */
    public ToolWindowLayout(ToolWindowModel model, Node centerContent, java.util.function.Consumer<String> onFloat, Turns turns) {
        this.model = model;
        this.onFloat = onFloat;
        this.turns = turns;
        ToolRail.ExternalDrop forward = (id, placement, index) -> {
            if (externalDrop != null) externalDrop.drop(id, placement, index);
        };
        leftRail = new ToolRail(model, ToolPlacement.Side.LEFT, forward);
        rightRail = new ToolRail(model, ToolPlacement.Side.RIGHT, forward);
        getStyleClass().add("tool-layout");
        center.getStyleClass().add("center-area");
        center.setMinWidth(MIN_CENTER_WIDTH);
        if (centerContent != null) setCenterContent(centerContent);
        split.getStyleClass().add("tool-split");
        setLeft(leftRail);
        setRight(rightRail);
        setCenter(split);
        model.onChange(ignored -> rebuild());
        rebuild();
        // The split pane learns its width only after a layout pass; place the dividers then.
        split.widthProperty().addListener((observable, oldValue, value) -> positionDividers());
        addEventFilter(javafx.scene.input.MouseEvent.MOUSE_RELEASED, event -> {
            if (event.getTarget() instanceof Node target) dividerOwner(target).ifPresent(this::rememberSizes);
        });
    }

    public ToolWindowModel model() {
        return model;
    }

    /** Called with the tool's id when the user presses the mouse anywhere in its window, title bar included. */
    public void setOnWorkedIn(java.util.function.Consumer<String> handler) {
        onWorkedIn = handler == null ? id -> { } : handler;
    }

    /** Docking of panels the tool model does not know, e.g. central windows. */
    public void setOnExternalDrop(ToolRail.ExternalDrop handler) {
        externalDrop = handler;
    }

    /**
     * The slot under a scene point: a rail section or an open tool window. Lets a window that
     * is dragged by its title bar find its docking target.
     */
    public java.util.Optional<ToolPlacement> placementAt(double sceneX, double sceneY) {
        java.util.Optional<ToolPlacement> rail = leftRail.placementAt(sceneX, sceneY)
                .or(() -> rightRail.placementAt(sceneX, sceneY));
        return rail.or(() -> window(sceneX, sceneY).flatMap(window -> model.placement(window.tool().id())));
    }

    /** The open tool window under a point of the screen, by its id. */
    public java.util.Optional<String> windowAt(double screenX, double screenY) {
        javafx.geometry.Point2D scene = getScene() == null ? null : localToScene(screenToLocal(screenX, screenY));
        return scene == null ? java.util.Optional.empty() : window(scene.getX(), scene.getY()).map(window -> window.tool().id());
    }

    private java.util.Optional<ToolWindowPane> window(double sceneX, double sceneY) {
        return windows().stream().filter(window -> window.isVisible() && window.localToScene(window.getBoundsInLocal()).contains(sceneX, sceneY)).findFirst();
    }

    /** The title bar of an open tool window; empty while it is hidden. */
    public java.util.Optional<PanelHeader> bar(String toolId) {
        return windows().stream().filter(window -> window.tool().id().equals(toolId)).map(ToolWindowPane::bar).findFirst();
    }

    /** The tool windows that are open. */
    private java.util.List<ToolWindowPane> windows() {
        return split.lookupAll(".tool-window").stream().filter(ToolWindowPane.class::isInstance).map(ToolWindowPane.class::cast).toList();
    }

    /** Highlight the rail section and open tool window of a slot, or clear all highlights. */
    public void highlight(ToolPlacement placement) {
        leftRail.highlight(placement != null && placement.side() == ToolPlacement.Side.LEFT ? placement : null);
        rightRail.highlight(placement != null && placement.side() == ToolPlacement.Side.RIGHT ? placement : null);
        for (ToolWindowPane window : windows()) {
            boolean on = placement != null && model.placement(window.tool().id()).orElse(null) == placement;
            if (on && !window.getStyleClass().contains("drop-target")) window.getStyleClass().add("drop-target");
            if (!on) window.getStyleClass().remove("drop-target");
        }
    }

    /** An open tool window takes rail and status-bar drags like its rail section does. */
    private void acceptDrops(ToolWindowPane window, ToolPlacement placement) {
        window.setOnDragOver(event -> {
            String id = ToolRail.dragged(event);
            if (id != null && !id.equals(window.tool().id())) {
                event.acceptTransferModes(javafx.scene.input.TransferMode.MOVE);
                highlight(placement);
            }
            event.consume();
        });
        window.setOnDragExited(event -> highlight(null));
        window.setOnDragDropped(event -> {
            String id = ToolRail.dragged(event);
            if (id != null && !id.equals(window.tool().id())) {
                if (model.tool(id).isPresent()) model.move(id, placement, Integer.MAX_VALUE);
                else if (externalDrop != null) externalDrop.drop(id, placement, Integer.MAX_VALUE);
                event.setDropCompleted(true);
            }
            highlight(null);
            event.consume();
        });
    }

    public void setCenterContent(Node node) {
        // Clip so an over-wide centre never paints over the tool columns.
        javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle();
        clip.widthProperty().bind(center.widthProperty());
        clip.heightProperty().bind(center.heightProperty());
        center.setClip(clip);
        center.getChildren().setAll(node);
    }

    /** Content node of a tool, created on first use and kept for the lifetime of the layout. */
    public Node content(String toolId) {
        return contents.computeIfAbsent(toolId, id -> model.tool(id).orElseThrow().content().get());
    }

    private void rebuild() {
        // Content of tools that left the frame is released so its new container can take it.
        for (String id : java.util.List.copyOf(contents.keySet())) {
            if (model.tool(id).isEmpty()) contents.remove(id);
        }
        for (Node item : split.getItems()) {
            for (Node pane : item.lookupAll(".tool-window")) {
                if (pane instanceof ToolWindowPane window && model.tool(window.tool().id()).isEmpty()) window.release();
            }
        }
        split.getItems().clear();
        columns.clear();
        column(ToolPlacement.Side.LEFT).ifPresent(column -> split.getItems().add(column));
        split.getItems().add(center);
        column(ToolPlacement.Side.RIGHT).ifPresent(column -> split.getItems().add(column));
        for (Node item : split.getItems()) SplitPane.setResizableWithParent(item, item == center);
        positionDividers();
        javafx.application.Platform.runLater(this::positionDividers);
    }

    private java.util.Optional<Node> column(ToolPlacement.Side side) {
        ToolWindowPane top = pane(ToolPlacement.of(side, ToolPlacement.Section.TOP));
        ToolWindowPane bottom = pane(ToolPlacement.of(side, ToolPlacement.Section.BOTTOM));
        if (top == null && bottom == null) return java.util.Optional.empty();
        Region column;
        if (top != null && bottom != null) {
            SplitPane stack = new SplitPane(top, bottom);
            stack.setOrientation(Orientation.VERTICAL);
            stack.getStyleClass().add("tool-column");
            stack.setDividerPositions(model.topShare(side));
            columns.put(side, stack);
            column = stack;
        } else {
            column = top != null ? top : bottom;
        }
        column.setMinWidth(MIN_TOOL_WIDTH);
        column.setPrefWidth(columnWidth(side, split.getWidth() > 0 ? split.getWidth() : 1400));
        column.getStyleClass().add(side == ToolPlacement.Side.LEFT ? "left-column" : "right-column");
        return java.util.Optional.of(column);
    }

    private ToolWindowPane pane(ToolPlacement placement) {
        return model.open(placement).flatMap(model::tool)
                .map(tool -> {
                    ToolWindowPane window = new ToolWindowPane(tool, () -> model.hide(tool.id()),
                            onFloat == null ? null : () -> onFloat.accept(tool.id()));
                    if (contents.containsKey(tool.id())) window.fill(content(tool.id()));
                    else turns.build(tool.id(), () -> {
                        // Hidden, closed or moved away before its turn came: nobody needs it here.
                        if (model.isOpen(tool.id())) window.fill(content(tool.id()));
                    });
                    acceptDrops(window, placement);
                    window.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> onWorkedIn.accept(tool.id()));
                    return window;
                })
                .orElse(null);
    }

    /** The split pane whose divider the node belongs to, if it is part of one of ours. */
    private java.util.Optional<SplitPane> dividerOwner(Node target) {
        for (Node node = target; node != null && node != this; node = node.getParent()) {
            if (node.getStyleClass().contains("split-pane-divider") && node.getParent() instanceof SplitPane owner
                    && (owner == split || columns.containsValue(owner))) {
                return java.util.Optional.of(owner);
            }
        }
        return java.util.Optional.empty();
    }

    /** The user let go of a divider of this split pane: what is on screen now is what they want. */
    private void rememberSizes(SplitPane dragged) {
        if (dragged == split) {
            // Read the dividers the way positionDividers() sets them, not the column's width: that
            // one is only right after the next layout pass.
            double total = split.getWidth();
            if (total <= 0 || split.getDividers().isEmpty()) return;
            double[] positions = split.getDividerPositions();
            if (split.getItems().get(0) != center) {
                model.resize(ToolPlacement.Side.LEFT, (double) Math.round(positions[0] * total), null);
            }
            if (split.getItems().get(split.getItems().size() - 1) != center) {
                model.resize(ToolPlacement.Side.RIGHT, (double) Math.round((1 - positions[positions.length - 1]) * total), null);
            }
            return;
        }
        columns.forEach((side, stack) -> {
            if (stack == dragged) model.resize(side, null, stack.getDividerPositions()[0]);
        });
    }

    /**
     * The width of a column in pixels: as the user dragged it, or its share of the window. A share keeps
     * within what a list or a form can be read in, so a wide screen gives its room to the middle.
     */
    private double columnWidth(ToolPlacement.Side side, double total) {
        double width = model.width(side);
        if (width > 1) return width;
        return side == ToolPlacement.Side.LEFT ? Math.clamp(width * total, 240, 340) : Math.clamp(width * total, 300, 390);
    }

    /** The window width the shares were last turned into pixels for. */
    private double sharedOut = -1;

    @Override protected void layoutChildren() {
        super.layoutChildren();
        if (split.getWidth() == sharedOut) return;
        sharedOut = split.getWidth();
        if (model.width(ToolPlacement.Side.LEFT) > 1 && model.width(ToolPlacement.Side.RIGHT) > 1) return;
        // In a new width the split pane first keeps its columns as wide as they were; the share comes after that.
        split.layout();
        positionDividers();
    }

    /** Translate remembered widths into divider positions once the width is known. */
    private void positionDividers() {
        double total = split.getWidth();
        if (total <= 0 || split.getDividers().isEmpty()) return;
        boolean left = split.getItems().get(0) != center;
        boolean right = split.getItems().get(split.getItems().size() - 1) != center;
        double available = total - MIN_CENTER_WIDTH;
        double leftWidth = left ? Math.min(columnWidth(ToolPlacement.Side.LEFT, total), available * 0.6) : 0;
        double rightWidth = right ? Math.min(columnWidth(ToolPlacement.Side.RIGHT, total), available - leftWidth) : 0;
        int index = 0;
        if (left) split.setDividerPosition(index++, leftWidth / total);
        if (right) split.setDividerPosition(index, 1 - rightWidth / total);
    }
}
