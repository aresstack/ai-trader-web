package com.aresstack.aitrader.application.insight.method;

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

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * The fundamentals collected for one security, as the provider states them: how the reported figures developed,
 * what the provider estimates, and what is missing. Reported figures are facts, the provider's estimates are
 * marked as assumptions, and nothing is converted or completed.
 */
public final class FundamentalMethod implements AnalysisMethod {
    public static final String ID = "fundamental_development";
    /** Rows whose rise is good news and whose fall is bad news; other rows are reported without a direction. */
    private static final List<String> GROWTH_ROWS = List.of("umsatz", "gewinn", "ergebnis", "ebit", "cashflow", "cash flow", "dividende");
    private static final int MAX_ROWS = 14;
    /** Further back a comparison says more about prices in general than about the company. */
    private static final int YEARS = 3;
    private static final Comparator<FundamentalFigure> IN_TIME = Comparator.comparingInt(figure -> FundamentalHistory.order(figure.period()));

    @Override public String id() { return ID; }
    @Override public String version() { return "1.1"; }
    @Override public String label() { return "Fundamentale Entwicklung"; }
    @Override public ReportKind kind() { return ReportKind.FUNDAMENTAL; }
    @Override public Scope scope() { return Scope.SECURITY; }
    @Override public Duration validFor() { return Duration.ofDays(7); }

    @Override public String description() {
        return "Entwicklung der gemeldeten Kennzahlen (Umsatz, Ergebnis, Bewertung, Dividende) und die Schätzungen "
                + "des Anbieters, getrennt nach Gemeldetem und Geschätztem.";
    }

    @Override public List<String> needs() {
        return List.of("Gesammelte Unternehmenskennzahlen zum Wertpapier (Fenster Unternehmen)");
    }

