package com.aresstack.aitrader.application.insight.method;

import com.aresstack.aitrader.application.daily.FigureCheck;
import com.aresstack.aitrader.application.insight.AnalysisMethod;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Weighing;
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
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The hypothesis weighed against its partial reports: what speaks for it, what against it, what is missing and what would
 * refute it. The sorting is fixed arithmetic ({@link Weighing}). Only the assessment comes from a language model. It costs
 * money, so it is written only when it is asked for by name; it is marked as such, and a sentence with a number that stands
 * in no finding is left out. The result is a basis for a decision, never an order.
 */
public final class SynthesisMethod implements AnalysisMethod {
    public static final String ID = "hypothesis_synthesis";
    /** The parameters of a run that asks the language model. */
    public static final Map<String, String> ASSESSED = Map.of("model", "ja");
    /** The words the paragraphs of an assessment begin with, in this order. */
    public static final List<String> PARTS = List.of("Urteil", "Dagegen", "Szenarien", "Offen");
    private static final Pattern BEGINS = Pattern.compile("(?:" + String.join("|", PARTS) + "):\\s*");
    /** A paragraph ends at an empty line, and where the next one begins with its word. */
    private static final Pattern BETWEEN = Pattern.compile("\\R\\s*\\R|\\R+(?=" + BEGINS.pattern() + ")");
    /** Headlines and findings the model is told at the most. */
    private static final int MOST_NEWS = 8, MOST = 40;

    @Override public String id() { return ID; }
    @Override public String version() { return "1.1"; }
    @Override public String label() { return "Zusammenfassung"; }
    @Override public ReportKind kind() { return ReportKind.SYNTHESIS; }
    @Override public Scope scope() { return Scope.HYPOTHESIS; }
    @Override public boolean usesModel() { return true; }
    @Override public Duration validFor() { return Duration.ofHours(24); }

    @Override public String description() {
        return "Sortiert die Befunde der Teilberichte danach, ob sie für oder gegen die Hypothese sprechen, und nennt, was fehlt und was sie "
                + "widerlegen würde. Mit model=ja kommt eine Einschätzung eines Sprachmodells dazu; die kostet Guthaben.";
    }

    @Override public List<Parameter> parameters() {
        return List.of(new Parameter("model", "ja: ein Sprachmodell um eine Einschätzung bitten, das kostet Guthaben; nein: nur rechnen.", "nein"));
    }

    @Override public List<String> needs() {
        return List.of("Nachrichtenlage und Rückblick der Hypothese", "Kursbild und Kennzahlen je Wertpapier");
    }

