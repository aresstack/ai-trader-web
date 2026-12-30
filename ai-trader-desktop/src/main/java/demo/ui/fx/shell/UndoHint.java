package demo.ui.fx.shell;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.workspace.UndoHistory;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.shortcut.FxShortcuts;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.util.Duration;

/**
 * The small bar at the lower edge after something was closed or deleted: what it was, and the way back. It
 * leaves by itself, but not while the mouse rests on it.
 */
public final class UndoHint extends HBox implements AutoCloseable {
    private static final Duration STAYS = Duration.seconds(8);

    private final FxPerspectives perspectives;
    private final Label text = new Label();
    private final Button back = new Button("Rückgängig");
    private final PauseTransition leaving = new PauseTransition(STAYS);
    private final FadeTransition fade = new FadeTransition(Duration.millis(160), this);
    private final Subscription steps;

    UndoHint(FxPerspectives perspectives) {
        this.perspectives = perspectives;
        getStyleClass().add("undo-hint");
        setId("undo-hint");
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        text.setMaxWidth(460);
        back.getStyleClass().add("link-button");
        back.setMinWidth(Region.USE_PREF_SIZE);
        back.setFocusTraversable(false);
        back.setOnAction(event -> perspectives.execute(new WorkspaceCommand.Undo()));
        IconButton close = new IconButton(Icons.CLOSE, "Ausblenden");
        close.setOnAction(event -> hide());
        getChildren().addAll(text, back, close);
        setVisible(false);
        setManaged(false);
        leaving.setOnFinished(event -> hide());
        hoverProperty().addListener((observable, was, over) -> {
            if (!isVisible()) return;
            if (over) leaving.stop();
            else leaving.playFromStart();
        });
        steps = perspectives.history().observe(change -> Platform.runLater(() -> {
            if (change.undone()) hide();
            else show(change.step());
        }));
    }

    private void show(UndoHistory.Step step) {
        text.setText(step.what());
        fade.stop();
        if (!isVisible()) {
            setManaged(true);
            setVisible(true);
            setOpacity(0);
            fade.setOnFinished(null);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.playFromStart();
        } else {
            setOpacity(1);
        }
        toFront();
        if (!isHover()) leaving.playFromStart();
    }

    private void hide() {
        leaving.stop();
        if (!isVisible()) return;
        fade.stop();
        fade.setFromValue(getOpacity());
        fade.setToValue(0);
        fade.setOnFinished(event -> {
            setVisible(false);
            setManaged(false);
        });
        fade.playFromStart();
    }

    /**
     * Connects the key. A field with the keyboard takes Ctrl+Z for its own text, as everywhere; one in which
     * nothing was typed has nothing to take back, and then the closing the bar tells of is meant.
     */
    public void connect(Scene scene, FxShortcuts shortcuts) {
        shortcuts.on(DeskShortcuts.UNDO, () -> perspectives.execute(new WorkspaceCommand.Undo()));
        back.setTooltip(shortcuts.tooltip(DeskShortcuts.UNDO, "Macht es rückgängig"));
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (!isVisible() || !(scene.getFocusOwner() instanceof TextInputControl field) || field.isUndoable()) return;
            if (!shortcuts.matches(DeskShortcuts.UNDO, event)) return;
            shortcuts.run(DeskShortcuts.UNDO);
            event.consume();
        });
    }

    @Override public void close() {
        steps.close();
        leaving.stop();
        fade.stop();
    }
}
