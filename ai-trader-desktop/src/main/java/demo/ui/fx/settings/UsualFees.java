package demo.ui.fx.settings;

import com.aresstack.aitrader.application.trading.cost.UsualOrder;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.trading.TradingText;
import javafx.geometry.HPos;
import javafx.geometry.VPos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.text.TextAlignment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What the usual orders cost at one amount, one line each: a single order, buying and selling together, and how far the
 * price has to rise until that is back in.
 */
final class UsualFees extends GridPane implements SettingsSection.Described {
    /** In two lines, so that the narrowest window shows all three beside the names. */
    private static final List<String> TITLES = List.of("Eine Order", "Kauf und\nVerkauf", "Kurs muss\nsteigen");
    private static final String MORE = "Dazu kommt, was die Börse und die Abwicklung dort kosten. Den Betrag nennt comdirect vor der Order.";

    private String told = "";

    UsualFees() {
        setId("fees-usual");
        getStyleClass().add("fees-usual");
        ColumnConstraints what = new ColumnConstraints();
        what.setHgrow(Priority.ALWAYS);
        what.setMinWidth(120);
        getColumnConstraints().add(what);
        for (String title : TITLES) {
            ColumnConstraints figure = new ColumnConstraints(Region.USE_PREF_SIZE, Region.USE_COMPUTED_SIZE, Region.USE_PREF_SIZE);
            figure.setHalignment(HPos.RIGHT);
            getColumnConstraints().add(figure);
        }
    }

    void show(Money amount, List<UsualOrder.Cost> costs) {
        getChildren().clear();
        for (int column = 0; column < TITLES.size(); column++) {
            Label title = new Label(TITLES.get(column));
            title.getStyleClass().add("fees-title");
            title.setTextAlignment(TextAlignment.RIGHT);
            GridPane.setValignment(title, VPos.BOTTOM);
            add(title, column + 1, 0);
        }
        List<String> lines = new ArrayList<>();
        for (UsualOrder.Cost cost : costs) {
            Label what = new Label(cost.order().what());
            what.setWrapText(true);
            what.setMinHeight(Region.USE_PREF_SIZE);
            String least = cost.one().total().isPresent() && !cost.one().complete() ? "ab " : "";
            String one = least + TradingText.money(cost.one().total());
            String both = cost.both().map(sum -> least + TradingText.money(sum)).orElse(TradingText.MISSING);
            String rise = cost.rise().map(percent -> least + percent(percent)).orElse(TradingText.MISSING);
            int row = getRowCount();
            add(what, 0, row);
            List<String> figures = List.of(one, both, rise);
            for (int column = 0; column < figures.size(); column++) {
                Label figure = new Label(figures.get(column));
                figure.setId("fees-" + cost.order().name().toLowerCase(java.util.Locale.ROOT) + "-" + column);
                if (!least.isEmpty()) figure.setTooltip(new Tooltip(MORE));
                GridPane.setValignment(figure, VPos.TOP);
                add(figure, column + 1, row);
            }
            lines.add(cost.order().what() + ": " + one + ", Kauf und Verkauf " + both + ", dafür muss der Kurs um " + rise + " steigen");
        }
        told = "bei " + TradingText.money(amount) + " je Order. " + String.join("; ", lines);
    }

    private static String percent(BigDecimal value) {
        return TradingText.number(value.setScale(1, RoundingMode.HALF_UP), 1) + " %";
    }

    @Override public SettingsSection.Entry entry() {
        return new SettingsSection.Entry("Übliche Orders", MORE, this, List.of(), told);
    }
}