    @Override public Report run(String reportId, Run run) {
        Hypothesis.Security security = run.security();
        Instant now = run.clock().instant();
        List<ReportSection> sections = new ArrayList<>();
        if (security.isin().isEmpty()) {
            return report(reportId, run, now, null, List.of(), "Keine ISIN, daher keine Unternehmenskennzahlen.",
                    List.of(new ReportSection("Datenlücken", List.of(Finding.gap("Zu " + security.name()
                            + " ist keine ISIN bekannt; Unternehmenskennzahlen werden über die ISIN gesucht.")))));
        }
        Optional<SecurityFundamentals> found = run.evidence().fundamentals(security.isin());
        if (found.isEmpty() || !found.get().available() || found.get().figures().isEmpty()) {
            String reason = found.isEmpty() ? "Für " + security.name() + " wurden noch keine Unternehmenskennzahlen gesammelt. "
                    + "Das Fenster Unternehmen sammelt sie, sobald das Wertpapier dort geöffnet wird."
                    : "Die Unternehmenskennzahlen zu " + security.name() + " waren beim Anbieter nicht lesbar"
                    + (found.get().error() == null || found.get().error().isBlank() ? "." : ": " + found.get().error());
            return report(reportId, run, now, null, List.of(), "Keine Unternehmenskennzahlen für " + security.name() + ".",
                    List.of(new ReportSection("Datenlücken", List.of(Finding.gap(reason)))));
        }
        SecurityFundamentals data = found.get();
        String source = (data.source().isBlank() ? "Unternehmenskennzahlen" : data.source()) + ", gesammelt "
                + Text.moment(data.collectedAt(), ZoneId.systemDefault());
        List<Finding> reported = new ArrayList<>();
        List<Finding> estimated = new ArrayList<>();
        List<Observation> observations = new ArrayList<>();
        int up = 0;
        int down = 0;
        for (String label : data.labels()) {
            List<FundamentalFigure> row = data.series(label).stream().filter(FundamentalFigure::present).toList();
            List<FundamentalFigure> history = development(row);
            FundamentalFigure next = row.stream().filter(figure -> figure.kind() == FundamentalFigure.Kind.ESTIMATE).min(IN_TIME).orElse(null);
            for (FundamentalFigure figure : row) {
                observations.add(new Observation("fundamentals", Observation.Layer.SOURCE, security.subject(),
                        "fundamental:" + label + ":" + figure.period(), figure.value(), figure.kind().name(), figure.unit(),
                        data.collectedAt(), null, now));
            }
            if (!history.isEmpty() && reported.size() < MAX_ROWS) {
                FundamentalFigure first = history.get(0);
                FundamentalFigure last = history.get(history.size() - 1);
                StringBuilder text = new StringBuilder(label).append(": ").append(shown(last));
                Signal signal = Signal.NONE;
                if (history.size() > 1 && first.baseValue().signum() != 0 && first.baseValue().signum() == last.baseValue().signum()) {
                    double change = (last.baseValue().doubleValue() / first.baseValue().doubleValue() - 1) * 100;
                    text.append(", gegenüber ").append(shown(first)).append(' ').append(Text.percent(change));
                    if (growthRow(label) && first.baseValue().signum() > 0) {
                        signal = change > 0 ? Signal.UP : change < 0 ? Signal.DOWN : Signal.NONE;
                        if (signal == Signal.UP) up++;
                        if (signal == Signal.DOWN) down++;
                    }
                } else if (history.size() > 1) {
                    text.append(", zuvor ").append(shown(first));
                }
                reported.add(new Finding(Finding.Kind.FACT, signal, text.append('.').toString(), source));
            }
            if (next != null && estimated.size() < MAX_ROWS) {
                estimated.add(Finding.assumption(label + ": der Anbieter schätzt " + shown(next) + ".", source));
            }
        }
        if (!reported.isEmpty()) sections.add(new ReportSection("Gemeldete Kennzahlen", reported));
        if (!estimated.isEmpty()) sections.add(new ReportSection("Schätzungen des Anbieters", estimated));
        List<Finding> gaps = new ArrayList<>();
        if (reported.isEmpty()) gaps.add(Finding.gap("Der Anbieter nennt für " + security.name() + " keine gemeldeten Zahlen, nur Schätzungen."));
        long age = Duration.between(data.collectedAt(), now).toDays();
        if (age > 30) gaps.add(Finding.gap("Die Kennzahlen wurden vor " + age + " Tagen gesammelt und können überholt sein."));
        if (!data.authenticated()) {
            gaps.add(Finding.gap("Die Kennzahlen stammen aus dem öffentlichen Bereich des Anbieters; Prognosetabellen, "
                    + "die er nur angemeldeten Kunden zeigt, fehlen möglicherweise."));
        }
        if (!gaps.isEmpty()) sections.add(new ReportSection("Datenlücken", gaps));
        run.record().accept(observations);
        String summary = security.name() + ": " + reported.size() + " gemeldete Kennzahlenreihen, davon " + up
                + " gestiegen und " + down + " gefallen bei den Wachstumsgrößen; " + estimated.size() + " Schätzungen des Anbieters.";
        return report(reportId, run, now, data.collectedAt(), List.of("fundamentals"), summary, sections);
    }

    /** The last reported years and what is current, oldest first, in whatever order the provider lists them. A quarter does not compare with a year. */
    private static List<FundamentalFigure> development(List<FundamentalFigure> row) {
        List<FundamentalFigure> years = row.stream().filter(figure -> figure.kind() != FundamentalFigure.Kind.ESTIMATE && !figure.period().startsWith("Q")).toList();
        int newest = years.stream().map(figure -> FundamentalHistory.year(figure.period())).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(0);
        return years.stream().filter(figure -> Optional.ofNullable(FundamentalHistory.year(figure.period())).orElse(newest) >= newest - YEARS).sorted(IN_TIME).toList();
    }

    private static boolean growthRow(String label) {
        String lower = label.toLowerCase(Locale.ROOT);
        return GROWTH_ROWS.stream().anyMatch(lower::contains);
    }

    private static String shown(FundamentalFigure figure) {
        BigDecimal value = figure.value();
        String text = figure.rawText().isBlank() ? Text.number(value) : figure.rawText();
        if (!figure.unit().isBlank() && !text.contains(figure.unit())) text += " " + figure.unit();
        return text + (figure.period().isBlank() ? "" : " (" + figure.period() + ")");
    }

    private Report report(String reportId, Run run, Instant now, Instant dataAsOf, List<String> sources, String summary,
                          List<ReportSection> sections) {
        return new Report(reportId, 0, kind(), run.security().subject(), "", label() + " · " + run.security().name(), now,
                null, null, dataAsOf, id(), version(), run.parameters(), sources, List.of(), summary, sections);
    }
}
