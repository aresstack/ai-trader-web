package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.application.trading.plan.PlanHints;
import com.aresstack.aitrader.application.trading.plan.PlanOutlook;
import com.aresstack.aitrader.application.trading.plan.PlanProduct;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Terms;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What the plan comes to, always in sight: what is bought, what can be lost and won, from where on it pays, and what
 * speaks against it. Beside the steps where there is room, else in a strip below them.
 */
final class PlanSummary extends StackPane {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY), OTHER_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);
    private static final PseudoClass BESIDE = PseudoClass.getPseudoClass("beside");

    private final Label what = new Label("–");
    private final Label stake = new Label();
    private final BigFigure risk = new BigFigure("plan-summary-risk", "Risiko");
    private final BigFigure chance = new BigFigure("plan-summary-chance", "Chance");
    private final BigFigure even = new BigFigure("plan-summary-even", "Gewinnschwelle");
    private final GridPane details = new GridPane();
    private final VBox hints = new VBox(4);
    private final Button save = new Button("Speichern");
    private final HBox actions = new HBox(4);
    private final Label status = new Label();
    private List<PlanHints.Hint> said = List.of();
    private Boolean beside;

    PlanSummary() {
        getStyleClass().add("plan-summary");
        what.setId("plan-summary-what");
        what.getStyleClass().add("heading");
        stake.setId("plan-summary-stake");
        stake.getStyleClass().add("muted");
        details.setHgap(12);
        details.setVgap(3);
        details.setId("plan-summary-details");
        hints.setId("plan-hints");
        save.setId("plan-save");
        save.getStyleClass().add("primary");
        save.setMinWidth(Region.USE_PREF_SIZE);
        status.setId("plan-status");
        status.getStyleClass().add("muted");
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setFillHeight(false);
        setAlignment(Pos.TOP_LEFT);
        arrange(true);
    }

    Button save() {
        return save;
    }

    /** What can be done with the plan once it stands. */
    void actions(Node... nodes) {
        actions.getChildren().setAll(nodes);
    }

    /** What a strip of this width has left for the actions, beside its figures and the button that keeps the plan. */
    double room(double width) {
        double taken = 20 + 16 + 6 + save.prefWidth(-1);
        for (BigFigure figure : List.of(risk, chance, even)) taken += figure.prefWidth(-1) + 16;
        return width - taken;
    }

    /** @param side whether it stands beside the steps; otherwise it is a strip below them */
    void arrange(boolean side) {
        if (beside != null && beside == side) return;
        beside = side;
        getChildren().clear();
        // Nodes have one parent only, so the former arrangement lets go of them first.
        for (Node node : List.of(what, stake, risk, chance, even, details, hints, save, status, actions)) {
            if (node.getParent() instanceof Pane pane) pane.getChildren().remove(node);
        }
        what.setWrapText(side);
        status.setWrapText(true);
        save.setMaxWidth(side ? Double.MAX_VALUE : Region.USE_PREF_SIZE);
        if (side) {
            what.setMinHeight(Region.USE_PREF_SIZE);
            VBox column = new VBox(9, new VBox(1, what, stake), new HBox(18, risk, chance), even, save, actions, status, details, hints);
            column.setMinWidth(0);
            getChildren().setAll(column);
        } else {
            what.setMinHeight(Region.USE_COMPUTED_SIZE);
            what.setMinWidth(0);
            stake.setMinWidth(Region.USE_PREF_SIZE);
            HBox bought = new HBox(6, what, stake), figures = new HBox(16, risk, chance, even), buttons = new HBox(6, actions, save);
            bought.setAlignment(Pos.BASELINE_LEFT);
            bought.setMinWidth(0);
            buttons.setAlignment(Pos.CENTER_LEFT);
            VBox note = new VBox(status, hints);
            note.setMinWidth(0);
            VBox lines = new VBox(4, new Ends(18, 3, bought, note), new Ends(16, 6, figures, buttons));
            lines.setMinWidth(0);
            getChildren().setAll(lines);
        }
        for (BigFigure figure : List.of(risk, chance, even)) figure.setMinWidth(Region.USE_PREF_SIZE);
        pseudoClassStateChanged(BESIDE, side);
        fillHints();
    }

    void show(PlanEditor editor, List<PlanHints.Hint> weighty) {
        said = weighty;
        Optional<PlanOutlook> known = editor.outlook();
        PlanProduct product = editor.product().orElse(null);
        String share = ProductText.underlying(editor.basis().share());
        if (known.isEmpty() || product == null) {
            what.setText(editor.falling() ? "Plan auf fallende Kurse" : "Noch nichts zu berechnen");
            stake.setText(editor.falling() ? "Solche Pläne legt das Programm nicht mehr an." : "");
            for (BigFigure figure : List.of(risk, chance, even)) figure.show("", "");
            details.getChildren().clear();
            fillHints();
            return;
        }
        PlanOutlook outlook = known.get();
        String unit = editor.basis().currency();
        boolean itself = product.source() == PlanProduct.Source.SHARE;
        String name = itself ? editor.basis().share().name() : product.name() + product.lastDay()
                .map(day -> " bis " + (day.getYear() == editor.basis().today().getYear() ? DAY : OTHER_YEAR).format(day)).orElse("");
        what.setText(outlook.none() ? name : TradingText.quantity(outlook.quantity()) + " × " + name);
        what.setTooltip(PlanPriceField.tip(product.product() == null ? "Ein typisches Papier als Beispiel. Kaufen kann man es nicht."
                : product.product().wkn().isBlank() ? "" : "WKN " + product.product().wkn()));
        stake.setText(outlook.none() ? "Kein Stück passt zum erlaubten Verlust." : "für " + TradingText.money(outlook.stake()));
        String fees = " Gebühren für Kauf und Verkauf sind " + (outlook.costsAssumed() ? "geschätzt und " : "") + "eingerechnet.";
        risk.show(outlook.none() ? "" : TradingText.roundEuro(outlook.risk().amount().negate()),
                "So viel ist weg, wenn der Kurs auf den Stopp fällt: " + percent(outlook.riskPart()) + " vom Einsatz." + fees, outlook.none() ? 0 : -1);
        chance.show(outlook.none() ? "" : TradingText.roundEuro(outlook.chance().amount()),
                "So viel bleibt, wenn der Kurs das Ziel erreicht: " + percent(outlook.chancePart()) + " auf den Einsatz." + (itself ? "" : " Gerechnet für das Ende der Haltedauer.") + fees,
                outlook.none() ? 0 : outlook.chance().signum());
        double entry = editor.entry().doubleValue();
        even.show(outlook.breakEven().map(price -> (TradingText.price(price) + " " + TradingText.symbol(unit)).strip()).orElse(""),
                outlook.breakEven().map(price -> "Ab hier machst du Gewinn. " + capital(share) + " muss dafür " + TradingText.signedPercent((price.doubleValue() / entry - 1) * 100)
                        + " vom Einstieg aus schaffen" + (itself ? "." : ", spätestens bis zum Ende der Haltedauer.")).orElse("Mit diesem Papier ist kein Gewinn in Sicht."));
        details.getChildren().clear();
        if (!outlook.none()) {
            outlook.chancePerRisk().ifPresent(ratio -> detail("Chance je Euro Risiko", String.format(Locale.GERMANY, "%.2f €", ratio), "Mindestens das Doppelte ist üblich: Dann genügt es, wenn gut jeder dritte Kauf aufgeht."));
            if (!itself) detail("Wenn nichts passiert", TradingText.roundEuro(outlook.still().amount()), "Ergebnis, wenn " + share + " bis zum Ende der Haltedauer dort bleibt, wo sie beim Einstieg steht.".replace("sie", pronoun(share)));
            detail("Gebühren", TradingText.money(outlook.costs()), outlook.costsAssumed() ? "Kauf und Verkauf zusammen, geschätzt nach dem üblichen Preis deiner Bank." : "Kauf und Verkauf zusammen, nach dem Preisverzeichnis deiner Bank.");
            if (!itself) {
                detail("Papier beim Einstieg", TradingText.money(new Money(outlook.buy(), "EUR")), "Was ein Stück kostet, wenn " + share + " am Einstieg steht.");
                detail("Papier am Stopp", TradingText.money(new Money(outlook.atStop(), "EUR")), "Was ein Stück noch bringt, wenn der Stopp greift.");
                detail("Papier am Ziel", TradingText.money(new Money(outlook.atTarget(), "EUR")), "Was ein Stück bringt, wenn das Ziel erreicht ist.");
            }
        }
        fillHints();
    }

    private static String pronoun(String share) {
        return share.startsWith("die ") ? "sie" : "er";
    }

    /** Nothing to calculate with, e.g. while the prices are being read. */
    void clear() {
        said = List.of();
        what.setText("–");
        what.setTooltip(null);
        stake.setText("");
        for (BigFigure figure : List.of(risk, chance, even)) figure.show("", "");
        details.getChildren().clear();
        fillHints();
        say("", false);
    }

    private void detail(String name, String value, String meaning) {
        int row = details.getRowCount();
        Label key = Terms.explain(new Label(name), name);
        key.getStyleClass().add("muted");
        key.setTooltip(PlanPriceField.tip(meaning));
        Label figure = new Label(value);
        figure.setTooltip(PlanPriceField.tip(meaning));
        GridPane.setHalignment(figure, javafx.geometry.HPos.RIGHT);
        GridPane.setHgrow(key, Priority.ALWAYS);
        figure.setMinWidth(Region.USE_PREF_SIZE);
        details.add(key, 0, row);
        details.add(figure, 1, row);
    }

    private void fillHints() {
        List<Node> lines = new ArrayList<>();
        boolean side = Boolean.TRUE.equals(beside);
        // Below the steps one line is all there is room for.
        for (PlanHints.Hint hint : said.stream().limit(side ? PlanHints.MOST : 1).toList()) {
            Label text = new Label(hint.text());
            text.setWrapText(side);
            text.setMinHeight(Region.USE_PREF_SIZE);
            text.setMinWidth(0);
            text.setTooltip(PlanPriceField.tip(hint.why()));
            Node mark = Icons.of(Icons.ALERT, 12);
            HBox line = new HBox(6, mark, text);
            line.setAlignment(Pos.TOP_LEFT);
            line.getStyleClass().addAll("plan-hint", hint.grave() ? "plan-hint-grave" : "plan-hint-note");
            lines.add(line);
        }
        hints.getChildren().setAll(lines);
        // In the strip a word about the last action takes their place for a moment, so that nothing moves.
        boolean seen = !lines.isEmpty() && (side || status.getText().isEmpty());
        hints.setManaged(seen);
        hints.setVisible(seen);
    }

    /** A word about the last action; empty takes it away. */
    void say(String text, boolean problem) {
        status.setText(text == null ? "" : text);
        status.getStyleClass().removeAll("plan-status-problem");
        if (problem) status.getStyleClass().add("plan-status-problem");
        boolean any = text != null && !text.isBlank();
        status.setVisible(any);
        status.setManaged(any);
        fillHints();
    }

    String said() {
        return status.getText();
    }

    private static String percent(double part) {
        return TradingText.wholePercent(part * 100);
    }

    private static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
