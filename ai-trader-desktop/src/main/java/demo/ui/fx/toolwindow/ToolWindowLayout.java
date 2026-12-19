package demo.ui.fx.toolwindow;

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
 * are remembered per side; the centre keeps a minimum width.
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
    private boolean applying;
    private java.util.function.Consumer<String> onFloat;
    private ToolRail.ExternalDrop externalDrop;

    public ToolWindowLayout(ToolWindowModel model, Node centerContent) {
        this.model = model;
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
    }

    public ToolWindowModel model() {
        return model;
    }

    /** Offer a header button that hands the tool over to the central area. */
    public void setOnFloat(java.util.function.Consumer<String> handler) {
        onFloat = handler;
        rebuild();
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
        if (rail.isPresent()) return rail;
        for (Node pane : split.lookupAll(".tool-window")) {
            if (pane instanceof ToolWindowPane window && window.isVisible()
                    && window.localToScene(window.getBoundsInLocal()).contains(sceneX, sceneY)) {
                java.util.Optional<ToolPlacement> placement = model.placement(window.tool().id());
                if (placement.isPresent()) return placement;
            }
        }
        return java.util.Optional.empty();
    }

    /** Highlight the rail section and open tool window of a slot, or clear all highlights. */
    public void highlight(ToolPlacement placement) {
        leftRail.highlight(placement != null && placement.side() == ToolPlacement.Side.LEFT ? placement : null);
        rightRail.highlight(placement != null && placement.side() == ToolPlacement.Side.RIGHT ? placement : null);
        for (Node pane : split.lookupAll(".tool-window")) {
            if (!(pane instanceof ToolWindowPane window)) continue;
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
        rememberWidths();
        // Content of tools that left the frame is released so its new container can take it.
        for (String id : java.util.List.copyOf(contents.keySet())) {
            if (model.tool(id).isEmpty()) contents.remove(id);
        }
        for (Node item : split.getItems()) {
            for (Node pane : item.lookupAll(".tool-window")) {
                if (pane instanceof ToolWindowPane window && model.tool(window.tool().id()).isEmpty()) window.release();
            }
        }
        applying = true;
        try {
            split.getItems().clear();
            columns.clear();
            column(ToolPlacement.Side.LEFT).ifPresent(column -> split.getItems().add(column));
            split.getItems().add(center);
            column(ToolPlacement.Side.RIGHT).ifPresent(column -> split.getItems().add(column));
            for (Node item : split.getItems()) SplitPane.setResizableWithParent(item, item == center);
        } finally {
            applying = false;
        }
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
            stack.getDividers().get(0).positionProperty().addListener((observable, oldValue, value) -> {
                if (!applying) model.setTopShare(side, value.doubleValue());
            });
            columns.put(side, stack);
            column = stack;
        } else {
            column = top != null ? top : bottom;
        }
        column.setMinWidth(MIN_TOOL_WIDTH);
        column.setPrefWidth(model.width(side));
        column.getStyleClass().add(side == ToolPlacement.Side.LEFT ? "left-column" : "right-column");
        return java.util.Optional.of(column);
    }

    private ToolWindowPane pane(ToolPlacement placement) {
        return model.open(placement).flatMap(model::tool)
                .map(tool -> {
                    ToolWindowPane window = new ToolWindowPane(tool, content(tool.id()), () -> model.hide(tool.id()),
                            onFloat == null ? null : () -> onFloat.accept(tool.id()));
                    acceptDrops(window, placement);
                    return window;
                })
                .orElse(null);
    }

    private void rememberWidths() {
        for (Node item : split.getItems()) {
            if (item.getStyleClass().contains("left-column") && item.getLayoutBounds().getWidth() > 0) {
                model.setWidth(ToolPlacement.Side.LEFT, item.getLayoutBounds().getWidth());
            }
            if (item.getStyleClass().contains("right-column") && item.getLayoutBounds().getWidth() > 0) {
                model.setWidth(ToolPlacement.Side.RIGHT, item.getLayoutBounds().getWidth());
            }
        }
    }

    /** Translate remembered pixel widths into divider positions once the width is known. */
    private void positionDividers() {
        double total = split.getWidth();
        if (total <= 0 || split.getDividers().isEmpty()) return;
        boolean left = split.getItems().get(0) != center;
        boolean right = split.getItems().get(split.getItems().size() - 1) != center;
        double available = total - MIN_CENTER_WIDTH;
        double leftWidth = left ? Math.min(model.width(ToolPlacement.Side.LEFT), available * 0.6) : 0;
        double rightWidth = right ? Math.min(model.width(ToolPlacement.Side.RIGHT), available - leftWidth) : 0;
        applying = true;
        try {
            int index = 0;
            if (left) split.setDividerPosition(index++, leftWidth / total);
            if (right) split.setDividerPosition(index, 1 - rightWidth / total);
        } finally {
            applying = false;
        }
    }
}
