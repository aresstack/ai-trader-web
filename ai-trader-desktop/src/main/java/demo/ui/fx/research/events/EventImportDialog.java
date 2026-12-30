package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.EventTableImport;
import com.aresstack.aitrader.domain.events.MarketSession;
import demo.ui.fx.ui.Dialogs;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.ZoneId;
import java.util.function.BiFunction;

/**
 * Takes a calendar table the user copied in the browser or saved as a file. The user says which
 * calendar it is, where it comes from and in which time zone its days are meant; the dialog stays
 * open with the reason when the table cannot be read.
 */
final class EventImportDialog {
    private final BiFunction<String, EventTableImport.Request, EventTableImport.Result> take;
    private final Clock clock;

    /** @param take reads the table into the calendar and says what became of it */
    EventImportDialog(BiFunction<String, EventTableImport.Request, EventTableImport.Result> take, Clock clock) {
        this.take = take;
        this.clock = clock;
    }

    void show(Window owner) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Kalendertabelle übernehmen");
        if (owner != null) dialog.initOwner(owner);
        Dialogs.decorate(dialog);

        ComboBox<EventTableImport.Table> kind = new ComboBox<>();
        kind.getItems().setAll(EventTableImport.Table.values());
        kind.setValue(EventTableImport.Table.EARNINGS);
        kind.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(EventTableImport.Table table) { return table == null ? "" : table.label(); }
            @Override public EventTableImport.Table fromString(String text) { return null; }
        });
        TextField source = new TextField("Tabellenimport");
        source.setPromptText("Name der Quelle, z. B. Finviz");
        ComboBox<ZoneId> zone = new ComboBox<>();
        zone.getItems().setAll(MarketSession.NEW_YORK, MarketSession.BERLIN, ZoneId.of("Europe/London"), ZoneId.of("UTC"));
        zone.setValue(MarketSession.NEW_YORK);
        DatePicker day = new DatePicker();
        day.setPromptText("nur ohne Datumsspalte");
        TextArea text = new TextArea();
        text.setPromptText("Tabelle mit Kopfzeile hier einfügen (Strg+V). Spalten z. B. Ticker, Company, Date, Time, Market Cap, Industry.");
        text.setPrefRowCount(12);
        text.setPrefColumnCount(70);
        Button file = new Button("Datei öffnen …");
        file.setOnAction(event -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Kalendertabelle öffnen");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Tabellen (CSV, TSV, Text)", "*.csv", "*.tsv", "*.txt"));
            File chosen = chooser.showOpenDialog(dialog.getDialogPane().getScene().getWindow());
            if (chosen == null) return;
            try {
                text.setText(Files.readString(chosen.toPath(), StandardCharsets.UTF_8));
            } catch (java.io.IOException | RuntimeException failure) {
                text.setText("");
                text.setPromptText("Die Datei ließ sich nicht als Text lesen: " + failure.getMessage());
            }
        });
        Label result = new Label("Übernommen werden nur Zeilen mit lesbarem Datum. Fehlende Angaben bleiben leer.");
        result.setWrapText(true);
        result.setMaxWidth(640);
        result.getStyleClass().add("caption");

        GridPane form = new GridPane();
        form.setHgap(8);
        form.setVgap(6);
        form.addRow(0, new Label("Kalender"), kind, new Label("Quelle"), source);
        form.addRow(1, new Label("Zeitzone der Tabelle"), zone, new Label("Tag der Liste"), day);
        VBox content = new VBox(8, form, text, file, result);
        content.setPadding(new Insets(10));
        VBox.setVgrow(text, Priority.ALWAYS);
        dialog.getDialogPane().setContent(content);
        ButtonType accept = new ButtonType("Übernehmen", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(accept, ButtonType.CANCEL);
        // The dialog stays open with the reason when nothing could be read.
        dialog.getDialogPane().lookupButton(accept).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            var request = new EventTableImport.Request(kind.getValue(), source.getText(), "", zone.getValue(), day.getValue(), clock.instant());
            EventTableImport.Result outcome = take.apply(text.getText(), request);
            if (!outcome.ok()) {
                result.setText(outcome.problem());
                event.consume();
            }
        });
        dialog.show();
    }
}
