package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import com.aresstack.aitrader.domain.trading.strategy.TryOut;
import com.aresstack.aitrader.domain.trading.strategy.TryOutFigures;
import demo.ui.fx.ui.Facts;
import demo.ui.fx.ui.StyleSwitch;
import javafx.geometry.HPos;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;

/** The figures behind the result of a strategy, and what each year brought. */
final class TryOutDetails extends VBox {
    private final Facts facts = new Facts();
    private final Label gain = fact("Gewinn im Schnitt", "Was ein Kauf brachte, der mit Gewinn verkauft wurde"), loss = fact("Verlust im Schnitt", "Was ein Kauf kostete, der mit Verlust verkauft wurde"),
            perLost = fact("Gewonnen je verlorenem Euro", "Über 1 € haben die Gewinne die Verluste übertroffen."),
            setback = fact("Größter Rückschlag", "So viel war unterwegs vom höchsten Stand schon einmal wieder weg."),
            losses = fact("Verluste nacheinander", "So viele Käufe gingen hintereinander schief. Das muss man aushalten können."),
            fees = fact("Gebühren zusammen", "Sind im Ergebnis schon abgezogen."), invested = fact("Gekauft war", "An so vielen Tagen steckte Geld in einem Kauf."),
            halves = fact("Besser als Halten", "In welcher Hälfte der Zeit die Strategie vor dem Halten lag, gerechnet ohne Schein. Nur in einer kann Zufall sein.");
    private final GridPane years = new GridPane();

    TryOutDetails() {
        super(10);
        years.setHgap(24);
        years.setVgap(2);
        years.setId("evaluation-by-year");
        facts.setId("evaluation-facts");
        getChildren().addAll(facts, years);
    }

    private Label fact(String name, String meaning) {
        Label value = facts.add(name);
        value.setTooltip(PlanPriceField.tip(meaning));
        return value;
    }

    void show(TryOut tryOut, TryOutFigures figures) {
        StrategyTrial trial = tryOut.trial().orElseThrow(), share = tryOut.share();
        LocalDate middle = tryOut.review().middle();
        gain.setText(figures.gain() > 0 ? whole(figures.gain()) : TradingText.MISSING);
        loss.setText(figures.loss() < 0 ? whole(figures.loss()) : TradingText.MISSING);
        perLost.setText(Double.isNaN(figures.perLost()) ? TradingText.MISSING : TradingText.number(BigDecimal.valueOf(figures.perLost()), 2) + " €");
        setback.setText(figures.setback() < 0.5 ? "keiner" : whole(-figures.setback()));
        losses.setText(String.valueOf(figures.losses()));
        fees.setText(TradingText.aboutEuro(BigDecimal.valueOf(Math.rint(figures.fees()))));
        invested.setText("an " + TradingText.wholePercent(trial.invested()) + " der Tage");
        boolean first = share.halves().first() > 0, second = share.halves().second() > 0;
        halves.setText(share.trades().isEmpty() ? TradingText.MISSING : first && second ? "in beiden Hälften" : first ? "nur bis " + StrategyWords.month(middle)
                : second ? "erst seit " + StrategyWords.month(middle) : "in keiner Hälfte");
        years.getChildren().clear();
        years.addRow(0, head("Jahr"), right(head("Strategie")), right(head("Halten")));
        for (TryOutFigures.Year year : figures.years()) years.addRow(years.getRowCount(), new Label(String.valueOf(year.year())), amount(year.result()), amount(year.held()));
    }

    private static String whole(double euro) {
        return MoneyChart.euro(Math.rint(euro));
    }

    private static Label head(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("caption");
        return label;
    }

    private static Label amount(double euro) {
        Label label = right(new Label(whole(euro)));
        StyleSwitch.move(label, Math.rint(euro));
        return label;
    }

    private static Label right(Label label) {
        GridPane.setHalignment(label, HPos.RIGHT);
        return label;
    }
}