    @Override public Report run(String reportId, Run run) {
        Hypothesis hypothesis = run.hypothesis();
        Instant now = run.clock().instant();
        Weighing weighing = Weighing.of(hypothesis, run.partials());
        List<ReportSection> sections = new ArrayList<>();
        sections.add(new ReportSection("Hypothese", List.of(
                Finding.assumption(hypothesis.statement().isBlank() ? hypothesis.title() : hypothesis.statement(),
                        hypothesis.origin() == Hypothesis.Origin.MANUAL ? "eigene Hypothese" : "Vorschlag eines Beraters"),
                Finding.assumption(expected(hypothesis), "Hypothese"))));
        sections.add(new ReportSection(weighing.directed() ? "Dafür" : "Für steigende Kurse", side(weighing.supporting(),
                weighing.directed() ? "Kein berechneter Befund spricht dafür." : "Kein berechneter Befund spricht für steigende Kurse.")));
        sections.add(new ReportSection(weighing.directed() ? "Dagegen" : "Für fallende Kurse", side(weighing.contradicting(),
                weighing.directed() ? "Kein berechneter Befund spricht dagegen. Das ist kein Beleg für die Hypothese." : "Kein berechneter Befund spricht für fallende Kurse.")));
        List<Finding> events = events(run.partials());
        if (!events.isEmpty()) sections.add(new ReportSection("Nachrichtenlage", events));
        sections.add(new ReportSection("Widerlegt, wenn", hypothesis.refutation().isEmpty()
                ? List.of(Finding.gap("Es ist nicht festgelegt, was die Hypothese widerlegen würde."))
                : hypothesis.refutation().stream().map(criterion -> Finding.assumption(criterion, "Hypothese")).toList()));

        List<Finding> gaps = new ArrayList<>(weighing.missing().stream().map(argument -> new Finding(Finding.Kind.GAP, Signal.NONE, argument.finding().text(), argument.report().title())).toList());
        if (run.partials().isEmpty()) gaps.add(Finding.gap("Es gibt noch keinen Teilbericht, also nichts abzuwägen."));
        if (hypothesis.instruments().isEmpty()) gaps.add(Finding.gap("Die Hypothese nennt kein Wertpapier, an dem sie sich prüfen ließe."));

        boolean answered = false;
        if (ASSESSED.get("model").equalsIgnoreCase(run.parameters().getOrDefault("model", "").strip())) {
            List<Finding> assessment = assessment(run.model(), material(hypothesis, run.partials()));
            answered = assessment.stream().anyMatch(finding -> finding.kind() == Finding.Kind.AI_CONCLUSION);
            sections.add(new ReportSection("Einschätzung", assessment));
        }
        if (!gaps.isEmpty()) sections.add(new ReportSection("Datenlücken", gaps));

        Set<String> sources = new LinkedHashSet<>();
        run.partials().forEach(partial -> sources.addAll(partial.sources()));
        if (answered) sources.add("Sprachmodell");
        String summary = weighing.supporting().size() + (weighing.directed() ? " Befunde dafür, " : " Befunde für steigende, ") + weighing.contradicting().size()
                + (weighing.directed() ? " dagegen." : " für fallende Kurse.") + (answered ? " Mit Einschätzung der Berater." : "");
        return new Report(reportId, 0, kind(), hypothesis.subject(), hypothesis.id(), label() + " · " + hypothesis.title(), now,
                null, null, run.partials().stream().map(Report::dataAsOf).filter(Objects::nonNull).max(Instant::compareTo).orElse(null), id(), version(),
                run.parameters(), List.copyOf(sources), run.partials().stream().map(Report::ref).toList(), summary, sections);
    }

    private static List<Finding> side(List<Weighing.Argument> arguments, String none) {
        if (arguments.isEmpty()) return List.of(Finding.gap(none));
        return arguments.stream().map(argument -> new Finding(argument.finding().kind(), argument.finding().signal(), argument.finding().text(), argument.report().title())).toList();
    }

    /** What happened, without a word on what it means: the counts, and the headlines about a kind of development. */
    private static List<Finding> events(List<Report> partials) {
        List<Finding> events = new ArrayList<>();
        for (Report partial : partials) {
            if (partial.kind() != ReportKind.GEOPOLITICAL) continue;
            events.add(new Finding(Finding.Kind.METRIC, Signal.NONE, partial.summary(), partial.title()));
            partial.findings().stream().filter(finding -> finding.kind() == Finding.Kind.FACT && !GeopoliticalMethod.topics(finding.text()).isEmpty())
                    .distinct().limit(MOST_NEWS).forEach(events::add);
        }
        return events;
    }

