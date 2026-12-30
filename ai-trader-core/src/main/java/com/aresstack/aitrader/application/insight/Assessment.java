package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.insight.method.SynthesisMethod;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportRef;

import java.util.List;
import java.util.function.Function;

/**
 * What a language model made of a hypothesis when it was asked last.
 *
 * @param report   where it stands, with its time
 * @param versions every report with an assessment, the newest first; this one among them
 * @param outdated there are newer findings than it was told
 */
public record Assessment(Report report, List<Report> versions, boolean outdated) {
    /** @param heading what the paragraph is about; empty when the model did not say */
    public record Paragraph(String heading, String text) {
    }

    public Assessment {
        versions = List.copyOf(versions);
    }

    /**
     * @param history every version of the summary, the newest first
     * @param newest  the newest version of a report by its id; null when there is none any more
     * @return null when the model was never asked, or never answered
     */
    static Assessment of(List<Report> history, Function<String, Report> newest) {
        List<Report> answered = history.stream().filter(report -> report.count(Finding.Kind.AI_CONCLUSION) > 0).toList();
        return answered.isEmpty() ? null : of(answered.getFirst(), answered, newest);
    }

    private static Assessment of(Report report, List<Report> answered, Function<String, Report> newest) {
        boolean outdated = report.basedOn().stream().anyMatch(ref -> newer(ref, newest.apply(ref.reportId())));
        return new Assessment(report, answered, outdated);
    }

    private static boolean newer(ReportRef ref, Report newest) {
        return newest != null && newest.version() > ref.version();
    }

    /** The same with an earlier assessment in front. */
    public Assessment showing(Report version) {
        return new Assessment(version, versions, outdated || !version.ref().equals(versions.getFirst().ref()));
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
