package com.aresstack.aitrader.application.insight.method;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.application.insight.AnalysisMethod;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Finding.Signal;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportSection;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * The figures of one company as they were collected: the newest year beside the one before it, what is estimated for the next
 * one, and what is missing. Reported figures are facts, estimates are marked as assumptions, and nothing is converted or
 * completed.
 */
public final class FundamentalMethod implements AnalysisMethod {
    public static final String ID = "fundamental_development";
    /**
     * The rows whose rise is good news and whose fall is bad news. Profit, profit per share and the operating result say the
     * same thing three times, so of each line only the first row a company has counts for or against a hypothesis.
     */
    private static final List<List<String>> GROWTH = List.of(List.of("umsatz"), List.of("ergebnis je aktie", "gewinn je aktie", "überschuss", "ergebnis", "gewinn", "ebit"),
            List.of("dividende"), List.of("freier cashflow", "cashflow", "cash flow"));
    /** Ratios carry the same words, but a rising dividend yield often is a falling price. */
    private static final List<String> RATIOS = List.of("rendite", "quote", "verhältnis", "marge", "kurs");
    private static final int MAX_ROWS = 14;

    @Override public String id() { return ID; }
    @Override public String version() { return "1.1"; }
    @Override public String label() { return "Kennzahlen"; }
    @Override public ReportKind kind() { return ReportKind.FUNDAMENTAL; }
    @Override public Scope scope() { return Scope.SECURITY; }
    @Override public Duration validFor() { return Duration.ofDays(7); }

    @Override public String description() {
        return "Die gemeldeten Kennzahlen des letzten Geschäftsjahres neben denen des Jahres davor (Umsatz, Gewinn, Dividende, "
                + "Cashflow, Bewertung) und die Schätzungen für das nächste.";
    }

    @Override public List<String> needs() {
        return List.of("Gesammelte Unternehmenskennzahlen zum Wertpapier (Fenster Unternehmen)");
    }

    @Override public Report run(String reportId, Run run) {
        Hypothesis.Security security = run.security();
        Instant now = run.clock().instant();
        if (security.isin().isEmpty()) {
            return missing(reportId, run, now, "Zu " + security.name() + " ist keine ISIN bekannt, deshalb gibt es keine Unternehmenskennzahlen.");
        }
        Optional<SecurityFundamentals> found = run.evidence().fundamentals(security.isin());
        if (found.isEmpty()) {
            return missing(reportId, run, now, "Zu " + security.name() + " sind keine Unternehmenskennzahlen da. Woran das liegt, steht im Fenster „Unternehmen“.");
        }
        SecurityFundamentals data = found.get();
        if (!data.available() || data.figures().isEmpty()) {
            return missing(reportId, run, now, "Die Unternehmenskennzahlen zu " + security.name() + " ließen sich nicht lesen"
                    + (data.error() == null || data.error().isBlank() ? "." : ": " + data.error()));
        }
        String source = (data.source().isBlank() ? "Unternehmenskennzahlen" : data.source()) + ", " + Text.moment(data.collectedAt(), now);
        List<Finding> reported = new ArrayList<>(), estimated = new ArrayList<>();
        List<Observation> observations = new ArrayList<>();
        Set<String> counted = counted(data.labels());
        int up = 0;
        int down = 0;
        for (String label : data.labels()) {
            List<FundamentalFigure> row = data.series(label).stream().filter(FundamentalFigure::present).toList();
            for (FundamentalFigure figure : row) {
                observations.add(new Observation("fundamentals", Observation.Layer.SOURCE, security.subject(),
                        "fundamental:" + label + ":" + figure.period(), figure.value(), figure.kind().name(), figure.unit(),
                        data.collectedAt(), null, now));
            }
            // Only whole years are compared: a quarter beside a year would always be a collapse.
            List<FundamentalFigure> years = row.stream().filter(figure -> FundamentalHistory.year(figure.period()) != null)
                    .sorted(Comparator.comparing(figure -> FundamentalHistory.year(figure.period()))).toList();
            List<FundamentalFigure> history = years.stream().filter(figure -> figure.kind() != FundamentalFigure.Kind.ESTIMATE).toList();
            if (reported.size() < MAX_ROWS && !history.isEmpty()) {
                FundamentalFigure last = history.getLast();
                Signal signal = Signal.NONE;
                String text = label + ": " + shown(last) + " (" + last.period() + ")";
                if (history.size() > 1) {
                    FundamentalFigure before = history.get(history.size() - 2);
                    text += ", " + compared(last, before);
                    if (counted.contains(label)) signal = signal(last, before);
                }
                if (signal == Signal.UP) up++;
                if (signal == Signal.DOWN) down++;
                reported.add(new Finding(Finding.Kind.FACT, signal, text + ".", source));
            } else if (reported.size() < MAX_ROWS) {
                // What has no year of its own, e.g. a ratio of today.
                row.stream().filter(figure -> figure.kind() != FundamentalFigure.Kind.ESTIMATE).findFirst()
                        .ifPresent(figure -> reported.add(Finding.fact(label + ": " + shown(figure) + (figure.period().isBlank() ? "" : " (" + figure.period() + ")") + ".", source)));
            }
            if (estimated.size() < MAX_ROWS) {
                years.stream().filter(figure -> figure.kind() == FundamentalFigure.Kind.ESTIMATE).findFirst()
                        .ifPresent(next -> estimated.add(Finding.assumption(label + ": " + shown(next) + " geschätzt für " + FundamentalHistory.year(next.period()) + ".", source)));
            }
        }
        List<ReportSection> sections = new ArrayList<>();
        if (!reported.isEmpty()) sections.add(new ReportSection("Gemeldete Kennzahlen", reported));
        if (!estimated.isEmpty()) sections.add(new ReportSection("Schätzungen", estimated));
        List<Finding> gaps = new ArrayList<>();
        if (reported.isEmpty()) gaps.add(Finding.gap("Zu " + security.name() + " gibt es keine gemeldeten Zahlen, nur Schätzungen."));
        long age = Duration.between(data.collectedAt(), now).toDays();
        if (age > 30) gaps.add(Finding.gap("Die Kennzahlen von " + security.name() + " sind " + age + " Tage alt."));
        if (!gaps.isEmpty()) sections.add(new ReportSection("Datenlücken", gaps));
        run.record().accept(observations);
        String summary = up + down > 0 ? "Im letzten Geschäftsjahr sind " + up + " von " + (up + down) + " Größen wie Umsatz und Gewinn gewachsen."
                : reported.isEmpty() ? "Es gibt nur Schätzungen, keine gemeldeten Zahlen." : "Umsatz und Gewinn haben sich kaum verändert, oder die Zahlen zum Vergleich fehlen.";
        return report(reportId, run, now, data.collectedAt(), List.of("fundamentals"), summary, sections);
    }