    /** Every paragraph of the model's answer as its conclusion, or the reason why there is none. */
    private static List<Finding> assessment(InsightModel model, String material) {
        if (!model.available()) return List.of(Finding.gap("Es ist kein Sprachmodell eingerichtet."));
        List<Finding> assessment = new ArrayList<>();
        int dropped = 0;
        try {
            FigureCheck check = new FigureCheck(material);
            for (String written : BETWEEN.split(model.conclude(brief(), material).replaceAll("[*#`]+", "").strip())) {
                String paragraph = written.strip().replaceAll("\\s*\\R\\s*", " ");
                Matcher begins = BEGINS.matcher(paragraph);
                String word = begins.lookingAt() ? begins.group() : "";
                FigureCheck.Result checked = check.of(paragraph.substring(word.length()));
                dropped += checked.dropped();
                if (!checked.text().isEmpty()) assessment.add(new Finding(Finding.Kind.AI_CONCLUSION, Signal.NONE, word + checked.text(), "Sprachmodell"));
            }
        } catch (RuntimeException failure) {
            return List.of(Finding.gap("Das Sprachmodell hat nicht geantwortet: " + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage())));
        }
        if (assessment.isEmpty()) return List.of(Finding.gap("Das Sprachmodell hat keine brauchbare Antwort gegeben."));
        if (dropped > 0) assessment.add(Finding.gap(dropped == 1 ? "Ein Satz wurde verworfen, weil eine Zahl darin in keinem Befund steht." : dropped + " Sätze wurden verworfen, weil eine Zahl darin in keinem Befund steht."));
        return assessment;
    }

    private static String expected(Hypothesis hypothesis) {
        return (hypothesis.direction() == Hypothesis.Direction.OPEN ? "Eine Richtung ist nicht festgelegt" : "Erwartet werden " + hypothesis.direction().label())
                + (hypothesis.horizon().isBlank() ? "." : " (Zeitraum: " + hypothesis.horizon() + ").");
    }

    public static String brief() {
        return "Du prüfst für einen privaten Anleger eine Hypothese über Aktien. Du bekommst die Hypothese und ausschließlich die Befunde, die sein "
                + "Handelsprogramm gesammelt und berechnet hat. Verwende nur diese Befunde. Übernimm Zahlen genau so, wie sie dort stehen, rechne nichts "
                + "aus und nenne keine Kurse, Zahlen oder Meldungen, die dort nicht stehen. Schreibe einfaches Deutsch ohne Fachwörter, vier kurze Absätze "
                + "mit je höchstens drei Sätzen, getrennt durch eine Leerzeile, ohne Aufzählungszeichen und Markdown. Beginne die Absätze der Reihe nach mit „"
                + String.join(":“, „", PARTS) + ":“. Urteil: wie gut die Befunde die Hypothese tragen. Dagegen: die stärksten Gegenargumente, nach denen du "
                + "gezielt suchst. Szenarien: zwei andere Entwicklungen und woran man sie früh erkennt. Offen: was unsicher bleibt und welche fehlenden "
                + "Daten das Urteil am stärksten ändern könnten. Gib keine Kauf- oder Verkaufsempfehlung und keine Prognose mit Gewissheit.";
    }

    /** Everything the model is told: the hypothesis and the findings, and nothing about the user or the depot. */
    public static String material(Hypothesis hypothesis, List<Report> partials) {
        Weighing weighing = Weighing.of(hypothesis, partials);
        StringBuilder text = new StringBuilder("Hypothese: ").append(hypothesis.title()).append('\n');
        if (!hypothesis.statement().isBlank()) text.append(hypothesis.statement()).append('\n');
        text.append(expected(hypothesis)).append('\n');
        line(text, "Länder", hypothesis.countries().stream().map(Text::country).toList());
        line(text, "Branchen", hypothesis.sectors());
        line(text, "Wertpapiere", hypothesis.instruments().stream().map(Hypothesis.Security::name).toList());
        line(text, "Widerlegt, wenn", hypothesis.refutation());
        block(text, weighing.directed() ? "Befunde für die Hypothese" : "Befunde für steigende Kurse", side(weighing.supporting(), "keine"));
        block(text, weighing.directed() ? "Befunde gegen die Hypothese" : "Befunde für fallende Kurse", side(weighing.contradicting(), "keine"));
        block(text, "Kurse, seit die Hypothese steht", partials.stream().filter(partial -> partial.kind() == ReportKind.REVIEW).flatMap(review -> review.findings().stream())
                .filter(finding -> finding.kind() == Finding.Kind.METRIC).toList());
        block(text, "Nachrichtenlage", events(partials));
        block(text, "Was fehlt", weighing.missing().stream().map(Weighing.Argument::finding).toList());
        return text.toString();
    }

    private static void line(StringBuilder text, String name, List<String> values) {
        if (!values.isEmpty()) text.append(name).append(": ").append(String.join("; ", values)).append('\n');
    }

    private static void block(StringBuilder text, String title, List<Finding> findings) {
        if (findings.isEmpty()) return;
        text.append('\n').append(title).append(":\n");
        for (Finding finding : findings.subList(0, Math.min(MOST, findings.size()))) {
            text.append("- ").append(finding.text());
            if (!finding.source().isBlank()) text.append(" (").append(finding.source()).append(')');
            text.append('\n');
        }
    }
}
