package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.EvidenceRanking;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;

import java.time.LocalDate;
import java.util.Optional;

/**
 * One measured signal as a line of the window "Trefferquoten", and what its cells say. Beside every figure stands the usual
 * one without the signal: a rate alone says nothing in a market that rises anyway.
 *
 * @param place    its place in the ranking; the best is 0
 * @param row      the signal and what came of it
 * @param warrants whether the user trades warrants and reads what one had made of the same purchases
 * @param showing  how many shares show it at the moment
 * @param given    the day the share that is looked at gave it; null when the list is not about one share
 */
record HitRateLine(int place, EvidenceRanking.Row row, boolean warrants, int showing, LocalDate given) {
    private static final String[] WEEKDAYS = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};

    /**
     * What a cell says.
     *
     * @param below a quieter text under it; may be empty
     * @param quiet whether the text itself is nothing to look at twice
     * @param tip   the whole statement; may be empty
     */
    record Texts(String above, String below, boolean quiet, String tip) {
    }

    EvidenceSubject signal() {
        return row.subject();
    }

    String id() {
        return row.subject().id();
    }

    Texts name() {
        EvidenceSubject signal = signal();
        String kind = switch (signal.family()) {
            case PULLBACK -> "Rücksetzer";
            case CHART_PATTERN -> "Chartmuster";
            case CANDLE_PATTERN -> "Kerzenmuster";
            case INDICATOR -> "Indikatorsignal";
            case STRATEGY -> "Strategie";
        };
        String reading = signal.expectation() == Expectation.OPEN ? " ohne Richtung" : " für " + signal.expectation().label();
        return new Texts(signal.label(), given == null ? kind + reading : "am " + day(given) + ", " + kind, false, signal.rule() + "\n" + kind + reading + ".");
    }

    /** What the measurement found, and below it what that means for a purchase. */
    Texts verdict() {
        Expectation expectation = signal().expectation();
        return switch (row.verdict()) {
            case BETTER -> new Texts("messbar besser", expectation == Expectation.LOWER ? "anders als erwartet" : worth(), false, answer());
            case WORSE -> new Texts("messbar schlechter", switch (expectation) {
                case HIGHER -> "anders als erwartet";
                case LOWER -> "wie erwartet";
                case OPEN -> "";
            }, false, answer());
            case NO_DIFFERENCE -> new Texts(expectation == Expectation.HIGHER ? "kein Vorteil" : "kein Unterschied", "messbar", true, answer());
            case TOO_FEW -> row.cases() < Outcome.FEWEST_CASES
                    ? new Texts("zu wenige Fälle", row.cases() == 0 ? "bisher keiner" : "bisher " + row.cases(), true, answer())
                    : new Texts("zu wenige Zeiträume", "", true, answer());
        };
    }

    private String worth() {
        Outcome outcome = row.outcome().orElseThrow();
        if (outcome.advantage() <= row.report().orElseThrow().costs()) return "weniger als die Kosten";
        return bought().filter(warrant -> warrant.mean() <= 0).isPresent() ? "für einen Schein zu wenig" : "auch nach Kosten";
    }

    /** How often the price went the usual way. */
    Texts hits() {
        Expectation expectation = signal().expectation();
        return measured().map(outcome -> new Texts(EvidenceText.share(outcome.hits(expectation)) + (expectation == Expectation.LOWER ? " tiefer" : " höher"),
                "sonst " + EvidenceText.share(outcome.usualHits(expectation)), false, answer())).orElseGet(this::nothing);
    }

    Texts mean() {
        return measured().map(outcome -> new Texts(EvidenceText.percent(outcome.mean()), "sonst " + EvidenceText.percent(outcome.usualMean()), false, answer()))
                .orElseGet(this::nothing);
    }

    Texts warrant() {
        return bought().map(warrant -> new Texts(EvidenceText.whole(warrant.mean()), "sonst " + EvidenceText.whole(warrant.usualMean()), false,
                EvidenceText.warrant(row.report().orElseThrow(), row.outcome().orElseThrow()))).orElseGet(this::nothing);
    }

    Texts cases() {
        return new Texts(EvidenceText.number(row.cases()), "", false, row.report().map(EvidenceText::basisLine).orElse(""));
    }

    Texts shares() {
        return new Texts(showing == 0 ? "–" : EvidenceText.number(showing), "", showing == 0, "");
    }

    // ---- for sorting; what is not known is null and stands last

    Double rate() {
        return measured().map(outcome -> outcome.hits(signal().expectation())).orElse(null);
    }

    Double move() {
        return measured().map(Outcome::mean).orElse(null);
    }

    Double warrantMove() {
        return bought().map(WarrantOutcome::mean).orElse(null);
    }

    private Optional<Outcome> measured() {
        return row.outcome().filter(Outcome::enough);
    }

    private Optional<WarrantOutcome> bought() {
        return warrants ? row.outcome().flatMap(Outcome::warrantIfEnough) : Optional.empty();
    }

    private Texts nothing() {
        return new Texts("–", "", true, answer());
    }

    /** Whether a purchase was worth it, how sure that is and what it rests on. */
    private String answer() {
        EvidenceReport report = row.report().orElse(null);
        Outcome outcome = row.outcome().orElse(null);
        if (report == null || outcome == null) return "In dieser Lage kam das Signal bisher nicht vor.";
        return EvidenceText.buyAnswer(report, outcome) + (outcome.enough() ? " " + EvidenceText.certainty(outcome) : "") + "\n" + EvidenceText.basisLine(report);
    }

    /** "Di 29.12." */
    static String day(LocalDate day) {
        return String.format("%s %02d.%02d.", WEEKDAYS[day.getDayOfWeek().getValue() - 1], day.getDayOfMonth(), day.getMonthValue());
    }
}
