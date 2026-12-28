package demo.ui.fx.research.insight;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Threshold;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Wording a hypothesis: statement, expectation, where it applies, what it is checked against and what refutes it. */
final class HypothesisDialog {
    private HypothesisDialog() {
    }

    /**
     * @param current    the hypothesis to reword; null for a new one
     * @param instrument the instrument selected on the desk, offered as a security; may be null
     * @return the draft to store; empty when the dialog was cancelled
     */
    static Optional<Hypothesis> ask(Window owner, Hypothesis current, Instrument instrument, Instant now) {
        Dialog<Hypothesis> dialog = new Dialog<>();
        dialog.setTitle(current == null ? "Neue Hypothese" : "Hypothese ändern");
        if (owner != null) dialog.initOwner(owner);

        TextField title = new TextField(current == null ? "" : current.title());
        title.setId("hypothesis-title");
        TextArea statement = new TextArea(current == null ? "" : current.statement());
        statement.setId("hypothesis-statement");
        statement.setPromptText("Welche Entwicklung verändert was, und für wen?");
        statement.setWrapText(true);
        statement.setPrefRowCount(3);
        ComboBox<Hypothesis.Direction> direction = choice(Hypothesis.Direction.values(), Hypothesis.Direction::label,
                current == null ? Hypothesis.Direction.OPEN : current.direction());
        direction.setId("hypothesis-direction");
        TextField horizon = new TextField(current == null ? "" : current.horizon());
        horizon.setPromptText("z. B. 6 bis 12 Monate");
        TextField countries = new TextField(current == null ? "" : String.join(", ", current.countries()));
        countries.setId("hypothesis-countries");
        countries.setPromptText("US, CN, DE");
        countries.setTooltip(new Tooltip("Ländercodes mit zwei Buchstaben, durch Komma getrennt; EU steht für den Euroraum"));
        TextField sectors = new TextField(current == null ? "" : String.join(", ", current.sectors()));
        sectors.setPromptText("Halbleiter, Stahl");
        sectors.setTooltip(new Tooltip("Branchen, durch Komma getrennt; gesucht wird das Wort in den Schlagzeilen"));

        ObservableList<Hypothesis.Security> chosen = FXCollections.observableArrayList(current == null ? List.of() : current.instruments());
        ListView<Hypothesis.Security> securities = new ListView<>(chosen);
        securities.setId("hypothesis-securities");
        securities.setPrefHeight(86);
        securities.setPlaceholder(new Label(""));
        securities.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(Hypothesis.Security security, boolean empty) {
                super.updateItem(security, empty);
                setText(empty || security == null ? null : security.name() + (security.isin().isEmpty() ? "" : " · " + security.isin()));
            }
        });
        boolean usable = instrument != null && !instrument.isin().isBlank();
        IconButton take = new IconButton(Icons.PLUS, usable ? instrument.name() + " aufnehmen"
                : "Das auf dem Arbeitsplatz gewählte Instrument aufnehmen (keines mit ISIN gewählt)");
        take.setId("hypothesis-take");
        take.setDisable(!usable);
        take.setOnAction(event -> {
            if (chosen.stream().noneMatch(security -> security.isin().equals(instrument.isin()))) {
                chosen.add(new Hypothesis.Security(instrument.isin(), instrument.id(), instrument.name()));
            }
        });
        TextField isin = new TextField();
        isin.setPromptText("ISIN");
        isin.setOnAction(event -> {
            String text = isin.getText().strip().toUpperCase(java.util.Locale.ROOT);
            if (text.matches("[A-Z]{2}[A-Z0-9]{9}[0-9]") && chosen.stream().noneMatch(security -> security.isin().equals(text))) {
                chosen.add(new Hypothesis.Security(text, "", text));
                isin.clear();
            }
        });
        isin.setTooltip(new Tooltip("ISIN eintippen und Enter drücken"));
        IconButton drop = new IconButton(Icons.CLOSE, "Gewähltes Wertpapier entfernen");
        drop.disableProperty().bind(securities.getSelectionModel().selectedItemProperty().isNull());
        drop.setOnAction(event -> chosen.remove(securities.getSelectionModel().getSelectedItem()));
        HBox.setHgrow(isin, Priority.ALWAYS);
        VBox securityBox = new VBox(4, securities, new HBox(4, take, isin, drop));

        TextArea refutation = new TextArea(current == null ? "" : String.join("\n", current.refutation()));
        refutation.setId("hypothesis-refutation");
        refutation.setPromptText("Ein Kriterium je Zeile");
        refutation.setPrefRowCount(3);
        refutation.setTooltip(new Tooltip("Freier Text bleibt deine eigene Beurteilung. Eine mit der Zeile darunter "
                + "eingefügte Schwelle prüft der Rückblick an den Schlusskursen."));
        // A measurable criterion is put together here and written as a line the review can read back.
        ComboBox<Hypothesis.Security> measuredSecurity = new ComboBox<>(chosen);
        measuredSecurity.setId("hypothesis-threshold-security");
        measuredSecurity.setPromptText("Wertpapier");
        measuredSecurity.setConverter(new StringConverter<>() {
            @Override public String toString(Hypothesis.Security security) {
                return security == null ? "" : security.name();
            }

            @Override public Hypothesis.Security fromString(String text) {
                return null;
            }
        });
        measuredSecurity.disableProperty().bind(javafx.beans.binding.Bindings.isEmpty(chosen));
        ComboBox<String> measure = new ComboBox<>(FXCollections.observableArrayList("Kurs über", "Kurs unter",
                "seit Fassung über %", "seit Fassung unter %"));
        measure.setId("hypothesis-threshold-measure");
        measure.setValue("Kurs unter");
        TextField level = new TextField();
        level.setId("hypothesis-threshold-value");
        level.setPromptText("Wert");
        level.setPrefColumnCount(6);
        IconButton addThreshold = new IconButton(Icons.PLUS, "Schwelle als Widerlegungskriterium einfügen");
        addThreshold.setId("hypothesis-threshold-add");
        addThreshold.disableProperty().bind(measuredSecurity.valueProperty().isNull().or(level.textProperty().isEmpty()));
        addThreshold.setOnAction(event -> {
            try {
                Threshold threshold = new Threshold(measuredSecurity.getValue(), measure.getValue().startsWith("Kurs")
                        ? Threshold.Measure.PRICE : Threshold.Measure.CHANGE, measure.getValue().contains("über"),
                        new java.math.BigDecimal(level.getText().strip().replace("%", "").replace(".", "").replace(',', '.').strip()));
                String before = refutation.getText().stripTrailing();
                refutation.setText((before.isEmpty() ? "" : before + "\n") + threshold.wording());
                level.clear();
            } catch (NumberFormatException notANumber) {
                level.selectAll();
                level.requestFocus();
            }
        });
        VBox refutationBox = new VBox(4, refutation, new HBox(4, measuredSecurity, measure, level, addThreshold));
        ComboBox<Hypothesis.State> state = choice(Hypothesis.State.values(), Hypothesis.State::label,
                current == null ? Hypothesis.State.OPEN : current.state());

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        grid.setPadding(new Insets(10));
        int row = 0;
        row = line(grid, row, "Titel", title);
        row = line(grid, row, "Aussage", statement);
        row = line(grid, row, "Erwartung", new HBox(6, direction, horizon));
        row = line(grid, row, "Länder", countries);
        row = line(grid, row, "Branchen", sectors);
        row = line(grid, row, "Wertpapiere", securityBox);
        row = line(grid, row, "Widerlegt, wenn", refutationBox);
        line(grid, row, "Stand", state);
        HBox.setHgrow(horizon, Priority.ALWAYS);
        grid.setPrefWidth(560);
        dialog.getDialogPane().setContent(grid);
        ButtonType save = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE));
        Node saveButton = dialog.getDialogPane().lookupButton(save);
        saveButton.setId("hypothesis-save");
        saveButton.disableProperty().bind(title.textProperty().isEmpty());
        dialog.setResultConverter(button -> button != save ? null : new Hypothesis(current == null ? "" : current.id(), 0,
                title.getText(), statement.getText(), direction.getValue(), split(countries.getText(), ","), split(sectors.getText(), ","),
                List.copyOf(chosen), horizon.getText(), split(refutation.getText(), "\\R"), state.getValue(),
                // A machine's suggestion the user rewords is the user's from then on.
                Hypothesis.Origin.MANUAL, now));
        demo.ui.fx.ui.Dialogs.decorate(dialog);
        return dialog.showAndWait();
    }

    private static int line(GridPane grid, int row, String name, Node field) {
        Label label = new Label(name);
        label.getStyleClass().add("muted");
        label.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        grid.add(label, 0, row);
        grid.add(field, 1, row);
        GridPane.setHgrow(field, Priority.ALWAYS);
        return row + 1;
    }

    private static <T> ComboBox<T> choice(T[] values, Function<T, String> label, T value) {
        ComboBox<T> box = new ComboBox<>(FXCollections.observableArrayList(values));
        box.setConverter(new StringConverter<>() {
            @Override public String toString(T item) {
                return item == null ? "" : label.apply(item);
            }

            @Override public T fromString(String text) {
                return null;
            }
        });
        box.setValue(value);
        return box;
    }

    private static List<String> split(String text, String separator) {
        return Arrays.stream(text.split(separator)).map(String::strip).filter(part -> !part.isEmpty()).toList();
    }
}
