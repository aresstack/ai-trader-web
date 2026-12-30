package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.events.CompanyNames;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCause;

import java.util.List;
import java.util.Locale;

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

    /** What kind of reason it is, the first line of a row: "Ausblick gesenkt", "mit der Branche gefallen", "kein Grund gefunden". */
    String kind(Pullback row) {
        if (row.noLoss()) return row.adjustment().kind().label();
        CauseFinding finding = row.finding();
        if (inVain(row)) return "kein Grund gefunden";
        if (finding.state() != CauseFinding.State.FOUND) return brief(row);
        PullbackCause cause = finding.causes().getFirst();
        if (reported(cause)) return cause.kind().label();
        return switch (cause.kind()) {
            case MARKET -> "mit dem Gesamtmarkt gefallen";
            case SECTOR -> "mit der Branche gefallen";
            // It says no more than that something was reported, so the report itself has to.
            case REPORT -> shortened(row, said(finding, cause));
            default -> cause.kind().label();
        };
    }

    /** What was reported, below the kind; without what the row says already. Empty when there is nothing to add. */
    String said(Pullback row) {
        if (row.noLoss()) return row.adjustment().detail().isEmpty() ? "kein echter Verlust" : row.adjustment().detail() + ", kein echter Verlust";
        CauseFinding finding = row.finding();
        if (inVain(row)) return finding.others().isEmpty() ? "" : meanwhile(finding.others().size());
        if (finding.state() != CauseFinding.State.FOUND) return "";
        PullbackCause cause = finding.causes().getFirst();
        if (reported(cause)) return shortened(row, said(finding, cause));
        return switch (cause.kind()) {
            case MARKET -> row.parts() == null ? "" : row.parts().marketName();
            case SECTOR -> row.parts() == null ? "" : row.parts().sectorName();
            case REPORT -> cause.report().map(ReasonWords::source).orElse("");
            default -> without(kind(row), shortened(row, said(finding, cause)));
        };
    }

    /** Whether only a headline speaks of the market or the sector, while the prices of the others do not show it. */
    private static boolean reported(PullbackCause cause) {
        return cause.kind().reach() == CauseKind.Reach.PASSING && cause.sentence().isEmpty() && !cause.reports().isEmpty();
    }

    /** Whether a reason was looked for and there is none; a price that moved no more than usual needs none. */
    private static boolean inVain(Pullback row) {
        return row.finding().state() == CauseFinding.State.NONE && !row.slight();
    }

    /** Reports about the company that name no reason. */
    static String meanwhile(int reports) {
        return (reports == 1 ? "1 Meldung" : reports + " Meldungen") + " aus dieser Zeit";
    }

    private String said(CauseFinding finding, PullbackCause cause) {
        return !finding.written().isEmpty() ? finding.written() : !cause.sentence().isEmpty() || cause.report().isEmpty() ? cause.text() : headline(cause.report().get());
    }

    /** Headlines begin with the name of the company, which stands in the same row. */
    private static String shortened(Pullback row, String text) {
        String name = row.stock().name(), brief = CompanyNames.shortName(name);
        String rest = without(name, text);
        return rest.equals(text) ? without(brief, text) : rest;
    }

    /** A text without the words it begins with; as it is when it begins otherwise or says nothing else. */
    static String without(String beginning, String text) {
        if (beginning.isBlank() || text.length() <= beginning.length() || !text.regionMatches(true, 0, beginning, 0, beginning.length())) return text;
        String rest = text.substring(beginning.length());
        if (Character.isLetterOrDigit(rest.charAt(0)) || rest.charAt(0) == '-' && rest.length() > 1 && Character.isLetter(rest.charAt(1))) return text;
        rest = rest.replaceFirst("^(['’]s)?[\\s:,–-]+", "");
        return rest.isBlank() ? text : rest;
    }

    /** Whether the reason of this row is an answer, not a gap: only then it is written in full strength. */
    static boolean told(Pullback row) {
        return row.noLoss() || row.finding().state() == CauseFinding.State.FOUND && (!row.slight() || !row.finding().causes().getFirst().reports().isEmpty());
    }

    /** The own sentence, otherwise what was reported, after the kind of the reason unless the report names it itself. */
    String cause(PullbackCause cause) {
        if (!cause.sentence().isEmpty() || cause.report().isEmpty()) return cause.text();
        String headline = headline(cause.report().get());
        boolean named = headline.toLowerCase(Locale.GERMAN).contains(cause.kind().label().toLowerCase(Locale.GERMAN));
        return cause.kind() == CauseKind.REPORT || named ? headline : cause.kind().label() + ": " + headline;
    }

    String headline(CauseReport report) {
        return german.shown(report.headline());
    }

    /** "Reuters, 01.03., 22:10 Uhr". */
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
