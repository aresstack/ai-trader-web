package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.insider.InsiderColumn;
import com.aresstack.aitrader.application.insider.InsiderDeal;
import com.aresstack.aitrader.application.insider.InsiderRow;
import com.aresstack.aitrader.application.insider.InsiderWords;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.toolwindow.Icons;
import javafx.beans.binding.DoubleBinding;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * One deal of an insider: whether shares were bought or sold, day, person, function, kind, number, price, sum and what the
 * price has done since. In a narrow window the most important of it stands in two lines, with the value the list is sorted
 * by at the end of the second one.
 */
final class InsiderLine extends Line {
    /** From this width on the columns stand beside each other. */
    static final double WIDE = 600;
    private static final double ROW = 30, TWO = 44, LINE = 18, APART = 10;
    private static final PseudoClass NARROW = PseudoClass.getPseudoClass("narrow");

    private static final int SIGN = 0, DAY = 1, PERSON = 2, FUNCTION = 3, KIND = 4, SHARES = 5, PRICE = 6, VALUE = 7, SINCE = 8, FOLD = 9;
    /** The same numbers with a word of their own, for a line without column names. */
    private static final int EACH = 10, COUNT = 11, MOVED = 12, NONE = -1;

    static ColumnPlan columns() {
        return new ColumnPlan(PERSON, ColumnPlan.Column.words(0, 16, 16), ColumnPlan.Column.words(0, 54, 84), ColumnPlan.Column.words(0, 120, 420), ColumnPlan.Column.words(4, 70, 280),
                ColumnPlan.Column.words(0, 60, 190), ColumnPlan.Column.numbers(3, 44, 130), ColumnPlan.Column.numbers(2, 60, 140), ColumnPlan.Column.numbers(0, 60, 150),
                ColumnPlan.Column.numbers(1, 54, 110), ColumnPlan.Column.words(0, 16, 16));
    }

    private final DoubleBinding two = height(TWO, 2 * LINE + 2);
    private final Supplier<InsiderColumn> sorted;
    private final Label since = Bits.move(null), moved = Bits.move(null);
    private InsiderRow shown;
    private Tooltip tooltip;

    /** @param sorted the column the list is sorted by right now */
    InsiderLine(ColumnPlan plan, Supplier<InsiderColumn> sorted, InsiderRow row, LocalDate today) {
        super(plan, ROW);
        this.sorted = sorted;
        getStyleClass().add("insider-line");
        show(row, today);
    }

    void show(InsiderRow row, LocalDate today) {
        if (row.equals(shown)) return;
        boolean same = shown != null && shown.deal().equals(row.deal()) && shown.ahead() == row.ahead();
        shown = row;
        Bits.move(since, row.since());
        Bits.move(moved, row.since());
        if (same) {
            // Only the price has moved, as it does all the time.
            requestLayout();
            return;
        }
        InsiderDeal deal = row.deal();
        String currency = deal.line().currency(), function = InsiderWords.function(deal.line().role()), count = count(deal.shares());
        Region fold = (Region) Icons.of(Icons.CHEVRON_DOWN, 14);
        fold.getStyleClass().add("fold-mark");
        cells(List.of(new DealSign(deal), Bits.whole(BriefingText.shortDay(deal.day()), "day"), Bits.text(InsiderWords.person(deal.line().person()), "list-name"),
                function.isEmpty() ? known("", "") : Bits.text(function, "function"), Bits.whole(InsiderWords.kind(deal.line()), "kind"), known(count, "list-figure"),
                known(BriefingText.price(deal.price(), currency), "list-figure"), known(sum(deal.value(), currency), "figure-strong"), since, fold,
                Bits.whole("je " + BriefingText.price(deal.price(), currency), "second-figure"), Bits.whole(count + " Stück", "second-figure"),
                Bits.line(4, Bits.whole("seitdem", "second-figure"), moved)));
        getStyleClass().remove("aside");
        // What was neither bought nor sold steps back.
        if (!deal.purchase() && !deal.sale() && !row.ahead()) getStyleClass().add("aside");
        if (tooltip != null) Tooltip.uninstall(this, tooltip);
        tooltip = Bits.tooltip(told(row, today));
        Tooltip.install(this, tooltip);
    }

    /** Where a column stands in this line. */
    Node cell(InsiderColumn column) {
        List<Node> cells = cells();
        return switch (column) {
            case DATE -> cells.get(DAY);
            case PERSON -> cells.get(PERSON);
            case FUNCTION -> cells.get(FUNCTION);
            case KIND -> cells.get(KIND);
            case SHARES -> cells.get(cells.get(COUNT).isVisible() ? COUNT : SHARES);
            case PRICE -> cells.get(cells.get(EACH).isVisible() ? EACH : PRICE);
            case VALUE -> cells.get(VALUE);
            case SINCE -> cells.get(cells.get(MOVED).isVisible() ? MOVED : SINCE);
        };
    }

    private static Label known(String text, String style) {
        return text.isEmpty() ? Bits.whole("–", "missing") : Bits.whole(text, style);
    }

    // ── Words ─────────────────────────────────────────────────

    static String count(BigDecimal shares) {
        return shares == null ? "" : BriefingText.number(shares, shares.abs().compareTo(BigDecimal.valueOf(100)) < 0 ? 2 : 0);
    }

    /** A sum in whole units; empty when nothing was paid or nobody says what. */
    static String sum(BigDecimal value, String currency) {
        if (value == null || value.signum() == 0) return "";
        return BriefingText.money(value.abs().compareTo(BigDecimal.valueOf(100)) < 0 ? value : value.setScale(0, RoundingMode.HALF_UP), currency);
    }

