package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.strategy.TryOutFigures;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.StackPane;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntConsumer;

/** Every purchase of a strategy that was tried out, the newest first. What they brought adds up to its result. */
final class TryOutPurchases extends StackPane {
    private static final int MOST_ROWS = 9;
    private static final double ROW = 24, HEAD = 26, BAR = 14;

    private final TableView<TryOutFigures.Purchase> table = new TableView<>();
    private final TableColumn<TryOutFigures.Purchase, String> bought = column("Gekauft", purchase -> StrategyWords.longDay(purchase.trade().boughtAt(), zone())),
            buyPrice = column("Kaufkurs", purchase -> TradingText.price(purchase.trade().buyPrice())),
            sold = column("Verkauft", purchase -> purchase.trade().open() ? "läuft noch" : StrategyWords.longDay(purchase.trade().soldAt(), zone())),
            sellPrice = column("Verkaufskurs", purchase -> TradingText.price(purchase.trade().sellPrice())),
            days = column("Tage", purchase -> String.valueOf(purchase.days())),
            result = column("Ergebnis", purchase -> MoneyChart.euro(purchase.result())),
            percent = column("In Prozent", purchase -> TradingText.signedPercent(purchase.trade().result())),
            why = column("Warum verkauft", purchase -> StrategyWords.inShort(purchase.trade().sellReason()));
    private ZoneId zone = ZoneId.systemDefault();
    private IntConsumer onPicked = index -> { };
    private boolean picking;

    TryOutPurchases() {
        table.setId("evaluation-purchases");
        table.setAccessibleText("Käufe");
        table.getColumns().addAll(List.of(bought, buyPrice, sold, sellPrice, days, result, percent, why));
        for (TableColumn<TryOutFigures.Purchase, String> column : List.of(result, percent)) {
            column.setCellFactory(cells -> new TableCell<>() {
                @Override protected void updateItem(String text, boolean empty) {
                    super.updateItem(text, empty);
                    setText(empty ? null : text);
                    TryOutFigures.Purchase purchase = empty || getTableRow() == null ? null : getTableRow().getItem();
                    StyleSwitch.move(this, purchase == null ? 0 : purchase.result());
                }
            });
        }
        table.setPlaceholder(new Label("Kein Kauf in dieser Zeit."));
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> {
            if (!picking) onPicked.accept(after == null ? -1 : place(table.getSelectionModel().getSelectedIndex()));
        });
        TableColumns.of(table, "evaluation-purchases").scrolls().always(bought, sold, result).fills(why, 120).optional(percent, days, sellPrice, buyPrice)
                .numbers(buyPrice, sellPrice, days, result, percent)
                .explain(days, "Kalendertage zwischen Kauf und Verkauf").explain(result, "Nach Kosten. Zusammen ergeben sie das Ergebnis oben.").install();
        ContextMenu menu = new ContextMenu();
        menu.getItems().addAll(ExportActions.table(table, () -> "Käufe der Strategie"));
        table.setContextMenu(menu);
        getChildren().add(table);
    }

    private static TableColumn<TryOutFigures.Purchase, String> column(String title, Function<TryOutFigures.Purchase, String> text) {
        TableColumn<TryOutFigures.Purchase, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(text.apply(cell.getValue())));
        column.setSortable(false);
        return column;
    }

    private ZoneId zone() {
        return zone;
    }

    /** Hears which purchase was chosen, by its place with the oldest first; -1 for none. */
    void setOnPicked(IntConsumer handler) {
        onPicked = handler;
    }

    /** The newest stands first, so places count from the end. */
    private int place(int row) {
        return table.getItems().size() - 1 - row;
    }

    /** Marks a purchase, by its place with the oldest first. */
    void pick(int index) {
        picking = true;
        try {
            if (index < 0) table.getSelectionModel().clearSelection();
            else {
                table.getSelectionModel().select(place(index));
                table.scrollTo(place(index));
            }
        } finally {
            picking = false;
        }
    }

    /** @param priced "Aktie" or "Index" when the prices are not those of what was bought; empty when they are */
    void show(List<TryOutFigures.Purchase> purchases, ZoneId zone, String priced) {
        this.zone = zone;
        List<TryOutFigures.Purchase> newest = new ArrayList<>(purchases);
        Collections.reverse(newest);
        buyPrice.setText(priced.isEmpty() ? "Kaufkurs" : priced + " beim Kauf");
        sellPrice.setText(priced.isEmpty() ? "Verkaufskurs" : priced + " beim Verkauf");
        if (!table.getItems().equals(newest)) {
            picking = true;
            try {
                table.getSelectionModel().clearSelection();
                table.getItems().setAll(newest);
            } finally {
                picking = false;
            }
        }
        double height = HEAD + ROW * Math.max(2, Math.min(MOST_ROWS, newest.size())) + BAR;
        table.setMinHeight(height);
        table.setPrefHeight(height);
    }
}
