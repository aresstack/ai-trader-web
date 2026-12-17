package demo.ui.fx.tool;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;

/**
 * Assistant tool window. Until a model provider is configured it shows an empty transcript
 * and a disabled composer whose tooltip names the reason; no explanatory prose.
 */
public final class AssistantTool implements AutoCloseable {
    private final BorderPane root = new BorderPane();

    public AssistantTool(FxWorkspace workspace) {
        Label empty = new Label("Kein Modell konfiguriert");
        empty.getStyleClass().add("placeholder");
        root.setCenter(new StackPane(empty));
        TextField input = new TextField();
        input.setPromptText("Nachricht …");
        input.setDisable(true);
        input.setTooltip(new Tooltip("Modellanbieter (Ollama, OpenRouter) in den Einstellungen hinterlegen"));
        HBox.setHgrow(input, Priority.ALWAYS);
        Button send = new Button();
        send.setGraphic(Icons.of(Icons.SEND, 14));
        send.getStyleClass().add("icon-button");
        send.setDisable(true);
        HBox composer = new HBox(input, send);
        composer.getStyleClass().add("chat-composer");
        composer.setAlignment(Pos.CENTER_LEFT);
        BorderPane.setMargin(composer, new Insets(6, 8, 8, 8));
        root.setBottom(composer);
    }

    public Node node() {
        return root;
    }

    @Override public void close() {
    }
}
