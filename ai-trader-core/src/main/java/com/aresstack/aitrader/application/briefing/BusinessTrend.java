package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * How a company's business developed over the last reported years: what it takes in, what is left, how
 * much of a euro is left, and what it owes. Reported years only; an estimate is never shown as a fact.
 * A company that has not reported a whole year so far shows its newest quarter beside the same one a year before.
 *
 * @param rows   the rows that can be shown, in reading order
 * @param answer the short answer to "Läuft das Geschäft?"
 * @param lately how the newest quarter went, as long as no whole year has been reported since
 */
public record BusinessTrend(List<Row> rows, String answer, Lately lately) {
    static final int YEARS = 5;
    /** By so many percent sales or profit of one quarter have to differ from the year before to be more than chance. */
    private static final double SALES_TURN = 3, PROFIT_TURN = 10;

    /**
     * The newest quarter beside the same one a year before.
     *
     * @param text    e.g. "Letztes Quartal: Umsatz +8,1 %, Gewinn −3 % zum Vorjahr"; empty when nobody reports quarters
     * @param numbers the values behind it, one line each
     * @param turn    what is no longer as in the years before, e.g. "weniger Gewinn"; empty when the quarter goes on like them
     * @param better  whether that is good news
     */
    public record Lately(String text, String numbers, String turn, boolean better) {
        static final Lately NONE = new Lately("", "", "", false);

        public boolean isEmpty() {
            return text.isEmpty();
        }
    }

    public enum Kind {
        REVENUE("Umsatz", CompanyFigure.REVENUE),
        PROFIT("Gewinn", CompanyFigure.NET_INCOME),
        MARGIN("Marge", null),
        DEBT("Schulden", CompanyFigure.DEBT);

        private final String label;
        private final CompanyFigure figure;

        Kind(String label, CompanyFigure figure) {
            this.label = label;
            this.figure = figure;
        }

        public String label() {
            return label;
        }

        public String explanation() {
            return this == MARGIN ? "Wie viel von jedem eingenommenen Euro als Gewinn übrig bleibt. 10 % heißt: 10 Cent je Euro Umsatz."
                    : figure.explanation();
        }
    }

    /** Where a row is heading, seen over all its years. */
    public enum Direction {
        STRONG_UP, UP, FLAT, DOWN, UNKNOWN
    }

    /**
     * One value of one fiscal year or quarter; money in base units, the margin in percent.
     *
     * @param time e.g. "2025" or "Q3 2026"
     */
    public record Bar(String time, BigDecimal value) {
        /** The time as a sentence names it: "2025" or "im 3. Quartal 2026". */
        public String when() {
            return time.startsWith("Q") ? "im " + time.charAt(1) + ". Quartal" + time.substring(2) : time;
        }
    }

    /**
     * @param unit      currency code, or "%" for the margin
     * @param direction where the row is heading
     * @param word      the direction in words, e.g. "wächst kräftig"
     */
    public record Row(Kind kind, String unit, List<Bar> bars, Direction direction, String word) {
        public Row {
            bars = List.copyOf(bars);
        }

        public Bar last() {
            return bars.getLast();
        }

        /** The newest value as it is said, e.g. "12,4 Mrd. $" or "18 %". */
        public String value() {
            return text(last().value());
        }

        public String text(BigDecimal value) {
            return unit.equals("%") ? BriefingText.percent(value.doubleValue()) : BriefingText.money(value, unit);
        }

        /** Change against the year before, e.g. "+8 % zum Vorjahr"; empty when it cannot be said. */
        public String change() {
            if (bars.size() < 2 || kind == Kind.MARGIN) return "";
            BigDecimal before = bars.get(bars.size() - 2).value();
            if (before.signum() <= 0 || last().value().signum() < 0) return "";
            return BriefingText.signed((last().value().doubleValue() / before.doubleValue() - 1) * 100) + " zum Vorjahr";
        }
    }

