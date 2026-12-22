package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.SectorTable;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.Dialogs;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Import of a copied or exported table: paste the text or load a file, check what was understood,
 * then take it over. The data stays on this computer; nothing is fetched.
 */
final class TableImportDialog {
    private TableImportDialog() {
    }

    static Optional<SectorTable.Result> show(Window owner, MarketUniverse universe, Clock clock) {
        Dialog<SectorTable.Result> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Tabelle importieren · " + universe.label());
        Dialogs.decorate(dialog);

        Label help = new Label("Tabelle mit Kopfzeile einfügen (kopiert aus dem Browser oder als CSV-Datei). Erkannt werden die Spalten "
                + "Ticker, Company/Name, Sector, Industry, Market Cap, Change, Perf Week, Perf Month, ISIN, auch mit deutschen Namen. "
                + "Eine Tabelle ohne Ticker-Spalte wird als Liste von Sektoren oder Branchen gelesen. Mehrere Importe ergänzen sich.");
        help.setWrapText(true);
        help.setMaxWidth(620);
        TextArea text = new TextArea();
        text.setId("import-text");
        text.setPromptText("Ticker\tCompany\tSector\tIndustry\tMarket Cap\tChange …");
        text.setPrefSize(620, 240);
        Button file = new Button("Datei laden …");
        file.setOnAction(event -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Tabelle laden");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Tabellen (CSV, TSV, TXT)", "*.csv", "*.tsv", "*.txt"));
            File chosen = chooser.showOpenDialog(dialog.getDialogPane().getScene().getWindow());
            if (chosen == null) return;
            try {
                text.setText(Files.readString(chosen.toPath(), StandardCharsets.UTF_8));
            } catch (IOException failure) {
                text.setText("");
                text.setPromptText("Datei nicht lesbar: " + failure.getMessage());
            }
        });
        DatePicker session = new DatePicker(lastSession(LocalDate.now(clock)));
        session.setId("import-session");
        session.setPrefWidth(130);
        CompactComboBox<GroupLevel> level = new CompactComboBox<>(GroupLevel::plural);
        level.getItems().setAll(GroupLevel.INDUSTRY, GroupLevel.SECTOR);
        level.setValue(GroupLevel.INDUSTRY);
        TextField scope = new TextField();
        scope.setPromptText("z. B. US-Gesamtmarkt");
        scope.setPrefWidth(160);
        HBox options = new HBox(8, file, new Label("Handelstag der Renditen:"), session, new Label("Gruppentabelle enthält:"), level,
                new Label("Umfang:"), scope);
        options.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        Label preview = new Label("Noch nichts eingefügt.");
        preview.setId("import-preview");
        preview.setWrapText(true);
        preview.setMaxWidth(620);
        VBox box = new VBox(8, help, text, options, preview);
        box.setPadding(new Insets(10));
        dialog.getDialogPane().setContent(box);
        ButtonType take = new ButtonType("Übernehmen", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(take, ButtonType.CANCEL);
        javafx.scene.Node takeButton = dialog.getDialogPane().lookupButton(take);
        takeButton.setDisable(true);

        SectorTable.Result[] parsed = new SectorTable.Result[1];
        Runnable parse = () -> {
            parsed[0] = null;
            if (text.getText() == null || text.getText().isBlank() || session.getValue() == null) {
                preview.setText("Noch nichts eingefügt.");
                takeButton.setDisable(true);
                return;
            }
            try {
                parsed[0] = SectorTable.parse(text.getText(), new SectorTable.Options(universe, level.getValue(), session.getValue(),
                        scope.getText(), "USD"), clock.instant());
                preview.setText(summary(parsed[0]));
            } catch (IllegalArgumentException failure) {
                preview.setText(failure.getMessage());
            }
            takeButton.setDisable(parsed[0] == null);
        };
        text.textProperty().addListener((observable, old, value) -> parse.run());
        session.valueProperty().addListener((observable, old, value) -> parse.run());
        level.valueProperty().addListener((observable, old, value) -> parse.run());
        scope.textProperty().addListener((observable, old, value) -> parse.run());
        dialog.setResultConverter(button -> button == take ? parsed[0] : null);
        return dialog.showAndWait();
    }

    static String summary(SectorTable.Result result) {
        StringBuilder text = new StringBuilder();
        text.append(result.board().stocks().isEmpty() ? result.board().groups().size() + " Gruppen" : result.board().stocks().size() + " Aktien")
                .append(" gelesen");
        if (result.skipped() > 0) text.append(", ").append(result.skipped()).append(" Zeilen ohne Schlüssel übersprungen");
        text.append(". Erkannte Spalten: ").append(String.join(", ", result.recognised())).append(".");
        for (String note : result.notes()) text.append(' ').append(note);
        return text.toString();
    }

    private static LocalDate lastSession(LocalDate today) {
        LocalDate day = today.minusDays(1);
        while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) day = day.minusDays(1);
        return day;
    }
}
