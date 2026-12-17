package demo.ui.fx.assistant;

import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Right-hand assistant column. Until the model integration lands it shows the planned
 * providers and the workspace context the assistant will receive; nothing is sent anywhere.
 */
public final class AssistantPane extends BorderPane implements AutoCloseable {
    private final Label context = new Label();

    public AssistantPane(FxWorkspace workspace) {
        getStyleClass().add("assistant");
        Label intro = new Label("Der KI-Assistent wird über Ollama (lokal), OpenRouter oder einen "
                + "OpenAI-kompatiblen Endpunkt angebunden und bedient den Workspace über dieselben Commands "
                + "wie die Oberfläche.");
        intro.setWrapText(true);
        intro.getStyleClass().add("muted");
        Label contextTitle = new Label("Kontext für den Assistenten");
        contextTitle.getStyleClass().add("heading");
        context.setWrapText(true);
        context.getStyleClass().add("caption");
        VBox body = new VBox(8, intro, contextTitle, context);
        body.getStyleClass().add("assistant-placeholder");
        body.setPadding(new Insets(12));
        setCenter(body);
        TextField input = new TextField();
        input.setPromptText("Noch nicht verfügbar");
        input.setDisable(true);
        Button send = new Button("Senden");
        send.setDisable(true);
        HBox composer = new HBox(6, input, send);
        composer.getStyleClass().add("assistant-input");
        HBox.setHgrow(input, Priority.ALWAYS);
        setBottom(composer);
        workspace.stateProperty().addListener((observable, oldValue, state) -> describe(state));
        describe(workspace.state());
    }

    private void describe(com.aresstack.aitrader.application.workspace.WorkspaceState state) {
        StringBuilder text = new StringBuilder("Workspace: ").append(state.name());
        state.selection(com.aresstack.aitrader.application.workspace.WorkspaceState.DEFAULT_GROUP).ifPresent(selection ->
                text.append("\nAuswahl A: ").append(selection.instrument().name())
                        .append(selection.listing() == null ? "" : " · " + selection.listing().venue()));
        text.append("\nPanels: ").append(state.panels().size())
                .append("\nExplorer: ").append(state.explorerMode().label())
                .append("\nVerbindung: ").append(state.connection());
        context.setText(text.toString());
    }

    @Override public void close() {
    }
}
