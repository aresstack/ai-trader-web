package demo.ui.fx.research.lab;

import demo.ui.fx.ui.Dialogs;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.image.Image;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.FileChooser;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Results leave the window only when the user copies or saves them. */
final class LabFiles {
    private LabFiles() {
    }

    static void copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    static void copy(byte[] png) {
        ClipboardContent content = new ClipboardContent();
        content.putImage(new Image(new ByteArrayInputStream(png)));
        Clipboard.getSystemClipboard().setContent(content);
    }

    /** With the mark at the beginning by which Excel recognises the letters. */
    static void saveTable(Node owner, String title, String text) {
        save(owner, title.isEmpty() ? "Tabelle" : title, "csv", ("\uFEFF" + text).getBytes(StandardCharsets.UTF_8));
    }

    static void savePicture(Node owner, String title, byte[] png) {
        save(owner, title.isEmpty() ? "Diagramm" : title, "png", png);
    }

    private static void save(Node owner, String title, String type, byte[] content) {
        FileChooser chooser = new FileChooser();
        chooser.setInitialFileName(title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ").strip() + "." + type);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(type.toUpperCase(java.util.Locale.ROOT), "*." + type));
        File chosen = chooser.showSaveDialog(owner.getScene() == null ? null : owner.getScene().getWindow());
        if (chosen == null) return;
        try {
            Files.write(chosen.toPath(), content);
        } catch (IOException failure) {
            Alert alert = new Alert(Alert.AlertType.WARNING, "Die Datei ließ sich nicht speichern: " + failure.getMessage());
            alert.setTitle("Speichern");
            alert.setHeaderText(null);
            Dialogs.decorate(alert);
            alert.show();
        }
    }
}
