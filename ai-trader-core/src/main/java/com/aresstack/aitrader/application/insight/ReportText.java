package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportRef;
import com.aresstack.aitrader.domain.insight.ReportSection;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/** Reports and hypotheses as plain text: what an advisor reads and what can be copied out of the window. */
public final class ReportText {
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private ReportText() {
    }

    public static String moment(Instant instant, ZoneId zone) {
        return instant == null ? "-" : MOMENT.format(instant.atZone(zone));
    }

    /** One line for a list. */
    public static String line(Report report, ZoneId zone) {
        return report.id() + " v" + report.version() + " | " + report.kind().label() + " | " + report.title() + " | "
                + moment(report.createdAt(), zone) + " | " + report.summary();
    }

    /** The head of a report: everything needed to judge and repeat it. */
    public static String head(Report report, ZoneId zone) {
        StringBuilder text = new StringBuilder();
        text.append("Erstellt: ").append(moment(report.createdAt(), zone)).append('\n');
        if (report.from() != null || report.to() != null) {
            text.append("Zeitraum: ").append(report.from() == null ? "-" : DAY.format(report.from())).append(" bis ")
                    .append(report.to() == null ? "-" : DAY.format(report.to())).append('\n');
        }
        text.append("Datenstand: ").append(report.dataAsOf() == null ? "keine Daten" : moment(report.dataAsOf(), zone)).append('\n');
        text.append("Verfahren: ").append(report.methodId().isBlank() ? "-" : report.methodId() + " " + report.methodVersion());
        if (!report.parameters().isEmpty()) {
            text.append(" (");
            for (Map.Entry<String, String> entry : report.parameters().entrySet()) {
                text.append(entry.getKey()).append('=').append(entry.getValue().isEmpty() ? "-" : entry.getValue()).append(", ");
            }
            text.setLength(text.length() - 2);
            text.append(')');
        }
        text.append('\n');
        text.append("Quellen: ").append(report.sources().isEmpty() ? "keine" : String.join(", ", report.sources())).append('\n');
        if (!report.basedOn().isEmpty()) {
            text.append("Beruht auf: ").append(String.join(", ", report.basedOn().stream().map(ReportRef::toString).toList())).append('\n');
        }
        return text.toString();
    }

    public static String render(Report report, ZoneId zone) {
        StringBuilder text = new StringBuilder(report.title()).append(" (").append(report.id()).append(" v")
                .append(report.version()).append(")\n").append(head(report, zone));
        if (!report.summary().isBlank()) text.append('\n').append(report.summary()).append('\n');
        for (ReportSection section : report.sections()) {
            text.append('\n').append(section.title()).append('\n');
            for (Finding finding : section.findings()) {
                text.append("- [").append(finding.kind().label());
                if (finding.signal() != Finding.Signal.NONE) text.append(", ").append(finding.signal().label());
                text.append("] ").append(finding.text());
                if (!finding.source().isBlank()) text.append(" (").append(finding.source()).append(')');
                text.append('\n');
            }
        }
        return text.toString();
    }

    /** Everything there is to read about a hypothesis, as the window shows it; for copying and for an advisor. */
    public static String render(HypothesisPage page, Instant now) {
        Hypothesis hypothesis = page.hypothesis();
        LocalDate today = HypothesisWords.today(now);
        StringBuilder text = new StringBuilder(hypothesis.title()).append('\n');
        if (!hypothesis.statement().isBlank()) text.append(hypothesis.statement()).append('\n');
        String time = HypothesisWords.time(page, today);
        text.append(HypothesisWords.expected(hypothesis)).append(time.isEmpty() ? "" : ", " + time)
                .append(". Aufgestellt am ").append(BriefingText.day(page.worded(), today)).append('.').append('\n');
        if (hypothesis.state() != Hypothesis.State.OPEN) text.append("Stand: ").append(hypothesis.state().label()).append('\n');
        block(text, "Kurse seither", page.courses().stream().map(course -> {
            String verdict = HypothesisWords.verdict(course, hypothesis.direction());
            return course.security().name() + ": " + HypothesisWords.price(course, course.start(), today) + ", " + HypothesisWords.price(course, course.end(), today) + ", "
                    + BriefingText.signed(course.change()) + (verdict.isEmpty() ? "" : ", " + verdict);
        }).toList());
        block(text, page.directed() ? "Dafür" : "Für steigende Kurse", sides(page.supporting()));
        block(text, page.directed() ? "Dagegen" : "Für fallende Kurse", sides(page.contradicting()));
        block(text, "Widerlegt, wenn", page.criteria().stream().map(criterion -> HypothesisWords.wording(criterion) + " (" + HypothesisWords.state(criterion, today) + ")").toList());
        Assessment assessment = page.assessment();
        if (assessment != null) {
            block(text, "Einschätzung der Berater vom " + BriefingText.day(HypothesisWords.today(assessment.report().createdAt()), today) + (assessment.outdated().isEmpty() ? "" : ". " + assessment.outdated()),
                    assessment.paragraphs().stream().map(paragraph -> (paragraph.heading().isEmpty() ? "" : paragraph.heading() + ": ") + paragraph.text()).toList());
        }
        block(text, "Was fehlt", page.missing());
        return text.toString();
    }

    /**
     * One report for the user, without ids and versions.
     *
     * @param names the reader's name of a source
     */
    public static String readable(Report report, UnaryOperator<String> names, Instant now) {
        StringBuilder text = new StringBuilder(report.title()).append(", ").append(BriefingText.day(HypothesisWords.today(report.createdAt()), HypothesisWords.today(now))).append('\n');
        if (!report.summary().isBlank()) text.append(report.summary()).append('\n');
        for (ReportSection section : report.sections()) {
            block(text, section.title(), section.findings().stream().map(finding -> finding.text() + (finding.source().isBlank() ? "" : " (" + names.apply(finding.source()) + ")")).toList());
        }
        return text.toString();
    }

    private static List<String> sides(List<HypothesisPage.Side> sides) {
        return sides.stream().flatMap(side -> side.findings().stream().map(finding -> (side.security() == null ? "" : side.security().name() + ": ") + finding.text())).toList();
    }

    private static void block(StringBuilder text, String title, List<String> lines) {
        if (lines.isEmpty()) return;
        text.append('\n').append(title).append('\n');
        for (String line : lines) text.append("- ").append(line).append('\n');
    }

    public static String render(Hypothesis hypothesis) {
        StringBuilder text = new StringBuilder(hypothesis.id()).append(" v").append(hypothesis.version()).append(" | ")
                .append(hypothesis.title()).append(" | ").append(hypothesis.state().label()).append('\n');
        if (!hypothesis.statement().isBlank()) text.append("  Aussage: ").append(hypothesis.statement().replace('\n', ' ')).append('\n');
        text.append("  Erwartung: ").append(hypothesis.direction().label());
        if (!hypothesis.horizon().isBlank()) text.append(", ").append(hypothesis.horizon());
        text.append('\n');
        if (!hypothesis.countries().isEmpty()) text.append("  Länder: ").append(String.join(", ", hypothesis.countries())).append('\n');
        if (!hypothesis.sectors().isEmpty()) text.append("  Branchen: ").append(String.join(", ", hypothesis.sectors())).append('\n');
        for (Hypothesis.Security security : hypothesis.instruments()) {
            text.append("  Wertpapier: ").append(security.name()).append(security.isin().isEmpty() ? "" : " (" + security.isin() + ")").append('\n');
        }
        for (String criterion : hypothesis.refutation()) text.append("  Widerlegt, wenn: ").append(criterion).append('\n');
        return text.toString();
    }
}
