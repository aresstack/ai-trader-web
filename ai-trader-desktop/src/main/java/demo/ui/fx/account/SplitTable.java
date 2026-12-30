package demo.ui.fx.account;

import com.aresstack.aitrader.application.depot.DepotSplit;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Function;

/** How the money is spread over companies, kinds, industries or currencies. */
public final class SplitTable extends TableView<DepotSplit.Group> {
    private final TableColumn<DepotSplit.Group, String> name = new TableColumn<>();

    public SplitTable() {
        setId("depot-split");
        name.setId("split-name");
        name.setPrefWidth(180);
        name.setCellValueFactory(cell -> new SimpleObjectProperty<>(cell.getValue().name()));
        TableColumn<DepotSplit.Group, Double> share = column("Anteil", DepotSplit.Group::share, value -> Math.round(value) + " %", false);
        TableColumn<DepotSplit.Group, Double> value = column("Wert", DepotSplit.Group::value, SplitTable::amount, false);
        TableColumn<DepotSplit.Group, Double> today = column("Heute", DepotSplit.Group::gained, SplitTable::signed, true);
        TableColumn<DepotSplit.Group, Double> profit = column("G/V", DepotSplit.Group::profit, SplitTable::signed, true);
        TableColumn<DepotSplit.Group, Double> holdings = column("Papiere", group -> (double) group.holdings(), count -> String.valueOf(count.intValue()), false);
        getColumns().addAll(List.of(name, share, value, today, profit, holdings));
        TableColumns.of(this, "depot-split").always(name, share).scrolls().fills(name).optional(value, today, profit, holdings).numbers(share, value, today, profit, holdings)
                .explain(share, "Anteil am Wert aller Papiere, Guthaben nicht mitgezählt.")
                .explain(profit, "Gewinn oder Verlust seit dem Kauf.").install();
    }

    public void show(DepotSplit.Aspect aspect, List<DepotSplit.Group> groups) {
        name.setText(aspect.label());
        if (getItems().equals(groups)) return;
        getItems().setAll(groups);
        sort();
    }

    private static String amount(double value) {
        return AmountText.amount(BigDecimal.valueOf(value));
    }

    private static String signed(double value) {
        return (value > 0 ? "+" : "") + amount(value);
    }

    private static TableColumn<DepotSplit.Group, Double> column(String title, Function<DepotSplit.Group, Double> value, Function<Double, String> words, boolean coloured) {
        TableColumn<DepotSplit.Group, Double> column = new TableColumn<>(title);
        column.setPrefWidth(90);
        column.setCellValueFactory(cell -> new SimpleObjectProperty<>(value.apply(cell.getValue())));
        column.setCellFactory(cells -> new TableCell<>() {
            @Override protected void updateItem(Double item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item == null ? "–" : words.apply(item));
                if (coloured) StyleSwitch.move(this, empty || item == null ? 0 : (int) Math.signum(item));
            }
        });
        return column;
    }
}