    private Report missing(String reportId, Run run, Instant now, String reason) {
        return report(reportId, run, now, null, List.of(), "Es liegen keine Unternehmenskennzahlen vor.",
                List.of(new ReportSection("Datenlücken", List.of(Finding.gap(reason)))));
    }

    /** The rows that count for or against, at most one for each line of growth. */
    private static Set<String> counted(List<String> labels) {
        Set<String> counted = new HashSet<>();
        for (List<String> line : GROWTH) {
            line.stream().flatMap(word -> labels.stream().filter(label -> {
                String lower = label.toLowerCase(Locale.GERMAN);
                return lower.contains(word) && RATIOS.stream().noneMatch(lower::contains);
            })).findFirst().ifPresent(counted::add);
        }
        return counted;
    }

    private static Signal signal(FundamentalFigure last, FundamentalFigure before) {
        if (before.baseValue().signum() > 0 && last.baseValue().signum() > 0) return Text.signal(change(last, before));
        int way = last.baseValue().compareTo(before.baseValue());
        return way > 0 ? Signal.UP : way < 0 ? Signal.DOWN : Signal.NONE;
    }

    private static double change(FundamentalFigure last, FundamentalFigure before) {
        return (last.baseValue().doubleValue() / before.baseValue().doubleValue() - 1) * 100;
    }

    /** The newest year beside the one before it; a loss has no percentage worth reading. */
    private static String compared(FundamentalFigure last, FundamentalFigure before) {
        if (before.baseValue().signum() <= 0 || last.baseValue().signum() <= 0) return "nach " + shown(before) + " (" + before.period() + ")";
        double change = change(last, before);
        return (Text.signal(change) == Signal.NONE ? "fast wie " : Text.size(change) + (change > 0 ? " mehr als " : " weniger als ")) + before.period();
    }

    /** The value with its unit, a large sum as "41,6 Mrd. $"; a provider's own text may bring the unit along. */
    private static String shown(FundamentalFigure figure) {
        String unit = figure.unit().strip();
        boolean plain = figure.rawText().isBlank() || figure.rawText().equals(figure.value().toPlainString());
        if (plain && unit.matches("(Mio|Mrd)\\. [A-Z]{3}")) return BriefingText.money(figure.value().movePointRight(unit.startsWith("Mio") ? 6 : 9), unit.substring(5));
        StringBuilder text = new StringBuilder(!plain ? figure.rawText().strip() : unit.matches("[A-Z]{3}") ? Text.price(figure.value(), "") : Text.number(figure.value()));
        for (String part : unit.split(" ")) if (!part.isEmpty() && text.indexOf(part) < 0) text.append(' ').append(BriefingText.sign(part));
        return text.toString().replace("EUR", "€").replace("USD", "$");
    }

    private Report report(String reportId, Run run, Instant now, Instant dataAsOf, List<String> sources, String summary,
                          List<ReportSection> sections) {
        return new Report(reportId, 0, kind(), run.security().subject(), "", label() + " · " + run.security().name(), now,
                null, null, dataAsOf, id(), version(), run.parameters(), sources, List.of(), summary, sections);
    }
}
