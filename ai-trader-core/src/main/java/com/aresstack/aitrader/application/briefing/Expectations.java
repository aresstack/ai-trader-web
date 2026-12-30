package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What analysts expect of a company in the years to come, and whether they have become more or less confident lately.
 *
 * @param table     the expected years beside the last reported one
 * @param sentence  the most important of it in plain words; empty without an estimate that says something
 * @param revisions how the estimates for the running year moved; empty when the provider does not tell
 */
public record Expectations(FigureTable table, String sentence, Revisions revisions) {
    /**
     * @param columns  when the estimate was made, today first, e.g. "heute", "vor 1 Monat"
     * @param sentence whether the estimated profit goes up or down; empty when it cannot be said
     */
    public record Revisions(List<String> columns, List<Row> rows, String sentence) {
        static final Revisions NONE = new Revisions(List.of(), List.of(), "");

        public boolean isEmpty() {
            return rows.isEmpty();
        }
    }

    /** @param cells one per column */
    public record Row(String label, String explanation, List<String> cells) {
    }

    /** From here on a change is worth a word. */
    private static final double NOTEWORTHY = 1;
    private static final Pattern NUMBER = Pattern.compile("([-−+]?\\d[\\d.]*(?:,\\d+)?)\\s*(Bio|Mrd|Mio|Tsd)?");

    public static Expectations of(CompanyFigures figures) {
        return new Expectations(FigureTable.expected(figures), sentence(figures), figures.latest().map(Expectations::revisions).orElse(Revisions.NONE));
    }

    public boolean isEmpty() {
        return table.isEmpty() && revisions.isEmpty();
    }

    // ── The years to come ──────────────────────────────────────

    private static String sentence(CompanyFigures figures) {
        List<CompanyFigures.Year> profit = figures.estimated(CompanyFigure.EPS);
        CompanyFigures.Year last = figures.lastReported(CompanyFigure.EPS).orElse(null);
        List<CompanyFigures.Year> ahead = after(profit, last);
        if (!ahead.isEmpty()) return profit(ahead, last);
        last = figures.lastReported(CompanyFigure.REVENUE).orElse(null);
        ahead = after(figures.estimated(CompanyFigure.REVENUE), last);
        if (ahead.isEmpty()) return "";
        CompanyFigures.Year next = ahead.getFirst();
        return "Analysten erwarten für " + next.year() + " einen Umsatz von " + BriefingText.money(next.value(), CompanyFigures.currency(next.unit())) + against(next, last) + ".";
    }

    private static String profit(List<CompanyFigures.Year> ahead, CompanyFigures.Year last) {
        CompanyFigures.Year next = ahead.getFirst();
        String amount = BriefingText.price(next.value().abs(), CompanyFigures.currency(next.unit())) + " je Aktie";
        if (next.value().signum() < 0) return "Analysten erwarten für " + next.year() + " einen Verlust von " + amount + (loss(last) ? ", nach einem Verlust " + last.year() : "") + "."
                + turn(ahead);
        if (loss(last)) return "Analysten erwarten für " + next.year() + " wieder einen Gewinn: " + amount + ".";
        String text = "Analysten erwarten für " + next.year() + " einen Gewinn von " + amount + against(next, last) + ".";
        if (ahead.size() < 2) return text;
        CompanyFigures.Year later = ahead.get(1);
        return !same(later, next) || later.value().signum() <= 0 ? text
                : text + " Für " + later.year() + " sind es " + BriefingText.price(later.value(), CompanyFigures.currency(later.unit())) + ".";
    }

    private static String turn(List<CompanyFigures.Year> ahead) {
        return ahead.stream().filter(year -> year.value().signum() > 0).findFirst().map(year -> " Einen Gewinn erwarten sie erst für " + year.year() + ".").orElse("");
    }

    private static boolean loss(CompanyFigures.Year last) {
        return last != null && last.value().signum() < 0;
    }

    private static List<CompanyFigures.Year> after(List<CompanyFigures.Year> estimates, CompanyFigures.Year last) {
        return estimates.stream().filter(year -> last == null || year.year() > last.year()).toList();
    }

    private static boolean same(CompanyFigures.Year one, CompanyFigures.Year other) {
        return CompanyFigures.currency(one.unit()).equals(CompanyFigures.currency(other.unit()));
    }

