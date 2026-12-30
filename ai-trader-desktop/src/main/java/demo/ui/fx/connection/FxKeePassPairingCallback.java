package demo.ui.fx.connection;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.util.concurrent.CompletableFuture;

public final class FxKeePassPairingCallback implements com.aresstack.enterpriseai.proasteion.platform.security.keepassrpc.KeePassPairingCallback {
    private final Window owner;

    public FxKeePassPairingCallback(Window owner) {
        this.owner = owner;
    }

    @Override public char[] requestPairingPassword(String clientDisplayName) {
        if (Platform.isFxApplicationThread()) return prompt();
        CompletableFuture<char[]> answer = new CompletableFuture<>();
        Platform.runLater(() -> {
            try { answer.complete(prompt()); }
            catch (RuntimeException failure) { answer.complete(null); }
        });
        try { return answer.get(); }
        catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (java.util.concurrent.ExecutionException failure) { return null; }
    }

    private char[] prompt() {
        Dialog<char[]> dialog = new Dialog<>();
        dialog.initOwner(Window.getWindows().stream().filter(Window::isFocused).findFirst().orElse(owner));
        demo.ui.fx.ui.Dialogs.decorate(dialog);
        dialog.setTitle("AiTrader mit KeePass koppeln");
        // The code is used up with this one entry, so whoever copies it from the other window may see what they type.
        TextField field = new TextField();
        field.setPromptText("Einmalcode aus KeePass");
        dialog.getDialogPane().setContent(new VBox(10,
                new Label("Gib den von KeePass angezeigten Kopplungscode ein."), field));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setResultConverter(button -> button == ButtonType.OK && !field.getText().isBlank()
                ? field.getText().toCharArray() : null);
        char[] result = dialog.showAndWait().orElse(null);
        field.clear();
        return result;
    }
}
