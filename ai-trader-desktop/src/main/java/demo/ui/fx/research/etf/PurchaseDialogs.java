package demo.ui.fx.research.etf;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import demo.ui.fx.ui.Dialogs;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** What somebody may know better than the broker's preview: own costs, and a promotion a fund takes part in. */
final class PurchaseDialogs {
    private PurchaseDialogs() {
    }

    /** Costs of the user's own, the results he wishes for and his depot model; empty when he changed his mind. */
    static Optional<EtfFiles.Settings> plan(EtfFiles.Settings now) {
        TextField purchase = field(now.manualPurchaseFee(), "von selbst", "Was ein Kauf kostet, z. B. 9,90. Leer: Preisliste, Aktion oder die Kostenvorschau von comdirect");
        TextField sale = field(now.manualSaleFee(), "von selbst", "Was ein Verkauf kostet, z. B. 9,90. Leer: Preisliste oder die Kostenvorschau von comdirect");
        TextField targets = field(String.join("; ", now.targets()), "keine", "Für jeden Betrag zeigt die Tabelle, bei welchem Kurs er nach allen Kosten übrig bleibt, z. B. 10; 50");
        TextField depot = field(now.depotModel(), "ohne", "Der Name des Depotmodells, wenn die Preisliste oder eine Aktion davon abhängt");
        Label problem = problem();
        Dialog<ButtonType> dialog = dialog("Kosten und Ziele", problem, new Object[][] {
                {"Kaufkosten in €", purchase}, {"Verkaufskosten in €", sale}, {"Gewinnziele in €", targets}, {"Depotmodell", depot}});
        accept(dialog, problem, () -> !number(purchase) ? "Die Kaufkosten sind keine Zahl." : !number(sale) ? "Die Verkaufskosten sind keine Zahl."
                : targets(targets).stream().anyMatch(target -> EtfText.number(target) == null) ? "Gewinnziele mit Semikolon trennen, z. B. 10; 50." : "");
        return dialog.showAndWait().filter(ButtonType.OK::equals).map(ok -> new EtfFiles.Settings(now.budget(), now.currency(), targets(targets), now.broker(),
                depot.getText().strip(), purchase.getText().strip(), sale.getText().strip()));
    }

    /**
     * A promotion of the broker's for this fund, as its terms state it.
     *
     * @param venue the venue the user was looking at; may be null
     */
    static Optional<EtfSpecial> special(EtfFund fund, Listing venue, EtfWorkbench bench) {
        TextField label = field("ETF-Aktion", "", "Unter diesem Namen steht die Aktion bei den Kaufkosten");
        TextField venues = field(venue == null ? "" : venue.venue(), "alle", "An welchen Handelsplätzen sie gilt, mit Komma getrennt");
        TextField least = field("", "ohne", "Ab welchem Ordervolumen sie gilt");
        DatePicker until = new DatePicker();
        until.setPromptText("unbefristet");
        TextField excluded = field("", "keine", "Depotmodelle, für die sie nicht gilt, mit Komma getrennt");
        TextField fee = field("0", "", "Was der Kauf mit der Aktion kostet");
        TextField venueCosts = field("", "nicht genannt", "Was der Handelsplatz trotzdem nimmt");
        TextField source = field("", "", "Wo die Bedingungen stehen");
        CheckBox sale = new CheckBox("auch für den Verkauf");
        Label problem = problem();
        Dialog<ButtonType> dialog = dialog("ETF-Aktion: " + fund.shortName(), problem, new Object[][] {
                {"Name", label}, {"Handelsplätze", venues}, {"Ab Ordervolumen in €", least}, {"Gilt bis", until}, {"Nicht für Depotmodelle", excluded},
                {"Kaufkosten in €", fee}, {"Kosten des Handelsplatzes in €", venueCosts}, {"Gilt", sale}, {"Quelle", source}});
        accept(dialog, problem, () -> EtfText.number(fee.getText()) == null || !number(fee) ? "Was kostet der Kauf mit der Aktion? Kostenlos ist 0."
                : !number(least) ? "Das Ordervolumen ist keine Zahl." : !number(venueCosts) ? "Die Kosten des Handelsplatzes sind keine Zahl." : "");
        return dialog.showAndWait().filter(ButtonType.OK::equals).map(ok -> {
            BigDecimal volume = EtfText.number(least.getText());
            Set<OrderDraft.Side> sides = sale.isSelected() ? Set.of(OrderDraft.Side.BUY, OrderDraft.Side.SELL) : Set.of(OrderDraft.Side.BUY);
            return new EtfSpecial("special-" + fund.isin().toLowerCase(Locale.ROOT), label.getText(), Set.of(fund.isin()), names(venues), sides,
                    EtfSpecial.Execution.SINGLE_ORDER, volume, volume == null ? null : VolumeOperator.GTE, bench.files().settings().currency(), null, until.getValue(),
                    Set.of(), names(excluded), new FeeSchedule(EtfText.number(fee.getText()), null, null, null), EtfText.number(venueCosts.getText()), source.getText(),
                    bench.clock().instant());
        });
    }

    private static TextField field(String text, String prompt, String meaning) {
        TextField field = new TextField(text);
        field.setPromptText(prompt);
        field.setPrefColumnCount(22);
        field.setTooltip(new Tooltip(meaning));
        return field;
    }

    private static Label problem() {
        Label problem = new Label();
        problem.getStyleClass().add("fund-problem");
        problem.setWrapText(true);
        problem.setMaxWidth(420);
        problem.managedProperty().bind(problem.textProperty().isNotEmpty());
        return problem;
    }

    private static Dialog<ButtonType> dialog(String title, Label problem, Object[][] lines) {
        Dialog<ButtonType> dialog = Dialogs.decorate(new Dialog<>());
        dialog.setTitle(title);
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(6);
        ColumnConstraints names = new ColumnConstraints(), fields = new ColumnConstraints();
        names.setMinWidth(GridPane.USE_PREF_SIZE);
        fields.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().setAll(names, fields);
        int row = 0;
        for (Object[] line : lines) grid.addRow(row++, new Label((String) line[0]), (Node) line[1]);
        grid.add(problem, 0, row, 2, 1);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        return dialog;
    }

    /** The dialog stays open with a sentence about what is wrong. */
    private static void accept(Dialog<ButtonType> dialog, Label problem, java.util.function.Supplier<String> wrong) {
        dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(ActionEvent.ACTION, event -> {
            String said = wrong.get();
            problem.setText(said);
            if (said.isEmpty()) return;
            event.consume();
            dialog.getDialogPane().getScene().getWindow().sizeToScene();
        });
    }

    /** Whether the field is empty or holds a number of zero or more. */
    private static boolean number(TextField field) {
        BigDecimal value = EtfText.number(field.getText());
        return field.getText().isBlank() || value != null && value.signum() >= 0;
    }

    private static List<String> targets(TextField field) {
        return Arrays.stream(field.getText().split("[;\\s]+")).map(String::strip).filter(text -> !text.isEmpty()).toList();
    }

    private static Set<String> names(TextField field) {
        Set<String> names = new LinkedHashSet<>();
        for (String part : field.getText().split(",")) if (!part.isBlank()) names.add(part.strip());
        return names;
    }
}