    /** What it was about, e.g. "500 Aktien zu je 45,10 $, zusammen 22.550 $"; empty when the report does not say. */
    static String amount(InsiderDeal deal) {
        String currency = deal.line().currency(), sum = sum(deal.value(), currency);
        if (deal.shares() == null) return sum;
        boolean one = deal.shares().compareTo(BigDecimal.ONE) == 0;
        String shares = count(deal.shares()) + (deal.line().derivative() ? one ? " Option" : " Optionen" : one ? " Aktie" : " Aktien");
        if (deal.type() == InsiderTransactionType.PLANNED_SALE) return shares + (sum.isEmpty() ? "" : " im Wert von " + sum);
        String price = deal.price() == null ? "" : (deal.parts().size() > 1 ? " zu durchschnittlich " : " zu je ") + BriefingText.price(deal.price(), currency);
        return shares + price + (sum.isEmpty() || one ? "" : ", zusammen " + sum);
    }

    /** What happened when, e.g. "Kauf am 26. Februar, gemeldet am 28. Februar". */
    static String when(InsiderDeal deal, LocalDate today) {
        String kind = InsiderWords.kind(deal.line()), day = BriefingText.day(deal.day(), today), reported = BriefingText.day(deal.reported(), today);
        if (deal.type() == InsiderTransactionType.PLANNED_SALE) return kind + " am " + reported + (deal.day().isAfter(deal.reported()) ? ", geplant für den " + day : "");
        return kind + " am " + day + (reported.equals(day) ? "" : ", gemeldet am " + reported);
    }

    static String who(InsiderDeal deal) {
        String function = InsiderWords.function(deal.line().role());
        return InsiderWords.person(deal.line().person()) + (function.isEmpty() ? "" : ", " + function);
    }

    /** What the line has no room for. */
    static String told(InsiderRow row, LocalDate today) {
        List<String> lines = new ArrayList<>(List.of(when(row.deal(), today), who(row.deal())));
        String amount = amount(row.deal());
        if (!amount.isEmpty()) lines.add(amount);
        return String.join("\n", lines);
    }

    /** The whole line in one sentence, for an advisor. */
    static String spoken(InsiderRow row, LocalDate today) {
        String amount = amount(row.deal());
        return who(row.deal()) + ": " + when(row.deal(), today) + (amount.isEmpty() ? "" : ", " + amount)
                + (row.since() == null ? "" : ", Kurs seitdem " + BriefingText.signed(row.since()));
    }

    // ── Layout ────────────────────────────────────────────────

    @Override protected double computePrefHeight(double width) {
        double wide = width < 0 ? getWidth() : width;
        return wide - snappedLeftInset() - snappedRightInset() >= WIDE ? super.computePrefHeight(width) : snappedTopInset() + two.get() + snappedBottomInset();
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), top = snappedTopInset(), wide = getWidth() - left - snappedRightInset(), tall = getHeight() - top - snappedBottomInset();
        pseudoClassStateChanged(NARROW, wide < WIDE);
        if (wide >= WIDE) {
            super.layoutChildren();
            return;
        }
        List<Node> cells = cells();
        for (Node cell : cells) cell.setVisible(false);
        double first = top + (tall - 2 * LINE) / 2, second = first + LINE, words = left + DealSign.SIZE + 10, end = left + wide;
        put(SIGN, left, first, DealSign.SIZE, HPos.LEFT);
        int above = above(), below = below(above);
        double sum = width(above);
        put(above, end - sum, first, sum, HPos.RIGHT);
        put(PERSON, words, first, Math.max(20, Math.min(width(PERSON), end - sum - (sum > 0 ? APART : 0) - words)), HPos.LEFT);
        double day = width(DAY), kind = width(KIND), figure = width(below);
        if (words + day + APART + kind + APART + figure > end) below = NONE;
        double until = below == NONE ? end : end - figure - APART;
        put(below, end - figure, second, figure, HPos.RIGHT);
        put(DAY, words, second, day, HPos.LEFT);
        double x = words + day + APART;
        put(KIND, x, second, Math.max(0, Math.min(kind, until - x)), HPos.LEFT);
        x += kind + APART;
        // The function is said whole or not at all.
        if (!InsiderWords.function(shown.deal().line().role()).isEmpty() && x + width(FUNCTION) <= until) put(FUNCTION, x, second, width(FUNCTION), HPos.LEFT);
    }

    private double width(int cell) {
        return cell == NONE ? 0 : Math.ceil(cells().get(cell).prefWidth(-1));
    }

    private void put(int cell, double x, double y, double width, HPos side) {
        if (cell == NONE) return;
        Node node = cells().get(cell);
        node.setVisible(true);
        layoutInArea(node, x, y, width, LINE, 0, side, VPos.CENTER);
    }

    /** The number at the end of the first line. */
    private int above() {
        InsiderDeal deal = shown.deal();
        return deal.value() != null && deal.value().signum() > 0 ? VALUE : deal.shares() != null ? COUNT : NONE;
    }

    /** The number below it: what the list is sorted by, otherwise the price. */
    private int below(int above) {
        InsiderDeal deal = shown.deal();
        int wanted = switch (sorted.get()) {
            case SHARES -> deal.shares() == null ? NONE : COUNT;
            case SINCE -> shown.since() == null ? NONE : MOVED;
            default -> deal.price() == null ? NONE : EACH;
        };
        return wanted == above ? NONE : wanted;
    }
}
