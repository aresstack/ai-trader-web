package demo.ui.fx.practice;

import com.aresstack.aitrader.application.practice.PracticeReport;
import com.aresstack.aitrader.domain.practice.PracticeDay;
import demo.ui.fx.ui.Sparkline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * How the chosen practice account stands: what it is worth, what today and the whole time brought,
 * the money that is left, and the course of its value over the days. It wraps in a narrow window.
 */
public final class PracticeStrip extends VBox {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd.MM., HH:mm", Locale.GERMANY);
    /** Prices older than this are said to be old. */
    private static final Duration OLD = Duration.ofMinutes(30);

    /** One figure under its name. */
    private static final class Figure extends VBox {
        private final Label value = new Label("–");
        private final Tooltip tooltip;
        private final String explanation;

        Figure(String name, String id, String explanation) {
            this.explanation = explanation;
            Label caption = new Label(name);
            caption.getStyleClass().add("caption");
            value.setId(id);
            value.getStyleClass().add("practice-figure");
            value.setMinWidth(Region.USE_PREF_SIZE);
            caption.setMinWidth(Region.USE_PREF_SIZE);
            getChildren().setAll(caption, value);
            tooltip = new Tooltip(explanation);
            Tooltip.install(this, tooltip);
        }

        /** What there is to say about the present figure, below what it means; empty for nothing. */
        void note(String text) {
            tooltip.setText(text.isEmpty() ? explanation : explanation + "\n" + text);
        }

        void plain(BigDecimal amount) {
            value.setText(PracticeWords.euros(amount));
        }

        /** Green or red only by what the prices made of the money. */
        void result(BigDecimal amount, BigDecimal percent) {
            value.setText(PracticeWords.signed(amount) + (percent == null ? "" : " (" + PracticeWords.percent(percent) + ")"));
            value.getStyleClass().removeAll("price-up", "price-down");
            if (amount != null && amount.signum() != 0) value.getStyleClass().add(amount.signum() > 0 ? "price-up" : "price-down");
        }
    }

    private final Figure total = new Figure("Gesamtwert", "practice-total", "Guthaben und Positionen zusammen. Die Positionen zählen zum Geldkurs,\nalso mit dem, was ein Verkauf jetzt brächte.");
    private final Figure today = new Figure("Heute", "practice-today", "Veränderung seit dem Ende des vorigen Tages, nach Gebühren.");
    private final Figure result = new Figure("Seit Beginn", "practice-result", "Gesamtwert gegenüber dem Startguthaben, nach Gebühren.");
    private final Figure open = new Figure("Offen", "practice-open", "Gewinn oder Verlust der Werte, die noch im Depot sind.");
    private final Figure realised = new Figure("Realisiert", "practice-realised", "Gewinn oder Verlust aus allem, was verkauft ist, dazu Dividenden.");
    private final Figure cash = new Figure("Guthaben", "practice-cash", "");
    private final Tooltip cashNote = new Tooltip();
    private final Sparkline curve = new Sparkline();
    private final StackPane curveBox = new StackPane(curve);
    private final Tooltip curveNote = new Tooltip();
    private final Label asOf = new Label();

    public PracticeStrip() {
        getStyleClass().add("practice-strip");
        setPadding(new Insets(4, 6, 6, 6));
        setSpacing(4);
        total.value.getStyleClass().add("practice-total");
        curve.setId("practice-curve");
        curve.setPrefSize(150, 34);
        curveBox.setMinWidth(0);
        curveBox.setAlignment(Pos.CENTER_RIGHT);
        HBox.setHgrow(curveBox, Priority.ALWAYS);
        Tooltip.install(curveBox, curveNote);
        Tooltip.install(cash, cashNote);
        HBox top = new HBox(12, total, curveBox);
        top.setAlignment(Pos.CENTER_LEFT);
        FlowPane figures = new FlowPane(16, 4, today, result, open, realised, cash);
        asOf.setId("practice-as-of");
        asOf.getStyleClass().add("caption");
        asOf.managedProperty().bind(asOf.visibleProperty());
        getChildren().setAll(top, figures, asOf);
        managedProperty().bind(visibleProperty());
        setVisible(false);
    }

    /** What the exchange rates made of the open result, as a sentence; empty when there is nothing to say. */
    public void currency(String text) {
        open.note(text);
    }

    /** @param report how the account stands; null hides the strip */
    public void show(PracticeReport report, Instant now) {
        setVisible(report != null);
        if (report == null) return;
        total.plain(report.total());
        today.result(report.todayResult(), report.todayPercent());
        result.result(report.result(), report.resultPercent());
        open.result(report.openResult(), null);
        realised.result(report.realisedResult(), null);
        cash.plain(report.cash());
        cashNote.setText(report.reserved().signum() == 0 ? "Geld, das für Käufe frei ist."
                : PracticeWords.euros(report.available()) + " sind frei, " + PracticeWords.euros(report.reserved()) + " halten offene Kauforders fest.");
        List<PracticeDay> days = report.days();
        boolean drawn = days.size() > 1;
        curveBox.setVisible(drawn);
        if (drawn) {
            curve.show(days.stream().map(PracticeDay::value).toList(), report.startCapital());
            curveNote.setText("Gesamtwert seit " + DAY.format(days.getFirst().day()) + ", die Linie ist das Startguthaben ("
                    + PracticeWords.euros(report.startCapital()) + ").");
        }
        boolean old = report.pricesAsOf() != null && Duration.between(report.pricesAsOf(), now).compareTo(OLD) > 0;
        asOf.setVisible(old);
        if (old) asOf.setText("Kurse von " + MOMENT.format(report.pricesAsOf().atZone(ZoneId.systemDefault())) + " Uhr");
    }
}
