package demo.ui.fx.practice;

import com.aresstack.aitrader.application.practice.PracticeReport;
import demo.ui.fx.account.CourseView;
import demo.ui.fx.account.NamedAmount;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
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
 * the money a purchase can use, and the course of its value over the days. It wraps in a narrow window.
 */
public final class PracticeStrip extends VBox {
    /** What the figures at the head of the depot are called together, in an account of the bank as in this one. */
    public static final String NAME = "Depot in Zahlen";
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd.MM., HH:mm", Locale.GERMANY);
    /** From this width on the course of the account stands beside all figures. */
    private static final double WIDE = 620;
    /** Below this height only what matters most is said, so the positions keep their room. */
    private static final double LOW = 360;
    /** Prices older than this are said to be old. */
    private static final Duration OLD = Duration.ofMinutes(30);

    private final NamedAmount total = new NamedAmount("Gesamtwert", "practice-total", "Guthaben und Positionen zusammen. Die Positionen zählen zum Geldkurs,\nalso mit dem, was ein Verkauf jetzt brächte.");
    private final NamedAmount today = new NamedAmount("Heute", "practice-today", "Veränderung seit dem Ende des vorigen Tages, nach Gebühren.");
    private final NamedAmount result = new NamedAmount("Seit Beginn", "practice-result", "Gesamtwert gegenüber dem Startguthaben, nach Gebühren.");
    private final NamedAmount open = new NamedAmount("Offen", "practice-open", "Gewinn oder Verlust der Werte, die noch im Depot sind.");
    private final NamedAmount realised = new NamedAmount("Realisiert", "practice-realised", "Gewinn oder Verlust aus allem, was verkauft ist, dazu Dividenden.");
    private final NamedAmount cash = new NamedAmount("Verfügbar", "practice-cash", "");
    private final CourseView curve = new CourseView();
    private final StackPane curveBox = new StackPane(curve);
    private final Label asOf = new Label();
    private final FlowPane figures = new FlowPane(16, 4);
    private BigDecimal start = BigDecimal.ZERO;
    private Boolean wide;
    private Boolean low;

    public PracticeStrip() {
        getStyleClass().add("practice-strip");
        setAccessibleText(NAME);
        setPadding(new Insets(4, 6, 6, 6));
        setSpacing(4);
        total.large();
        curveBox.setMinWidth(0);
        curveBox.setAlignment(Pos.CENTER_RIGHT);
        HBox.setHgrow(curveBox, Priority.ALWAYS);
        asOf.setId("practice-as-of");
        asOf.getStyleClass().add("caption");
        asOf.managedProperty().bind(asOf.visibleProperty());
        managedProperty().bind(visibleProperty());
        setVisible(false);
        fit(0, LOW);
    }

    /** Arrange the figures for a depot window of this size. Not to be called while it is laid out. */
    public void fit(double width, double height) {
        boolean nowWide = width >= WIDE, nowLow = !nowWide && height < LOW;
        if (wide != null && wide == nowWide && low == nowLow) return;
        wide = nowWide;
        low = nowLow;
        figures.getChildren().setAll(nowLow ? List.of(today) : List.of(today, result, open, realised, cash));
        curve.setPrefSize(170, nowWide ? 74 : 44);
        if (nowWide) {
            figures.setPrefWrapLength(520);
            HBox row = new HBox(24, new VBox(4, total, figures), curveBox);
            row.setAlignment(Pos.CENTER_LEFT);
            getChildren().setAll(row, asOf);
        } else {
            figures.setPrefWrapLength(200);
            HBox top = new HBox(12, total, curveBox);
            top.setAlignment(Pos.CENTER_LEFT);
            getChildren().setAll(top, figures, asOf);
        }
    }

    private static void result(NamedAmount figure, BigDecimal amount, BigDecimal percent) {
        figure.show(PracticeWords.signed(amount) + (percent == null ? "" : " (" + PracticeWords.percent(percent) + ")"), amount == null ? 0 : amount.signum());
    }

    /** The course of the account, whose owner draws it. */
    public CourseView course() {
        return curve;
    }

    /** What the course contains, for its tooltip. */
    public String about() {
        return "Guthaben und Werte zusammen, gegenüber dem Startguthaben von " + PracticeWords.euros(start) + ".";
    }

    /** What the exchange rates made of the open result, as a sentence; empty when there is nothing to say. */
    public void currency(String text) {
        open.note(text);
    }

    /** @param report how the account stands; null hides the strip */
    public void show(PracticeReport report, Instant now) {
        setVisible(report != null);
        if (report == null) return;
        total.show(PracticeWords.euros(report.total()));
        result(today, report.todayResult(), report.todayPercent());
        result(result, report.result(), report.resultPercent());
        result(open, report.openResult(), null);
        result(realised, report.realisedResult(), null);
        cash.show(PracticeWords.euros(report.available()));
        cash.note("Geld, das für Käufe frei ist." + PracticeWords.reserved(report));
        start = report.startCapital();
        boolean old = report.pricesAsOf() != null && Duration.between(report.pricesAsOf(), now).compareTo(OLD) > 0;
        asOf.setVisible(old);
        if (old) asOf.setText("Kurse von " + MOMENT.format(report.pricesAsOf().atZone(ZoneId.systemDefault())) + " Uhr");
    }
}
