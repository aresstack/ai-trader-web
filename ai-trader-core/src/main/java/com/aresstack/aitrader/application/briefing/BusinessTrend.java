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
 *
 * @param rows   the rows that can be shown, in reading order
 * @param answer the short answer to "Läuft das Geschäft?"
 */
public record BusinessTrend(List<Row> rows, String answer) {
    static final int YEARS = 5;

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

    /** One value of one fiscal year; money in base units, the margin in percent. */
    public record Bar(int year, BigDecimal value) {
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
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    public Optional<Row> row(Kind kind) {
        return rows.stream().filter(row -> row.kind() == kind).findFirst();
    }

    public static BusinessTrend of(CompanyFigures figures) {
        List<CompanyFigures.Year> revenue = recent(figures.reported(CompanyFigure.REVENUE));
        List<CompanyFigures.Year> profit = recent(figures.reported(CompanyFigure.NET_INCOME));
        List<CompanyFigures.Year> debt = recent(figures.debt());
        List<Row> rows = new ArrayList<>();
        if (!revenue.isEmpty()) {
            Direction direction = growth(revenue, 3, 10);
            rows.add(new Row(Kind.REVENUE, currency(revenue), bars(revenue), direction, switch (direction) {
                case STRONG_UP -> "wächst kräftig";
                case UP -> "wächst";
                case FLAT -> "steht";
                case DOWN -> "schrumpft";
                case UNKNOWN -> "";
            }));
        }
        if (!profit.isEmpty()) rows.add(new Row(Kind.PROFIT, currency(profit), bars(profit), profitDirection(profit), profitWord(profit)));
        List<Bar> margins = margins(revenue, profit);
        if (!margins.isEmpty()) rows.add(new Row(Kind.MARGIN, "%", margins, marginDirection(margins), marginWord(margins.getLast().value().doubleValue())));
        if (!debt.isEmpty()) rows.add(new Row(Kind.DEBT, currency(debt), bars(debt), growth(debt, 5, 25), debtWord(figures, debt.getLast(), profit)));
        return new BusinessTrend(rows, answer(rows));
    }

    private static List<CompanyFigures.Year> recent(List<CompanyFigures.Year> years) {
        return years.size() > YEARS ? years.subList(years.size() - YEARS, years.size()) : years;
    }

    private static List<Bar> bars(List<CompanyFigures.Year> years) {
        return years.stream().map(year -> new Bar(year.year(), year.value())).toList();
    }

    private static String currency(List<CompanyFigures.Year> years) {
        return CompanyFigures.currency(years.getLast().unit());
    }

    private static List<Bar> margins(List<CompanyFigures.Year> revenue, List<CompanyFigures.Year> profit) {
        List<Bar> margins = new ArrayList<>();
        for (CompanyFigures.Year sold : revenue) {
            if (sold.value().signum() <= 0) continue;
            for (CompanyFigures.Year earned : profit) {
                if (earned.year() != sold.year() || !currencyFits(sold, earned)) continue;
                margins.add(new Bar(sold.year(), earned.value().movePointRight(2).divide(sold.value(), MathContext.DECIMAL32)));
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

    private static String profitWord(List<CompanyFigures.Year> profit) {
        if (profit.getLast().value().signum() <= 0) {
            int years = 0;
            for (int i = profit.size() - 1; i >= 0 && profit.get(i).value().signum() <= 0; i--) years++;
            return years > 1 ? "seit " + years + " Jahren Verlust" : "zuletzt Verlust";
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

    /** How heavy the debt weighs: against a year's profit when there is one, else against the own capital. */
    private static String debtWord(CompanyFigures figures, CompanyFigures.Year debt, List<CompanyFigures.Year> profit) {
        if (debt.value().signum() <= 0) return "keine";
        double ratio = figures.equityRatio().isEmpty() ? Double.NaN : figures.equityRatio().getLast().value().doubleValue();
        if (!profit.isEmpty() && profit.getLast().value().signum() > 0 && currencyFits(debt, profit.getLast())
                && !figures.reported(CompanyFigure.DEBT).isEmpty()) {
            double years = debt.value().doubleValue() / profit.getLast().value().doubleValue();
            if (years < 1) return "gering";
            if (years < 4) return "tragbar";
            return years < 8 ? "hoch" : "sehr hoch";
        }
        if (Double.isNaN(ratio)) return "";
        return ratio >= 50 ? "gering" : ratio >= 30 ? "tragbar" : ratio >= 15 ? "hoch" : "sehr hoch";
    }

    /** The answer as a statement of its own, for a place that does not ask the question. */
    public String finding() {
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
