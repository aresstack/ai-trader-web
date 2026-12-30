package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.insight.method.SynthesisMethod;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportRef;

import java.util.List;
import java.util.function.Function;

/**
 * What a language model made of a hypothesis when it was asked last.
 *
 * @param report   where it stands, with its time
 * @param versions every report with an assessment, the newest first; this one among them
 * @param outdated why it no longer says what it would say today, a sentence for the user; empty while nothing has changed
 */
public record Assessment(Report report, List<Report> versions, String outdated) {
    private static final String NEWER = "Seither gibt es neuere Daten.", REWORDED = "Die Hypothese wurde seither geändert.";

    /** @param heading what the paragraph is about; empty when the model did not say */
    public record Paragraph(String heading, String text) {
    }

    public Assessment {
        versions = List.copyOf(versions);
    }

    /**
     * @param history    every version of the summary, the newest first
     * @param newest     the newest version of a report by its id; null when there is none any more
     * @param hypothesis as it is worded today
     * @param wordings   every version of it, the newest first
     * @return null when the model was never asked, or never answered
     */
    static Assessment of(List<Report> history, Function<String, Report> newest, Hypothesis hypothesis, List<Hypothesis> wordings) {
        List<Report> answered = history.stream().filter(report -> report.count(Finding.Kind.AI_CONCLUSION) > 0).toList();
        if (answered.isEmpty()) return null;
        Report report = answered.getFirst();
        // No finding tells of a new wording that leaves the figures alone, but the model was told the old one.
        Hypothesis assessed = wordings.stream().filter(wording -> !wording.changedAt().isAfter(report.createdAt())).findFirst().orElse(hypothesis);
        return new Assessment(report, answered, !told(assessed).equals(told(hypothesis)) ? REWORDED
                : report.basedOn().stream().anyMatch(ref -> newer(ref, newest.apply(ref.reportId()))) ? NEWER : "");
    }

    /** What the model gets to know of a hypothesis: everything the user said, and not what became of it. */
    private static List<Object> told(Hypothesis hypothesis) {
        return List.of(hypothesis.title(), hypothesis.statement(), hypothesis.direction(), hypothesis.countries(), hypothesis.sectors(), hypothesis.instruments(), hypothesis.horizon(), hypothesis.refutation());
    }

    private static boolean newer(ReportRef ref, Report newest) {
        return newest != null && newest.version() > ref.version();
    }

    /** The same with an earlier assessment in front. */
    public Assessment showing(Report version) {
        return new Assessment(version, versions, outdated.isEmpty() && !version.ref().equals(versions.getFirst().ref()) ? NEWER : outdated);
    }

    public List<Paragraph> paragraphs() {
        return report.findings().stream().filter(finding -> finding.kind() == Finding.Kind.AI_CONCLUSION).map(finding -> paragraph(finding.text())).toList();
    }

    private static Paragraph paragraph(String text) {
        for (String part : SynthesisMethod.PARTS) {
            if (text.startsWith(part + ":")) return new Paragraph(part, text.substring(part.length() + 1).strip());
        }
        return new Paragraph("", text);
    }
}
