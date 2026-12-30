package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.analysts.RatingColumn;
import com.aresstack.aitrader.application.analysts.RatingRow;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.Trend;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.toolwindow.Icons;
import javafx.beans.binding.DoubleBinding;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * One rating: the advice as an arrow, day, house, advice in words, price target, how far it is from today's price and
 * how often the house was right. In a narrow window the same stands in two lines without the words.
 */
final class RatingLine extends Line {
    /** From this width on all columns stand beside each other. */
    static final double WIDE = 600;
    private static final double ROW = 30, TWO = 44, LINE = 18;
    private static final PseudoClass NARROW = PseudoClass.getPseudoClass("narrow");

    private static final int ARROW = 0, DAY = 1, HOUSE = 2, ADVICE = 3, TARGET = 4, DISTANCE = 5, RATE = 6, FOLD = 7;

    static ColumnPlan columns() {
        return new ColumnPlan(HOUSE, ColumnPlan.Column.words(0, 16, 16), ColumnPlan.Column.words(0, 54, 84), ColumnPlan.Column.words(0, 110, 420), ColumnPlan.Column.words(4, 56, 120),
                ColumnPlan.Column.numbers(0, 70, 150), ColumnPlan.Column.numbers(1, 52, 110), ColumnPlan.Column.numbers(2, 70, 150), ColumnPlan.Column.words(0, 16, 16));
    }

    private final DoubleBinding two = height(TWO, 2 * LINE + 2);
    private RatingRow shown;
    private Tooltip tooltip;

    /** @param currency the one the target is told in; a target that could not be converted names its own */
    RatingLine(ColumnPlan plan, RatingRow row, String currency, LocalDate today) {
        super(plan, ROW);
        getStyleClass().add("rating-line");
        show(row, currency, today);
    }

    void show(RatingRow row, String currency, LocalDate today) {
        if (row.equals(shown)) return;
        shown = row;
        AnalystRating rating = row.rating();
        Label day = known(BriefingText.shortDay(rating.date()), "day"), house = Bits.text(rating.house().isBlank() ? "Unbekannt" : rating.house(), "list-name");
        Label advice = known(advice(rating), "list-figure"), distance = known(row.distance() == null ? "" : BriefingText.signed(row.distance()), "list-figure");
        String price = row.target() == null ? BriefingText.price(rating.targetPrice(), rating.currency()) : BriefingText.price(row.target(), currency);
        HBox aim = Bits.line(4, known(price, "figure-strong"));
        aim.setAlignment(Pos.CENTER_RIGHT);
        // Every target keeps the room for the sign, so that the numbers stand below each other.
        Label moved = Bits.whole(rating.targetTrend() == Trend.UP ? "▲" : rating.targetTrend() == Trend.DOWN ? "▼" : "", "target-trend");
        moved.setMinWidth(10);
        moved.setPrefWidth(10);
        aim.getChildren().add(moved);
        HBox rate = Bits.line(5, known(row.house().hitRate() == null ? "" : BriefingText.number(row.house().hitRate(), 0) + " %", "list-figure"));
        rate.setAlignment(Pos.CENTER_RIGHT);
        if (row.house().forecasts() != null) rate.getChildren().add(Bits.whole("von " + BriefingText.number(row.house().forecasts(), 0), "tick"));
        Region fold = (Region) Icons.of(Icons.CHEVRON_DOWN, 14);
        fold.getStyleClass().add("fold-mark");
        cells(List.of(new Verdict(rating.recommendation()), day, house, advice, aim, distance, rate, fold));
        getStyleClass().remove("pale");
        if (row.pale()) getStyleClass().add("pale");
        if (tooltip != null) Tooltip.uninstall(this, tooltip);
        tooltip = Bits.tooltip(told(row, currency, today));
        Tooltip.install(this, tooltip);
    }

    /** Where a column stands in this line; the advice is its arrow as long as there is no room for the word. */
    Node cell(RatingColumn column) {
        List<Node> cells = cells();
        return switch (column) {
            case DATE -> cells.get(DAY);
            case HOUSE -> cells.get(HOUSE);
            case ADVICE -> cells.get(cells.get(ADVICE).isVisible() ? ADVICE : ARROW);
            case TARGET -> cells.get(TARGET);
            case DISTANCE -> cells.get(DISTANCE);
            case HIT_RATE -> cells.get(RATE);
        };
    }

    /** The advice in the user's words; a wording that is none of the three stays as it is. */
    static String advice(AnalystRating rating) {
        return rating.recommendation() == Recommendation.OTHER ? rating.rawRecommendation() : rating.recommendation().label();
    }

    private static Label known(String text, String style) {
        return text.isEmpty() ? Bits.whole("–", "missing") : Bits.whole(text, style);
    }

    /** What the line has no room for. */
    static String told(RatingRow row, String currency, LocalDate today) {
        AnalystRating rating = row.rating();
        List<String> lines = new ArrayList<>();
        if (row.pale()) lines.add(row.doubt() + ". Deshalb blasser.");
        if (rating.date() != null) lines.add(when(rating, today));
        String advice = advice(rating);
        lines.add((advice.isEmpty() ? "Ohne Urteil" : advice) + (wording(rating).isEmpty() ? "" : ", im Original „" + wording(rating) + "“") + before(rating));
        String target = target(row, currency);
        if (!target.isEmpty()) lines.add("Kursziel " + target);
        if (!row.gap().isEmpty()) lines.add(row.gap());
        return String.join("\n", lines);
    }

