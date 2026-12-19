package demo.ui.fx.dnd;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Label;
import javafx.scene.image.WritableImage;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.paint.Color;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The one drag-and-drop mechanism for instruments, shared by every source (watchlists, searches,
 * index members, depot positions, derivative finders) and every instrument-bound panel.
 *
 * <p>The dragboard carries a token and the instrument as plain text; the instrument object itself
 * stays in this JVM, so the drop sees exactly the master data the source had. A drop never selects
 * anything itself: the target turns it into {@link WorkspaceCommand.AssignInstrument}, so the
 * assistant and MCP reach the same behaviour through the same command.
 */
public final class InstrumentDrag {
    /** Custom format; other applications see the instrument name as plain text. */
    public static final DataFormat FORMAT = new DataFormat("application/x-aitrader-instrument");
    public static final String DROP_TARGET = "instrument-drop-target";

    private static InstrumentTransfer current;
    private static String token;

    private InstrumentDrag() {
    }

    /**
     * Make a node a drag source. The supplier is asked when a drag starts, e.g. for the selected
     * table row; an empty answer starts no drag, so group rows or empty cells stay inert.
     */
    public static void source(Node node, Supplier<Optional<InstrumentTransfer>> payload) {
        node.addEventHandler(MouseEvent.DRAG_DETECTED, event -> {
            if (event.getButton() != MouseButton.PRIMARY) return;
            Optional<InstrumentTransfer> transfer = payload.get();
            if (transfer.isEmpty()) return;
            start(node, transfer.get());
            event.consume();
        });
    }

    /** Start a drag of one instrument from a node, e.g. in a test or a custom gesture. */
    public static Dragboard start(Node node, InstrumentTransfer transfer) {
        Dragboard dragboard = node.startDragAndDrop(TransferMode.COPY);
        dragboard.setContent(content(transfer));
        WritableImage view = chip(transfer.label());
        if (view != null) dragboard.setDragView(view, -8, -8);
        return dragboard;
    }

    /** Dragboard content for a transfer; also used where a drag is simulated. */
    public static synchronized ClipboardContent content(InstrumentTransfer transfer) {
        current = transfer;
        token = UUID.randomUUID().toString();
        ClipboardContent content = new ClipboardContent();
        content.put(FORMAT, token);
        content.putString(transfer.label());
        return content;
    }

    /** The instrument of a drag that started in this application, if any. */
    public static Optional<InstrumentTransfer> dragged(DragEvent event) {
        Dragboard dragboard = event.getDragboard();
        if (dragboard == null || !dragboard.hasContent(FORMAT)) return Optional.empty();
        return resolve(dragboard.getContent(FORMAT));
    }

    /** The transfer behind dragboard content of this application; empty for foreign or stale content. */
    public static synchronized Optional<InstrumentTransfer> resolve(Object content) {
        return token != null && token.equals(content) ? Optional.ofNullable(current) : Optional.empty();
    }

    /**
     * Make a node a drop target for instruments. While an instrument hovers it, the node carries
     * the {@link #DROP_TARGET} style class; other drags (tool buttons, tabs) pass through untouched.
     */
    public static void target(Node node, Consumer<InstrumentTransfer> onDrop) {
        node.addEventHandler(DragEvent.DRAG_OVER, event -> {
            if (dragged(event).isEmpty()) return;
            event.acceptTransferModes(TransferMode.COPY);
            if (!node.getStyleClass().contains(DROP_TARGET)) node.getStyleClass().add(DROP_TARGET);
            event.consume();
        });
        node.addEventHandler(DragEvent.DRAG_EXITED, event -> node.getStyleClass().remove(DROP_TARGET));
        node.addEventHandler(DragEvent.DRAG_DROPPED, event -> {
            Optional<InstrumentTransfer> transfer = dragged(event);
            node.getStyleClass().remove(DROP_TARGET);
            if (transfer.isEmpty()) return;
            onDrop.accept(transfer.get());
            event.setDropCompleted(true);
            event.consume();
        });
    }

    /** A small name chip under the cursor, like the instrument being carried. */
    private static WritableImage chip(String text) {
        try {
            Label label = new Label(text);
            label.setStyle("-fx-background-color: #34507a; -fx-text-fill: white; -fx-padding: 4 10 4 10;"
                    + " -fx-background-radius: 4; -fx-border-color: #528bdb; -fx-border-radius: 4; -fx-font-weight: bold;");
            new Scene(new Group(label), Color.TRANSPARENT);
            SnapshotParameters parameters = new SnapshotParameters();
            parameters.setFill(Color.TRANSPARENT);
            return label.snapshot(parameters, null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
