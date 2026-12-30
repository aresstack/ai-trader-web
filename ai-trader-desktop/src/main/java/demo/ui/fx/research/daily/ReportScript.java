package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.daily.SpokenGerman;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A report as it is read aloud: a line that says which report it is, then for every part its heading and its sentences,
 * each in the voice of the advisor whose part it is.
 */
record ReportScript(List<Line> lines) {
    /** About so many letters a second a German voice says; good enough for a length in minutes. */
    private static final double LETTERS_PER_SECOND = 14.5;
    private static final double BREATH = 0.35;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, 'den' d. MMMM", Locale.GERMAN);

    /**
     * What is said in one go and marked on the page while it sounds.
     *
     * @param section  the part it belongs to; null for the opening line
     * @param sentence its number in the part; -1 for the heading
     * @param spoken   the words for the voice
     * @param voice    the usual voice of the advisor
     * @param shown    the statements it rests on that the program can show in a window
     */
    record Line(DailySection section, int sentence, String spoken, String voice, List<DailyFact> shown) {
        Line {
            shown = List.copyOf(shown);
        }
    }

    ReportScript {
        lines = List.copyOf(lines);
    }

    static ReportScript of(DailyReport report) {
        List<Line> lines = new ArrayList<>();
        for (DailyPart part : report.parts()) {
            String voice = voice(part.section());
            if (lines.isEmpty()) lines.add(new Line(null, -1, SpokenGerman.of(opening(report)), voice, List.of()));
            lines.add(new Line(part.section(), -1, SpokenGerman.of(part.section().title(report.kind()) + "."), voice, List.of()));
            for (int at = 0; at < part.sentences().size(); at++) {
                DailySentence sentence = part.sentences().get(at);
                List<DailyFact> shown = sentence.facts().stream().flatMap(id -> report.fact(id).stream()).filter(fact -> fact.place() != null).toList();
                lines.add(new Line(part.section(), at, SpokenGerman.of(sentence.text()), voice, shown));
            }
        }
        return new ReportScript(lines);
    }

    private static String opening(DailyReport report) {
        String day = DAY.format(report.day());
        return switch (report.kind()) {
            case MORNING -> "Guten Morgen, das ist dein Bericht für " + day + ".";
            case BEFORE_NEW_YORK -> "Das ist dein Bericht vor der Eröffnung in New York, für " + day + ".";
            case EVENING -> "Guten Abend, das ist dein Bericht für " + day + ".";
            case WEEK -> "Das ist dein Bericht über die Woche, für " + day + ".";
        };
    }

    /** The usual voice of the advisor whose part it is; the user's own choice is applied where it is spoken. */
    private static String voice(DailySection section) {
        return Advisor.staff().stream().filter(advisor -> advisor.id().equals(section.advisor())).findFirst().map(Advisor::voice).orElse("");
    }

    /** The line of a sentence, or of the heading with -1; the first line when the report does not have it. */
    int line(DailySection section, int sentence) {
        for (int at = 0; at < lines.size(); at++) if (lines.get(at).section() == section && lines.get(at).sentence() == sentence) return at;
        return 0;
    }

    /** Where the lines end that one voice says in one go. */
    int sameVoice(int from) {
        int to = from + 1;
        while (to < lines.size() && lines.get(to).voice().equals(lines.get(from).voice()) && lines.get(to).section() == lines.get(from).section()) to++;
        // The opening line goes with the part it introduces.
        return lines.get(from).section() == null && to < lines.size() ? sameVoice(to) : to;
    }

    /** The heading of the next part; the end when there is none. */
    int nextPart(int from) {
        int at = from + 1;
        while (at < lines.size() && lines.get(at).sentence() >= 0) at++;
        // From the opening line the first part is no step at all.
        return lines.get(from).section() == null && at < lines.size() ? nextPart(at) : at;
    }

    /**
     * Which line a piece of speech belongs to. A voice says a line in several pieces when it has a colon in it.
     *
     * @param from the line the voice had reached
     * @param to   behind the last line it was given
     * @return -1 when no line has these words
     */
    int spokenIn(String piece, int from, int to) {
        String words = piece == null ? "" : piece.strip();
        if (words.isEmpty()) return -1;
        for (int at = from; at < to; at++) if (lines.get(at).spoken().contains(words)) return at;
        return -1;
    }

    /** How long reading takes from a line on, in seconds; an estimate. */
    double seconds(int from) {
        return lines.subList(Math.min(from, lines.size()), lines.size()).stream().mapToDouble(line -> line.spoken().length() / LETTERS_PER_SECOND + BREATH).sum();
    }

    /** How long the whole report takes, in minutes; at least one. */
    int minutes() {
        return Math.max(1, (int) Math.round(seconds(0) / 60));
    }
}
