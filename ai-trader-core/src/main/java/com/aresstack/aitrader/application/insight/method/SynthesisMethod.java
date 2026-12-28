package com.aresstack.aitrader.application.insight.method;

import com.aresstack.aitrader.application.insight.AnalysisMethod;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Finding.Signal;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportRef;
import com.aresstack.aitrader.domain.insight.ReportSection;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The hypothesis weighed against its partial reports: what supports it, what contradicts it, what is open, what
 * is missing and what would refute it. The sorting is fixed arithmetic over the partial reports' signals. Only
 * the last section, the assessment with alternative scenarios, comes from a language model, is marked as such,
 * and is left out with a stated reason when no model is set up. The result is a basis for a decision, never an
 * order.
 */
public final class SynthesisMethod implements AnalysisMethod {
    public static final String ID = "hypothesis_synthesis";

    @Override public String id() { return ID; }
    @Override public String version() { return "1.0"; }
    @Override public String label() { return "Synthese"; }
    @Override public ReportKind kind() { return ReportKind.SYNTHESIS; }
    @Override public Scope scope() { return Scope.HYPOTHESIS; }
    @Override public boolean usesModel() { return true; }
    @Override public Duration validFor() { return Duration.ofHours(24); }

    @Override public String description() {
        return "Verdichtet die Teilberichte zur Hypothese: stützende und widersprechende Befunde, Datenlücken, "
                + "Widerlegungskriterien und, wenn ein Sprachmodell eingerichtet ist, eine Einschätzung mit Gegenszenarien.";
    }

    @Override public List<Parameter> parameters() {
        return List.of(new Parameter("model", "ja: das Sprachmodell um eine Einschätzung bitten; nein: nur rechnen.", "ja"));
    }

    @Override public List<String> needs() {
        return List.of("Geopolitisches Dossier der Hypothese", "Technisches Bild und fundamentale Entwicklung je Wertpapier");
    }

    @Override public Report run(String reportId, Run run) {
        Hypothesis hypothesis = run.hypothesis();
        Instant now = run.clock().instant();
        List<ReportSection> sections = new ArrayList<>();

        List<Finding> stated = new ArrayList<>();
        stated.add(Finding.assumption(hypothesis.statement().isBlank() ? hypothesis.title() : hypothesis.statement(),
                hypothesis.origin() == Hypothesis.Origin.MANUAL ? "eigene Hypothese" : "Vorschlag der KI"));
        stated.add(Finding.assumption("Erwartet werden " + hypothesis.direction().label()
                + (hypothesis.horizon().isBlank() ? "" : " im Zeitraum " + hypothesis.horizon()) + ".", "Hypothese v" + hypothesis.version()));
        sections.add(new ReportSection("Hypothese", stated));

        Signal wanted = switch (hypothesis.direction()) {
            case RISING -> Signal.UP;
            case FALLING -> Signal.DOWN;
            case OPEN -> Signal.NONE;
        };
        List<Finding> supporting = new ArrayList<>();
        List<Finding> contradicting = new ArrayList<>();
        List<Finding> events = new ArrayList<>();
        List<Finding> gaps = new ArrayList<>();
        List<ReportRef> basedOn = new ArrayList<>();
        Set<String> sources = new LinkedHashSet<>();
        Instant dataAsOf = null;
        for (Report partial : run.partials()) {
            basedOn.add(partial.ref());
            sources.addAll(partial.sources());
            if (partial.dataAsOf() != null && (dataAsOf == null || partial.dataAsOf().isAfter(dataAsOf))) dataAsOf = partial.dataAsOf();
            String origin = partial.title() + " v" + partial.version();
            if (partial.kind() == ReportKind.GEOPOLITICAL) {
                events.add(new Finding(Finding.Kind.METRIC, Signal.NONE, partial.summary(), origin));
            }
            for (Finding finding : partial.findings()) {
                if (finding.kind() == Finding.Kind.GAP) {
                    gaps.add(new Finding(Finding.Kind.GAP, Signal.NONE, finding.text(), origin));
                } else if (finding.signal() != Signal.NONE) {
                    Finding carried = new Finding(finding.kind(), finding.signal(), finding.text(), origin);
                    // Without an expected direction, rising counts as "for" and falling as "against".
                    boolean supports = wanted == Signal.NONE ? finding.signal() == Signal.UP : finding.signal() == wanted;
                    (supports ? supporting : contradicting).add(carried);
                }
            }
        }
        boolean open = wanted == Signal.NONE;
        sections.add(new ReportSection(open ? "Spricht für steigende Kurse" : "Stützende Befunde",
                supporting.isEmpty() ? List.of(Finding.gap("Kein berechneter Befund " + (open ? "spricht für steigende Kurse." : "stützt die Hypothese.")))
                        : supporting));
        sections.add(new ReportSection(open ? "Spricht für fallende Kurse" : "Widersprechende Befunde",
                contradicting.isEmpty() ? List.of(Finding.gap("Kein berechneter Befund " + (open ? "spricht für fallende Kurse." : "widerspricht der Hypothese.")
                        + " Das ist kein Beleg: es heißt nur, dass die vorhandenen Daten nichts dagegen zeigen."))
                        : contradicting));
        if (!events.isEmpty()) sections.add(new ReportSection("Ereignislage", events));

        List<Finding> refutation = new ArrayList<>();
        if (hypothesis.refutation().isEmpty()) {
            refutation.add(Finding.gap("Für die Hypothese ist kein Widerlegungskriterium festgelegt. Ohne eines lässt sie sich nicht scheitern lassen."));
        } else {
            for (String criterion : hypothesis.refutation()) refutation.add(Finding.assumption(criterion, "Hypothese v" + hypothesis.version()));
            refutation.add(Finding.gap("Die Kriterien sind freier Text und werden nicht automatisch geprüft; sie sind bei jeder Aktualisierung von dir zu prüfen."));
        }
        sections.add(new ReportSection("Widerlegungskriterien", refutation));

        if (run.partials().isEmpty()) gaps.add(Finding.gap("Es liegt kein Teilbericht vor; die Synthese hat nichts zu verdichten."));
        if (hypothesis.instruments().isEmpty()) gaps.add(Finding.gap("Die Hypothese nennt kein Wertpapier, an dem sie geprüft werden könnte."));

        List<Finding> assessment = new ArrayList<>();
        boolean asked = !"nein".equalsIgnoreCase(run.parameters().getOrDefault("model", "ja").strip());
        boolean answered = false;
        if (!asked) {
            assessment.add(Finding.gap("Die Einschätzung des Sprachmodells wurde für diesen Lauf abgeschaltet."));
        } else if (!run.model().available()) {
            assessment.add(Finding.gap("Es ist kein Sprachmodell eingerichtet. Der Bericht enthält nur Gesammeltes und Berechnetes; "
                    + "eine Einschätzung mit Gegenszenarien fehlt."));
        } else {
            try {
                String answer = run.model().conclude(brief(), material(hypothesis, supporting, contradicting, events, gaps));
                for (String paragraph : answer.strip().split("\\R\\s*\\R")) {
                    String text = paragraph.strip().replaceAll("\\s*\\R\\s*", " ");
                    if (!text.isEmpty()) assessment.add(new Finding(Finding.Kind.AI_CONCLUSION, Signal.NONE, text, "Sprachmodell"));
                }
                answered = !assessment.isEmpty();
                if (!answered) assessment.add(Finding.gap("Das Sprachmodell hat nichts geantwortet."));
            } catch (RuntimeException failure) {
                assessment.add(Finding.gap("Das Sprachmodell hat nicht geantwortet: "
                        + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage())));
            }
        }
        sections.add(new ReportSection("Einschätzung und Gegenszenarien", assessment));
        if (!gaps.isEmpty()) sections.add(new ReportSection("Datenlücken", gaps));