    /** ", 12 % mehr als 2025"; empty when the two cannot be compared. */
    private static String against(CompanyFigures.Year next, CompanyFigures.Year last) {
        if (last == null || last.value().signum() <= 0 || !same(next, last)) return "";
        double percent = (next.value().doubleValue() / last.value().doubleValue() - 1) * 100;
        if (Math.abs(percent) < NOTEWORTHY) return ", etwa so viel wie " + last.year();
        // More than ten times as much is no longer said in percent.
        if (percent >= 1_000) return ", ein Vielfaches von " + last.year();
        return ", " + BriefingText.percent(Math.abs(percent)) + (percent > 0 ? " mehr als " : " weniger als ") + last.year();
    }

    // ── How the estimates moved ────────────────────────────────

    private static Revisions revisions(SecurityFundamentals latest) {
        InfoSection section = latest.sections().stream().filter(entry -> entry.title().equals(SecurityFundamentals.REVISIONS)).findFirst().orElse(null);
        if (section == null || section.columns().size() < 3) return Revisions.NONE;
        List<String> columns = section.columns().stream().skip(1).map(column -> column.equalsIgnoreCase("aktuell") ? "heute" : column).toList();
        List<Row> rows = new ArrayList<>();
        String sentence = "";
        for (List<String> cells : section.rows()) {
            if (cells.size() != section.columns().size()) continue;
            String label = cells.getFirst();
            CompanyFigure figure = CompanyFigure.of(label).orElse(null);
            List<BigDecimal> values = cells.stream().skip(1).map(cell -> number(cell).orElse(null)).toList();
            List<String> texts = new ArrayList<>();
            for (int i = 0; i < values.size(); i++) texts.add(text(values.get(i), figure, label, cells.get(i + 1)));
            if (values.stream().allMatch(java.util.Objects::isNull)) continue;
            rows.add(new Row(figure == null ? label : figure.label(), figure == null ? "" : figure.explanation(), List.copyOf(texts)));
            if (figure == CompanyFigure.EPS) sentence = moved(columns, values);
        }
        return new Revisions(columns, List.copyOf(rows), sentence);
    }

    private static String text(BigDecimal value, CompanyFigure figure, String label, String shown) {
        if (value == null) return FigureTable.MISSING;
        return FigureTable.text(value, FigureTable.form(figure, label, value, shown.contains("%") ? "%" : ""), "");
    }

    /** The number in a cell such as "4,20", "−1,3 %" or "12,4 Mrd."; empty for a placeholder. */
    static Optional<BigDecimal> number(String cell) {
        if (cell == null) return Optional.empty();
        Matcher matcher = NUMBER.matcher(cell);
        if (!matcher.find()) return Optional.empty();
        BigDecimal value = new BigDecimal(matcher.group(1).replace(".", "").replace(',', '.').replace('−', '-').replace("+", ""));
        String scale = matcher.group(2) == null ? "" : matcher.group(2);
        return Optional.of(switch (scale) {
            case "Bio" -> value.movePointRight(12);
            case "Mrd" -> value.movePointRight(9);
            case "Mio" -> value.movePointRight(6);
            case "Tsd" -> value.movePointRight(3);
            default -> value;
        });
    }

    /** Three months are long enough to show a direction and short enough to be news; without them the nearest column counts. */
    private static String moved(List<String> columns, List<BigDecimal> values) {
        BigDecimal now = values.getFirst();
        if (now == null) return "";
        int then = -1;
        for (String wanted : List.of("3 monat", "1 monat", "1 jahr")) {
            for (int i = 1; i < columns.size() && then < 0; i++) {
                if (values.get(i) != null && columns.get(i).toLowerCase(Locale.GERMAN).contains(wanted)) then = i;
            }
        }
        if (then < 0) return "";
        String span = columns.get(then).toLowerCase(Locale.GERMAN);
        String since = span.contains("3 monat") ? "in den letzten drei Monaten" : span.contains("monat") ? "im letzten Monat" : "im letzten Jahr";
        BigDecimal before = values.get(then);
        int direction = now.compareTo(before);
        if (before.signum() <= 0 || now.signum() <= 0) {
            return direction == 0 ? "" : "Die Analysten haben ihre Gewinnschätzung " + since + (direction > 0 ? " angehoben." : " gesenkt.");
        }
        double percent = (now.doubleValue() / before.doubleValue() - 1) * 100;
        if (Math.abs(percent) < NOTEWORTHY) return "Die Gewinnschätzung hat sich " + since + " kaum verändert.";
        return "Die Analysten haben ihre Gewinnschätzung " + since + " um " + BriefingText.percent(Math.abs(percent)) + (percent > 0 ? " angehoben." : " gesenkt.");
    }
}