    public BusinessTrend {
        rows = rows == null ? List.of() : List.copyOf(rows);
        answer = answer == null ? "" : answer;
        lately = lately == null ? Lately.NONE : lately;
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    public Optional<Row> row(Kind kind) {
        return rows.stream().filter(row -> row.kind() == kind).findFirst();
    }

    /** Whether there are only quarters to show. */
    public boolean quarters() {
        return !rows.isEmpty() && rows.getFirst().last().time().startsWith("Q");
    }

    public static BusinessTrend of(CompanyFigures figures) {
        return figures.lastQuarter().map(quarter -> of(quarter.figures(), quarter.name())).orElseGet(() -> of(figures, ""));
    }

    /** @param quarter the name of the quarter these years stand for; empty for whole years */
    private static BusinessTrend of(CompanyFigures figures, String quarter) {
        List<CompanyFigures.Year> revenue = recent(figures.reported(CompanyFigure.REVENUE));
        List<CompanyFigures.Year> profit = recent(figures.reported(CompanyFigure.NET_INCOME));
        List<CompanyFigures.Year> debt = recent(figures.debt());
        List<Row> rows = new ArrayList<>();
        if (!revenue.isEmpty()) {
            Direction direction = growth(revenue, 3, 10);
            rows.add(new Row(Kind.REVENUE, currency(revenue), bars(revenue, quarter), direction, switch (direction) {
                case STRONG_UP -> "wächst kräftig";
                case UP -> "wächst";
                case FLAT -> "steht";
                case DOWN -> "schrumpft";
                case UNKNOWN -> "";
            }));
        }
        if (!profit.isEmpty()) rows.add(new Row(Kind.PROFIT, currency(profit), bars(profit, quarter), profitDirection(profit), profitWord(profit, quarter)));
        List<Bar> margins = bars(margins(revenue, profit), quarter);
        if (!margins.isEmpty()) rows.add(new Row(Kind.MARGIN, "%", margins, marginDirection(margins), marginWord(margins.getLast().value().doubleValue())));
        if (!debt.isEmpty()) rows.add(new Row(Kind.DEBT, currency(debt), bars(debt, quarter), growth(debt, 5, 25), debtWord(figures, debt.getLast(), profit, quarter)));
        String answer = answer(rows);
        if (!quarter.isEmpty()) return new BusinessTrend(rows, answer.isEmpty() ? answer : "Letztes Quartal: " + finding(answer), Lately.NONE);
        Lately lately = figures.lately().map(newest -> lately(newest, rows)).orElse(Lately.NONE);
        return new BusinessTrend(rows, answer.isEmpty() || lately.turn().isEmpty() ? answer : finding(answer) + (answer.contains("aber") ? ", zuletzt " : ", zuletzt aber ") + lately.turn(), lately);
    }

    // ── The newest quarter ────────────────────────────────────

    /** What a figure was in one quarter and in the same one a year before. */
    private record Pair(CompanyFigures.Year before, CompanyFigures.Year now) {
        static Pair of(CompanyFigures figures, CompanyFigure figure) {
            List<CompanyFigures.Year> both = figures.reported(figure);
            return both.size() == 2 ? new Pair(both.getFirst(), both.getLast()) : null;
        }

        /** In percent; NaN where a loss makes that meaningless. */
        double change() {
            return before.value().signum() <= 0 || now.value().signum() < 0 ? Double.NaN : (now.value().doubleValue() / before.value().doubleValue() - 1) * 100;
        }

        boolean loss() {
            return now.value().signum() <= 0;
        }

        String numbers(String name) {
            String currency = CompanyFigures.currency(now.unit());
            return name + " " + BriefingText.money(now.value(), currency) + ", ein Jahr davor " + BriefingText.money(before.value(), currency);
        }
    }

    private static Lately lately(CompanyFigures.Quarter quarter, List<Row> years) {
        Pair sales = Pair.of(quarter.figures(), CompanyFigure.REVENUE), profit = Pair.of(quarter.figures(), CompanyFigure.NET_INCOME);
        if (sales == null && profit == null) return Lately.NONE;
        List<String> compared = new ArrayList<>(), numbers = new ArrayList<>();
        numbers.add(FigureTable.quarter(quarter.name() + " " + (sales == null ? profit : sales).now().year()));
        String told = "";
        if (sales != null) {
            numbers.add(sales.numbers("Umsatz"));
            if (!Double.isNaN(sales.change())) compared.add("Umsatz " + BriefingText.signed(sales.change()));
        }
        if (profit != null) {
            numbers.add(profit.numbers(profit.loss() ? "Ergebnis" : "Gewinn"));
            double change = profit.change();
            if (profit.loss()) told = profit.before().value().signum() > 0 ? "Verlust statt Gewinn" : profit.now().value().compareTo(profit.before().value()) > 0 ? "weniger Verlust" : "weiter Verlust";
            else if (Double.isNaN(change)) told = "Gewinn statt Verlust";
            else if (change > 300) told = "Gewinn vervielfacht";
            else compared.add("Gewinn " + BriefingText.signed(change));
        }
        List<String> all = new ArrayList<>();
        if (!compared.isEmpty()) all.add(String.join(", ", compared) + " zum Vorjahr");
        if (!told.isEmpty()) all.add(told);
        if (all.isEmpty()) return Lately.NONE;
        Turn turn = turn(sales, profit, years);
        return new Lately("Letztes Quartal: " + String.join(", ", all), String.join("\n", numbers), turn.text(), turn.better());
    }

    private record Turn(String text, boolean better) {
    }

    /** What the quarter has turned round, seen from the years before it; nothing when one thing got better and another worse. */
    private static Turn turn(Pair sales, Pair profit, List<Row> years) {
        Direction sold = direction(years, Kind.REVENUE), earned = direction(years, Kind.PROFIT);
        boolean losses = years.stream().anyMatch(row -> row.kind() == Kind.PROFIT && row.last().value().signum() <= 0);
        boolean lessSold = sales != null && sold != Direction.DOWN && sales.change() <= -SALES_TURN, moreSold = sales != null && sold == Direction.DOWN && sales.change() >= SALES_TURN;
        boolean loss = profit != null && profit.loss() && !losses, gain = profit != null && !profit.loss() && losses;
        boolean lessEarned = profit != null && !losses && earned != Direction.DOWN && profit.change() <= -PROFIT_TURN;
        boolean moreEarned = profit != null && !losses && earned == Direction.DOWN && profit.change() >= PROFIT_TURN;
        boolean worse = lessSold || loss || lessEarned, better = moreSold || gain || moreEarned;
        if (worse == better) return new Turn("", false);
        if (worse) return new Turn(loss ? lessSold ? "weniger Umsatz und Verlust" : "Verlust" : lessSold ? lessEarned ? "weniger Umsatz und Gewinn" : "weniger Umsatz" : "weniger Gewinn", false);
        return new Turn(gain ? moreSold ? "mehr Umsatz und Gewinn" : "Gewinn" : moreSold ? moreEarned ? "mehr Umsatz und Gewinn" : "mehr Umsatz" : "mehr Gewinn", true);
    }

    private static Direction direction(List<Row> rows, Kind kind) {
        return rows.stream().filter(row -> row.kind() == kind).map(Row::direction).findFirst().orElse(Direction.UNKNOWN);
    }

    // ── The years ─────────────────────────────────────────────

    private static List<CompanyFigures.Year> recent(List<CompanyFigures.Year> years) {
        return years.size() > YEARS ? years.subList(years.size() - YEARS, years.size()) : years;
    }

    private static List<Bar> bars(List<CompanyFigures.Year> years, String quarter) {
        return years.stream().map(year -> new Bar((quarter + " " + year.year()).strip(), year.value())).toList();
    }

    private static String currency(List<CompanyFigures.Year> years) {
        return CompanyFigures.currency(years.getLast().unit());
    }

    private static List<CompanyFigures.Year> margins(List<CompanyFigures.Year> revenue, List<CompanyFigures.Year> profit) {
        List<CompanyFigures.Year> margins = new ArrayList<>();
        for (CompanyFigures.Year sold : revenue) {
            if (sold.value().signum() <= 0) continue;
            for (CompanyFigures.Year earned : profit) {
                if (earned.year() != sold.year() || !currencyFits(sold, earned)) continue;
                margins.add(new CompanyFigures.Year(sold.year(), earned.value().movePointRight(2).divide(sold.value(), MathContext.DECIMAL32), "%"));
            }
        }
        return margins;
    }

    private static boolean currencyFits(CompanyFigures.Year one, CompanyFigures.Year other) {
        return CompanyFigures.currency(one.unit()).equals(CompanyFigures.currency(other.unit()));
    }

    /** Average yearly growth in percent between the first and the last year; NaN when it cannot be computed. */
    static double yearlyGrowth(List<CompanyFigures.Year> years) {
        if (years.size() < 2) return Double.NaN;
        CompanyFigures.Year first = years.getFirst();
        CompanyFigures.Year last = years.getLast();
        int span = last.year() - first.year();
        if (span <= 0 || first.value().signum() <= 0 || last.value().signum() <= 0) return Double.NaN;
        return (Math.pow(last.value().doubleValue() / first.value().doubleValue(), 1.0 / span) - 1) * 100;
    }

    private static Direction growth(List<CompanyFigures.Year> years, double grows, double strong) {
        double growth = yearlyGrowth(years);
        if (Double.isNaN(growth)) return Direction.UNKNOWN;
        return growth >= strong ? Direction.STRONG_UP : growth >= grows ? Direction.UP : growth > -grows ? Direction.FLAT : Direction.DOWN;
    }

    private static Direction profitDirection(List<CompanyFigures.Year> profit) {
        CompanyFigures.Year last = profit.getLast();
        if (last.value().signum() <= 0) return Direction.DOWN;
        if (profit.getFirst().value().signum() <= 0) return Direction.STRONG_UP;
        return growth(profit, 4, 15);
    }

    private static String profitWord(List<CompanyFigures.Year> profit, String quarter) {
        if (profit.getLast().value().signum() <= 0) {
            int years = 0;
            for (int i = profit.size() - 1; i >= 0 && profit.get(i).value().signum() <= 0; i--) years++;
            return years > 1 && quarter.isEmpty() ? "seit " + years + " Jahren Verlust" : "zuletzt Verlust";
        }
        if (profit.size() > 1 && profit.get(profit.size() - 2).value().signum() <= 0) return "wieder im Plus";
        return switch (profitDirection(profit)) {
            case STRONG_UP -> "steigt kräftig";
            case UP -> "steigt";
            case FLAT -> "stabil";
            case DOWN -> "sinkt";
            case UNKNOWN -> "";
        };
    }

    private static Direction marginDirection(List<Bar> margins) {
        if (margins.size() < 2) return Direction.UNKNOWN;
        double change = margins.getLast().value().doubleValue() - margins.getFirst().value().doubleValue();
        return change >= 5 ? Direction.STRONG_UP : change >= 1.5 ? Direction.UP : change > -1.5 ? Direction.FLAT : Direction.DOWN;
    }

    private static String marginWord(double margin) {
        if (margin <= 0) return "nichts bleibt übrig";
        if (margin < 3) return "sehr dünn";
        if (margin < 8) return "mäßig";
        if (margin < 15) return "gut";
        return "sehr gut";
    }

    /** How heavy the debt weighs: against a year's profit when there is one, else against the own capital. A quarter counts four times. */
    private static String debtWord(CompanyFigures figures, CompanyFigures.Year debt, List<CompanyFigures.Year> profit, String quarter) {
        if (debt.value().signum() <= 0) return "keine";
        double ratio = figures.equityRatio().isEmpty() ? Double.NaN : figures.equityRatio().getLast().value().doubleValue();
        if (!profit.isEmpty() && profit.getLast().value().signum() > 0 && currencyFits(debt, profit.getLast())
                && !figures.reported(CompanyFigure.DEBT).isEmpty()) {
            double years = debt.value().doubleValue() / profit.getLast().value().doubleValue() / (quarter.isEmpty() ? 1 : 4);
            if (years < 1) return "gering";
            if (years < 4) return "tragbar";
            return years < 8 ? "hoch" : "sehr hoch";
        }
        if (Double.isNaN(ratio)) return "";
        return ratio >= 50 ? "gering" : ratio >= 30 ? "tragbar" : ratio >= 15 ? "hoch" : "sehr hoch";
    }

    /** The answer as a statement of its own, for a place that does not ask the question. */
    public String finding() {
        return finding(answer);
    }

    private static String finding(String answer) {
        for (String word : List.of("Ja, ", "Nein, ", "Nein: ")) if (answer.startsWith(word)) return answer.substring(word.length());
        return answer;
    }

    private static String answer(List<Row> rows) {
        Row revenue = rows.stream().filter(row -> row.kind() == Kind.REVENUE).findFirst().orElse(null);
        Row profit = rows.stream().filter(row -> row.kind() == Kind.PROFIT).findFirst().orElse(null);
        if (revenue == null && profit == null) return "";
        boolean loss = profit != null && profit.last().value().signum() <= 0;
        Direction sold = revenue == null ? Direction.UNKNOWN : revenue.direction();
        Direction earned = profit == null ? Direction.UNKNOWN : profit.direction();
        if (sold == Direction.UNKNOWN) {
            return loss ? "Macht Verlust" : earned == Direction.UNKNOWN ? "" : "Der Gewinn " + (up(earned) ? "steigt" : earned == Direction.DOWN ? "sinkt" : "ist stabil");
        }
        if (loss) return up(sold) ? "Wächst, macht aber Verlust" : sold == Direction.DOWN ? "Nein: Umsatz schrumpft, dazu Verlust" : "Umsatz steht, dazu Verlust";
        if (earned == Direction.UNKNOWN) return up(sold) ? "Der Umsatz wächst" : sold == Direction.DOWN ? "Der Umsatz schrumpft" : "Der Umsatz steht";
        if (up(sold)) return up(earned) ? "Ja, Umsatz und Gewinn wachsen" : earned == Direction.FLAT ? "Umsatz wächst, der Gewinn steht" : "Umsatz wächst, aber der Gewinn sinkt";
        if (sold == Direction.FLAT) return up(earned) ? "Umsatz steht, der Gewinn steigt" : earned == Direction.FLAT ? "Stabil, aber ohne Wachstum" : "Umsatz steht, der Gewinn sinkt";
        return up(earned) ? "Umsatz schrumpft, der Gewinn steigt trotzdem" : earned == Direction.FLAT ? "Umsatz schrumpft, der Gewinn hält sich"
                : "Nein, Umsatz und Gewinn sinken";
    }

    private static boolean up(Direction direction) {
        return direction == Direction.UP || direction == Direction.STRONG_UP;
    }
}