        String summary = supporting.size() + (open ? " Befunde für steigende, " : " stützende, ") + contradicting.size()
                + (open ? " für fallende Kurse, " : " widersprechende Befunde, ") + gaps.size() + " Datenlücken aus "
                + run.partials().size() + " Teilberichten. " + (answered ? "Mit Einschätzung des Sprachmodells."
                : "Ohne Einschätzung eines Sprachmodells.") + " Keine Handelsempfehlung.";
        if (answered) sources.add("Sprachmodell");
        return new Report(reportId, 0, kind(), hypothesis.subject(), hypothesis.id(), label() + " · " + hypothesis.title(), now,
                null, null, dataAsOf, id(), version(), run.parameters(), List.copyOf(sources), basedOn, summary, sections);
    }

    static String brief() {
        return "Du prüfst für den Nutzer des Handelsprogramms AiTrader eine Investmenthypothese. Du bekommst die "
                + "Hypothese und ausschließlich die Befunde, die das Programm gesammelt und berechnet hat. Verwende nur "
                + "diese Befunde und nenne keine Kurse, Zahlen oder Meldungen, die dort nicht stehen. Schreibe Deutsch, "
                + "in vier kurzen Absätzen, getrennt durch eine Leerzeile, ohne Überschriften, Aufzählungszeichen und "
                + "Markdown: erstens, wie gut die Befunde die Hypothese tragen; zweitens, die stärksten Gegenargumente, "
                + "nach denen du gezielt suchst; drittens, zwei alternative Szenarien; viertens, was unsicher bleibt und "
                + "welche fehlenden Daten das Urteil am stärksten ändern könnten. Gib keine Kauf- oder Verkaufsempfehlung "
                + "und keine Prognose mit Gewissheit.";
    }

    static String material(Hypothesis hypothesis, List<Finding> supporting, List<Finding> contradicting, List<Finding> events,
                           List<Finding> gaps) {
        StringBuilder text = new StringBuilder("Hypothese: ").append(hypothesis.title()).append('\n')
                .append(hypothesis.statement()).append('\n')
                .append("Erwartung: ").append(hypothesis.direction().label());
        if (!hypothesis.horizon().isBlank()) text.append(", Zeitraum ").append(hypothesis.horizon());
        text.append('\n');
        if (!hypothesis.countries().isEmpty()) text.append("Länder: ").append(String.join(", ", hypothesis.countries())).append('\n');
        if (!hypothesis.sectors().isEmpty()) text.append("Branchen: ").append(String.join(", ", hypothesis.sectors())).append('\n');
        if (!hypothesis.instruments().isEmpty()) {
            text.append("Wertpapiere: ").append(String.join(", ", hypothesis.instruments().stream().map(Hypothesis.Security::name).toList())).append('\n');
        }
        if (!hypothesis.refutation().isEmpty()) text.append("Widerlegungskriterien: ").append(String.join("; ", hypothesis.refutation())).append('\n');
        block(text, "Befunde für die Hypothese", supporting);
        block(text, "Befunde gegen die Hypothese", contradicting);
        block(text, "Ereignislage", events);
        block(text, "Datenlücken", gaps);
        return text.toString();
    }

    private static void block(StringBuilder text, String title, List<Finding> findings) {
        text.append('\n').append(title).append(":\n");
        if (findings.isEmpty()) text.append("- keine\n");
        for (Finding finding : findings.subList(0, Math.min(40, findings.size()))) {
            text.append("- [").append(finding.kind().label()).append("] ").append(finding.text());
            if (!finding.source().isBlank()) text.append(" (").append(finding.source()).append(')');
            text.append('\n');
        }
    }
}
