package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.domain.insight.CountryLink;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * The countries a company is connected with: what is read off its ISIN and profile, and the sites, sales markets
 * and suppliers entered with a source. Entering and withdrawing happens here; the reports read the same list.
 */
final class CountryLinksDialog {
    private CountryLinksDialog() {
    }

    static void show(Window owner, Insights insights, Executor worker, List<Hypothesis.Security> securities) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Länderbezüge");
        if (owner != null) dialog.initOwner(owner);

        ComboBox<Hypothesis.Security> security = new ComboBox<>(FXCollections.observableArrayList(securities));
        security.setId("links-security");
        security.setConverter(new StringConverter<>() {
            @Override public String toString(Hypothesis.Security item) {
                return item == null ? "" : item.name() + (item.isin().isEmpty() ? "" : " · " + item.isin());
            }

            @Override public Hypothesis.Security fromString(String text) {
                return null;
            }
        });
        TableView<CountryLink> table = new TableView<>();
        table.setId("links-table");
        table.setPlaceholder(new Label(""));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().add(column("Land", 140, link -> name(link.country())));
        table.getColumns().add(column("Art", 170, link -> link.kind().label()));
        table.getColumns().add(column("Anteil", 60, link -> link.sharePercent() == null ? "" : link.sharePercent().stripTrailingZeros().toPlainString() + " %"));
        table.getColumns().add(column("Hinweis", 150, CountryLink::note));
        table.getColumns().add(column("Quelle", 200, CountryLink::source));
        table.getColumns().add(column("Herkunft", 120, link -> link.origin().label()));
        table.setPrefSize(860, 240);
        Label problem = new Label();
        problem.getStyleClass().add("insight-notice");
        problem.managedProperty().bind(problem.visibleProperty());
        problem.setVisible(false);

        Runnable load = () -> {
            Hypothesis.Security chosen = security.getValue();
            if (chosen == null) return;
            worker.execute(() -> {
                try {
                    List<CountryLink> links = insights.countries().of(chosen);
                    Platform.runLater(() -> {
                        if (chosen.equals(security.getValue())) table.getItems().setAll(links);
                    });
                } catch (RuntimeException failure) {
                    Platform.runLater(() -> say(problem, failure));
                }
            });
        };
        security.valueProperty().addListener((property, before, value) -> load.run());

        TextField country = new TextField();
        country.setId("links-country");
        country.setPromptText("Land");
        country.setPrefColumnCount(4);
        country.setTooltip(new Tooltip("Ländercode mit zwei Buchstaben, z. B. CN"));
        ComboBox<CountryLink.Kind> kind = new ComboBox<>(FXCollections.observableArrayList(
                Arrays.stream(CountryLink.Kind.values()).filter(CountryLink.Kind::entered).toList()));
        kind.setConverter(new StringConverter<>() {
            @Override public String toString(CountryLink.Kind item) {
                return item == null ? "" : item.label();
            }

            @Override public CountryLink.Kind fromString(String text) {
                return null;
            }
        });
        kind.setValue(CountryLink.Kind.SALES);
        TextField share = new TextField();
        share.setPromptText("%");
        share.setPrefColumnCount(4);
        share.setTooltip(new Tooltip("Anteil in Prozent, z. B. am Umsatz; leer, wenn unbekannt"));
        TextField note = new TextField();
        note.setPromptText("Hinweis");
        TextField source = new TextField();
        source.setId("links-source");
        source.setPromptText("Quelle");
        source.setTooltip(new Tooltip("Wo es steht, z. B. Geschäftsbericht 2025, Seite 84"));
        HBox.setHgrow(source, Priority.ALWAYS);
        IconButton add = new IconButton(Icons.PLUS, "Eintragen; ein Bezug braucht Land und Quelle");
        add.setId("links-add");
        add.disableProperty().bind(security.valueProperty().isNull()
                .or(javafx.beans.binding.Bindings.createBooleanBinding(
                        () -> !country.getText().strip().matches("[A-Za-z]{2}") || source.getText().isBlank()
                                || !share.getText().isBlank() && !share.getText().strip().replace(',', '.').matches("\\d{1,3}(\\.\\d+)?"),
                        country.textProperty(), source.textProperty(), share.textProperty())));
        add.setOnAction(event -> {
            Hypothesis.Security chosen = security.getValue();
            try {
                CountryLink link = new CountryLink(chosen.subject(), country.getText(), kind.getValue(),
                        share.getText().isBlank() ? null : new BigDecimal(share.getText().strip().replace(',', '.')),
                        note.getText(), source.getText(), CountryLink.Origin.MANUAL, insights.now());
                problem.setVisible(false);
                worker.execute(() -> {
                    try {
                        insights.enter(link);
                        Platform.runLater(() -> {
                            country.clear();
                            share.clear();
                            note.clear();
                            load.run();
                        });
                    } catch (RuntimeException failure) {
                        Platform.runLater(() -> say(problem, failure));
                    }
                });
            } catch (RuntimeException invalid) {
                say(problem, invalid);
            }
        });
        IconButton remove = new IconButton(Icons.CLOSE, "Gewählten Eintrag zurückziehen; Abgeleitetes lässt sich nicht zurückziehen");
        remove.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(() -> {
            CountryLink selected = table.getSelectionModel().getSelectedItem();
            return selected == null || !selected.kind().entered();
        }, table.getSelectionModel().selectedItemProperty()));
        remove.setOnAction(event -> {
            CountryLink selected = table.getSelectionModel().getSelectedItem();
            worker.execute(() -> {
                try {
                    insights.withdraw(selected.subject(), selected.country(), selected.kind());
                    Platform.runLater(load);
                } catch (RuntimeException failure) {
                    Platform.runLater(() -> say(problem, failure));
                }
            });
        });
        IconButton confirm = new IconButton(Icons.CHECK, "Vorschlag der KI nach Prüfung an der Quelle als eigenen Eintrag übernehmen");
        confirm.setId("links-confirm");
        confirm.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(() -> {
            CountryLink selected = table.getSelectionModel().getSelectedItem();
            return selected == null || selected.origin() != CountryLink.Origin.MACHINE_SUGGESTED;
        }, table.getSelectionModel().selectedItemProperty()));
        confirm.setOnAction(event -> {
            CountryLink selected = table.getSelectionModel().getSelectedItem();
            CountryLink own = new CountryLink(selected.subject(), selected.country(), selected.kind(), selected.sharePercent(),
                    selected.note(), selected.source(), CountryLink.Origin.MANUAL, insights.now());
            worker.execute(() -> {
                try {
                    insights.enter(own);
                    Platform.runLater(load);
                } catch (RuntimeException failure) {
                    Platform.runLater(() -> say(problem, failure));
                }
            });
        });
        HBox entry = new HBox(4, country, kind, share, note, source, add, confirm, remove);
        entry.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(6, security, table, entry, problem);
        box.setPadding(new Insets(10));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().add(new ButtonType("Schließen", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE));
        demo.ui.fx.ui.Dialogs.decorate(dialog);
        if (!securities.isEmpty()) security.setValue(securities.get(0));
        dialog.show();
    }

    private static void say(Label problem, RuntimeException failure) {
        problem.setText(failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
        problem.setVisible(true);
    }

    private static String name(String code) {
        String name = Locale.of("", code).getDisplayCountry(Locale.GERMAN);
        return name.isBlank() || name.equals(code) ? code : name + " (" + code + ")";
    }

    private static TableColumn<CountryLink, String> column(String title, double width, Function<CountryLink, String> value) {
        TableColumn<CountryLink, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }
}
