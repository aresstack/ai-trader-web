package demo.ui.fx.export;

import com.aresstack.aitrader.application.export.CsvOptions;
import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.export.CsvWriter;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.GridPane;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/**
 * Ask for delimiter, header, decimal mark and scope, then a target file. The file is written
 * only after the user confirmed both dialogs; nothing leaves the computer.
 */
public final class CsvExportDialog {
    private static final Preferences PREFERENCES = Preferences.userNodeForPackage(CsvExportDialog.class);
    private static final String[] DELIMITER_LABELS = {"Semikolon (;)", "Komma (,)", "Tabulator"};
    private static final char[] DELIMITERS = {';', ',', '\t'};

    /** Choices from the options dialog. */
    public record Choice(CsvOptions options, boolean selectionOnly) {
    }

    private CsvExportDialog() {
    }

    /** Export a table; {@code selection} counts the selected rows (0 hides the scope choice). */
    public static void export(Window owner, String name, int selection, java.util.function.Function<Boolean, CsvTable> data) {
        ask(owner, name, selection).ifPresent(choice -> chooseFile(owner, name).ifPresent(path ->
                write(owner, path, data.apply(choice.selectionOnly()), choice.options())));
    }

    /** Export data without a selection scope, e.g. the visible candles of a chart. */
    public static void export(Window owner, String name, Supplier<CsvTable> data) {
        export(owner, name, 0, ignored -> data.get());
    }

    static Optional<Choice> ask(Window owner, String name, int selection) {
        Dialog<ButtonType> dialog = new Dialog<>();
        demo.ui.fx.ui.Dialogs.decorate(dialog);
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle("CSV-Export – " + name);
        ComboBox<String> delimiter = new ComboBox<>();
        delimiter.getItems().setAll(DELIMITER_LABELS);
        delimiter.getSelectionModel().select(Math.max(0, Math.min(2, PREFERENCES.getInt("delimiter", 0))));
        CheckBox header = new CheckBox("Kopfzeile mit Spaltennamen");
        header.setSelected(PREFERENCES.getBoolean("header", true));
        CheckBox decimalComma = new CheckBox("Dezimalkomma (deutsche Tabellenkalkulation)");
        decimalComma.setSelected(PREFERENCES.getBoolean("decimalComma", true));
        ToggleGroup scope = new ToggleGroup();
        RadioButton all = new RadioButton("Alle angezeigten Zeilen");
        all.setToggleGroup(scope);
        all.setSelected(true);
        RadioButton selected = new RadioButton("Nur Auswahl (" + selection + (selection == 1 ? " Zeile)" : " Zeilen)"));
        selected.setToggleGroup(scope);
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.addRow(0, new Label("Trennzeichen"), delimiter);
        grid.add(header, 1, 1);
        grid.add(decimalComma, 1, 2);
        if (selection > 0) {
            grid.add(new Label("Umfang"), 0, 3);
            grid.add(all, 1, 3);
            grid.add(selected, 1, 4);
        }
        Label hint = new Label("Es werden die sichtbaren Spalten exportiert.");
        hint.getStyleClass().add("caption");
        grid.add(hint, 0, 5, 2, 1);
        dialog.getDialogPane().setContent(grid);
        ButtonType next = new ButtonType("Speichern unter …", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(next, ButtonType.CANCEL);
        return dialog.showAndWait().filter(next::equals).map(ignored -> {
            int index = Math.max(0, delimiter.getSelectionModel().getSelectedIndex());
            PREFERENCES.putInt("delimiter", index);
            PREFERENCES.putBoolean("header", header.isSelected());
            PREFERENCES.putBoolean("decimalComma", decimalComma.isSelected());
            return new Choice(new CsvOptions(DELIMITERS[index], header.isSelected(), decimalComma.isSelected()),
                    selection > 0 && selected.isSelected());
        });
    }

    private static Optional<Path> chooseFile(Window owner, String name) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("CSV-Datei speichern");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV-Dateien (*.csv)", "*.csv"));
        chooser.setInitialFileName(fileName(name));
        String directory = PREFERENCES.get("directory", null);
        if (directory != null && Files.isDirectory(Path.of(directory))) chooser.setInitialDirectory(Path.of(directory).toFile());
        java.io.File file = chooser.showSaveDialog(owner);
        if (file == null) return Optional.empty();
        if (file.getParent() != null) PREFERENCES.put("directory", file.getParent());
        Path path = file.toPath();
        return Optional.of(path.getFileName().toString().contains(".") ? path : path.resolveSibling(path.getFileName() + ".csv"));
    }

    /** A file name from the table name and today's date, without characters that file systems reject. */
    static String fileName(String name) {
        String base = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\s]+", "_").replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
        return (base.isEmpty() ? "Export" : base) + "_" + LocalDate.now() + ".csv";
    }

    /** UTF-8 with byte order mark, so spreadsheet applications show umlauts and the euro sign correctly. */
    static void write(Path path, CsvTable table, CsvOptions options) throws IOException {
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write('\uFEFF');
            CsvWriter.write(table, options, writer);
        }
    }

    private static void write(Window owner, Path path, CsvTable table, CsvOptions options) {
        try {
            write(path, table, options);
        } catch (IOException | java.io.UncheckedIOException failure) {
            Alert alert = new Alert(Alert.AlertType.ERROR, "Die Datei konnte nicht geschrieben werden: " + failure.getMessage());
            demo.ui.fx.ui.Dialogs.decorate(alert);
            alert.setTitle("CSV-Export");
            alert.setHeaderText(null);
            alert.showAndWait();
        }
    }
}
