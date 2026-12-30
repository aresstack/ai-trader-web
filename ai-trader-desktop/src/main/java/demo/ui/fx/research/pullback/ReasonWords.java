package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCause;

import java.util.List;

/** The reason of a fall as the window writes it: in German where a translation is known, always with who said it and when. */
final class ReasonWords {
    private final NewsInGerman german;

    ReasonWords(NewsInGerman german) {
        this.german = german;
    }

    /** Half a sentence for the list; empty while nobody has looked for a reason yet. */
    String brief(Pullback row) {
        CauseFinding finding = row.finding();
        if (finding.state() == CauseFinding.State.FOUND && finding.written().isEmpty()) return cause(finding.causes().getFirst());
        String text = PullbackText.reason(row);
        return finding.state() == CauseFinding.State.SEARCHING && !text.isEmpty() && finding.causes().isEmpty() && !row.slight() ? "wird gesucht …" : text;
    }

    /** Whether the reason of this row is an answer, not a gap: only then it is written in full strength. */
    static boolean told(Pullback row) {
        return row.finding().state() == CauseFinding.State.FOUND && (!row.slight() || !row.finding().causes().getFirst().reports().isEmpty());
    }

    /** The own sentence, otherwise the kind of the reason and what was reported. */
    String cause(PullbackCause cause) {
        if (!cause.sentence().isEmpty() || cause.report().isEmpty()) return cause.text();
        String headline = headline(cause.report().get());
        return cause.kind() == CauseKind.REPORT ? headline : cause.kind().label() + ": " + headline;
    }

    String headline(CauseReport report) {
        return german.shown(report.headline());
    }

    /** "Reuters, Mo 01.03., 22:10 Uhr". */
    static String source(CauseReport report) {
        return report.source() + ", " + PullbackText.time(report);
    }

    /** The evidence behind the reason of a row, one line for each report. */
    String evidence(Pullback row) {
        StringBuilder text = new StringBuilder(brief(row));
        row.finding().leading().ifPresent(cause -> cause.reports().stream().limit(3).forEach(report -> text.append("\n").append(source(report)).append(": ").append(headline(report))));
        return text.toString();
    }

    /** What is on screen is translated first, and only that. */
    void wish(List<CauseReport> reports) {
        List<String> foreign = reports.stream().filter(report -> !report.language().equals("de")).map(CauseReport::headline).filter(headline -> !headline.isBlank()).toList();
        if (!foreign.isEmpty()) german.wish(foreign);
    }

    /** The headline a row shows, when it shows one. */
    static List<CauseReport> shown(Pullback row) {
        CauseFinding finding = row.finding();
        if (finding.state() != CauseFinding.State.FOUND || !finding.written().isEmpty() || !finding.causes().getFirst().sentence().isEmpty()) return List.of();
        return finding.causes().getFirst().report().map(List::of).orElse(List.of());
    }
}
