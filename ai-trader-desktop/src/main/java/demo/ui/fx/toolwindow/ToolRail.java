package demo.ui.fx.toolwindow;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * Vertical strip of tool buttons at a window edge with a top and a bottom section.
 *
 * <p>Buttons toggle their tool window and can be dragged within a section, between sections
 * and across to the other rail; the drop target highlights and shows an insertion marker.
 */
public final class ToolRail extends VBox {
    public static final String DRAG_FORMAT_PREFIX = "aitrader/tool-window:";
    private static final double ICON = 18;

    private final ToolWindowModel model;
    private final ToolPlacement.Side side;
    private final VBox top;
    private final VBox bottom;
    private final Region marker = new Region();
    private final ExternalDrop externalDrop;

    /** Receives drops of panels that are not tool windows yet, e.g. a minimized central window. */
    @FunctionalInterface
    public interface ExternalDrop {
        void drop(String panelId, ToolPlacement placement, int index);
    }

    public ToolRail(ToolWindowModel model, ToolPlacement.Side side) {
        this(model, side, null);
    }

    public ToolRail(ToolWindowModel model, ToolPlacement.Side side, ExternalDrop externalDrop) {
        this.model = model;
        this.externalDrop = externalDrop;
        this.side = side;
        // Sections need the side, so build them after the field assignment.
        top = section(ToolPlacement.Section.TOP);
        bottom = section(ToolPlacement.Section.BOTTOM);
        getStyleClass().addAll("tool-rail", side == ToolPlacement.Side.LEFT ? "left" : "right");
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        getChildren().addAll(top, spacer, bottom);
        marker.getStyleClass().add("drop-marker");
        marker.setMinHeight(2);
        marker.setPrefHeight(2);
        marker.setManaged(false);
        marker.setVisible(false);
        rebuild();
        model.onChange(ignored -> rebuild());
        model.onRename(ignored -> rebuild());
    }

    private VBox section(ToolPlacement.Section section) {
        VBox box = new VBox(4);
        box.getStyleClass().add("rail-section");
        box.setAlignment(Pos.TOP_CENTER);
        box.getProperties().put(ToolPlacement.class, ToolPlacement.of(side, section));
        box.setMinHeight(44);
        box.setFillWidth(true);
        ToolPlacement placement = ToolPlacement.of(side, section);
        box.setOnDragOver(event -> {
            if (dragged(event) != null) {
                event.acceptTransferModes(TransferMode.MOVE);
                if (!box.getStyleClass().contains("drop-target")) box.getStyleClass().add("drop-target");
                showMarker(box, event.getY());
            }
            event.consume();
        });
        box.setOnDragExited(event -> {
            box.getStyleClass().remove("drop-target");
            hideMarker(box);
        });
        box.setOnDragDropped(event -> {
            String toolId = dragged(event);
            if (toolId != null) {
                int index = insertIndex(box, event.getY());
                if (model.tool(toolId).isPresent()) model.move(toolId, placement, index);
                else if (externalDrop != null) externalDrop.drop(toolId, placement, index);
                event.setDropCompleted(true);
            }
            box.getStyleClass().remove("drop-target");
            hideMarker(box);
            event.consume();
        });
        return box;
    }

    private void rebuild() {
        fill(top, ToolPlacement.of(side, ToolPlacement.Section.TOP));
        fill(bottom, ToolPlacement.of(side, ToolPlacement.Section.BOTTOM));
    }

    private void fill(VBox box, ToolPlacement placement) {
        box.getChildren().clear();
        List<String> ids = model.order(placement);
        for (String id : ids) model.tool(id).ifPresent(tool -> box.getChildren().add(button(tool)));
    }

    private ToggleButton button(ToolWindow tool) {
        ToggleButton button = new ToggleButton();
        button.getStyleClass().add("tool-button");
        button.setGraphic(Icons.of(tool.icon(), ICON));
        button.setTooltip(new Tooltip(tool.title()));
        button.setFocusTraversable(false);
        button.setSelected(model.isOpen(tool.id()));
        button.setOnAction(event -> model.toggle(tool.id()));
        button.setOnDragDetected(event -> {
            Dragboard dragboard = button.startDragAndDrop(TransferMode.MOVE);
            ClipboardContent content = new ClipboardContent();
            content.putString(DRAG_FORMAT_PREFIX + tool.id());
            dragboard.setContent(content);
            dragboard.setDragView(button.snapshot(null, null));
            event.consume();
        });
        return button;
    }

    /** Rail section under a scene point, used by drags that are no drag-and-drop gesture. */
    public java.util.Optional<ToolPlacement> placementAt(double sceneX, double sceneY) {
        for (VBox box : List.of(top, bottom)) {
            if (box.localToScene(box.getBoundsInLocal()).contains(sceneX, sceneY)) {
                return java.util.Optional.of((ToolPlacement) box.getProperties().get(ToolPlacement.class));
            }
        }
        return java.util.Optional.empty();
    }

    /** Mark one section as the drop target, or none. */
    public void highlight(ToolPlacement placement) {
        for (VBox box : List.of(top, bottom)) {
            boolean on = placement != null && placement == box.getProperties().get(ToolPlacement.class);
            if (on && !box.getStyleClass().contains("drop-target")) box.getStyleClass().add("drop-target");
            if (!on) box.getStyleClass().remove("drop-target");
        }
    }

    /** Tool id carried by a rail drag, or null when the drag is something else. */
    public static String dragged(DragEvent event) {
        Dragboard dragboard = event.getDragboard();
        if (!dragboard.hasString() || !dragboard.getString().startsWith(DRAG_FORMAT_PREFIX)) return null;
        return dragboard.getString().substring(DRAG_FORMAT_PREFIX.length());
    }

    /** Insert before the first button whose vertical middle lies below the pointer. */
    private static int insertIndex(VBox box, double y) {
        int index = 0;
        for (Node child : box.getChildren()) {
            if (child instanceof Region && child.getStyleClass().contains("drop-marker")) continue;
            double middle = child.getLayoutY() + child.getLayoutBounds().getHeight() / 2;
            if (y > middle) index++;
        }
        return index;
    }

    private void showMarker(VBox box, double y) {
        if (marker.getParent() != box) {
            if (marker.getParent() instanceof VBox previous) previous.getChildren().remove(marker);
            box.getChildren().add(marker);
        }
        int index = insertIndex(box, y);
        double position = 0;
        int seen = 0;
        for (Node child : box.getChildren()) {
            if (child == marker) continue;
            if (seen == index) {
                position = child.getLayoutY() - 3;
                break;
            }
            position = child.getLayoutY() + child.getLayoutBounds().getHeight() + 1;
            seen++;
        }
        marker.resizeRelocate(4, position, box.getWidth() - 8, 2);
        marker.setVisible(true);
    }

    private void hideMarker(VBox box) {
        marker.setVisible(false);
        box.getChildren().remove(marker);
    }
}