    /** The whole line in one sentence, for an advisor. */
    static String spoken(RatingRow row, String currency) {
        AnalystRating rating = row.rating();
        List<String> parts = new ArrayList<>();
        parts.add(advice(rating).isEmpty() ? "ohne Urteil" : advice(rating));
        String target = target(row, currency);
        parts.add(target.isEmpty() ? "kein Kursziel" : "Kursziel " + target);
        if (row.distance() != null) parts.add(BriefingText.signed(row.distance()) + " vom Kurs heute");
        HouseRecord house = row.house();
        if (house.hitRate() != null) parts.add("Trefferquote " + BriefingText.number(house.hitRate(), 0) + " %" + (house.forecasts() == null ? "" : " von " + BriefingText.number(house.forecasts(), 0) + " Prognosen"));
        if (row.pale()) parts.add("blasser: " + row.doubt());
        return (rating.house().isBlank() ? "Unbekannt" : rating.house()) + (rating.date() == null ? "" : ", " + BriefingText.shortDay(rating.date())) + ": " + String.join(", ", parts);
    }

    static String when(AnalystRating rating, LocalDate today) {
        return BriefingText.day(rating.date(), today) + (rating.time() == null ? "" : ", " + rating.time().toString().substring(0, 5) + " Uhr");
    }

    /** The bank's own word for its advice, when it is another one. */
    static String wording(AnalystRating rating) {
        String raw = rating.rawRecommendation().strip();
        return raw.isEmpty() || raw.equalsIgnoreCase(advice(rating)) ? "" : raw;
    }

    static String before(AnalystRating rating) {
        return switch (rating.ratingTrend()) {
            case SAME -> ", unverändert";
            case NEW -> ", zum ersten Mal";
            case UP -> rating.previous() == null ? ", hochgestuft" : ", vorher " + rating.previous().label();
            case DOWN -> rating.previous() == null ? ", herabgestuft" : ", vorher " + rating.previous().label();
            case UNKNOWN -> "";
        };
    }

    /** The target as the bank names it, and the one before; empty without one. */
    static String target(RatingRow row, String currency) {
        AnalystRating rating = row.rating();
        if (rating.targetPrice() == null) return "";
        String text = BriefingText.price(rating.targetPrice(), rating.currency());
        boolean converted = row.target() != null && row.target().compareTo(rating.targetPrice()) != 0;
        if (converted) text += ", umgerechnet " + BriefingText.price(row.target(), currency);
        return text + switch (rating.targetTrend()) {
            case SAME -> ", unverändert";
            case UP -> rating.previousTarget() == null ? ", angehoben" : ", angehoben von " + BriefingText.price(rating.previousTarget(), rating.currency());
            case DOWN -> rating.previousTarget() == null ? ", gesenkt" : ", gesenkt von " + BriefingText.price(rating.previousTarget(), rating.currency());
            default -> "";
        };
    }

    // ── Layout ────────────────────────────────────────────────

    @Override protected double computePrefHeight(double width) {
        double wide = width < 0 ? getWidth() : width;
        return wide - snappedLeftInset() - snappedRightInset() >= WIDE ? super.computePrefHeight(width) : snappedTopInset() + two.get() + snappedBottomInset();
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), top = snappedTopInset(), wide = getWidth() - left - snappedRightInset(), tall = getHeight() - top - snappedBottomInset();
        List<Node> cells = cells();
        pseudoClassStateChanged(NARROW, wide < WIDE);
        if (wide >= WIDE) {
            super.layoutChildren();
            return;
        }
        for (Node cell : cells) cell.setVisible(true);
        cells.get(ADVICE).setVisible(false);
        cells.get(FOLD).setVisible(false);
        double first = top + (tall - 2 * LINE) / 2, second = first + LINE, words = left + 16 + 8, end = left + wide;
        layoutInArea(cells.get(ARROW), left, first, 16, LINE, 0, HPos.LEFT, VPos.CENTER);
        double aim = Math.ceil(cells.get(TARGET).prefWidth(-1)), distance = Math.ceil(cells.get(DISTANCE).prefWidth(-1)), day = Math.ceil(cells.get(DAY).prefWidth(-1));
        layoutInArea(cells.get(TARGET), end - aim, first, aim, LINE, 0, HPos.RIGHT, VPos.CENTER);
        layoutInArea(cells.get(HOUSE), words, first, Math.max(20, end - aim - 10 - words), LINE, 0, HPos.LEFT, VPos.CENTER);
        layoutInArea(cells.get(DAY), words, second, day, LINE, 0, HPos.LEFT, VPos.CENTER);
        // The distance stands below the number of the target, not below its sign.
        layoutInArea(cells.get(DISTANCE), end - 14 - distance, second, distance, LINE, 0, HPos.RIGHT, VPos.CENTER);
        double from = words + day + 14, rate = Math.ceil(cells.get(RATE).prefWidth(-1));
        cells.get(RATE).setVisible(shown.house().counted() && from + rate + 10 <= end - 14 - distance);
        layoutInArea(cells.get(RATE), from, second, rate, LINE, 0, HPos.LEFT, VPos.CENTER);
    }
}
