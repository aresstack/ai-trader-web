package com.aresstack.aitrader.analysis.reference;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;

/** Puts a trend into words: what it is, how it is reckoned and what became of such trends before. */
public final class TrendWords {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    /** Up to a month a number of days says more, after that a date. */
    private static final int COUNTED = 21;

    private TrendWords() {
    }

    /** "Kurzfristig aufwärts", "Mittelfristig ohne klaren Trend"; "Langfristig unbekannt" while the history is too short. */
    public static String brief(TrendReading reading) {
        return reading.horizon().label() + " " + switch (reading.trend()) {
            case UP -> "aufwärts";
            case DOWN -> "abwärts";
            case SIDEWAYS -> Situation.Trend.SIDEWAYS.label();
            case ANY -> "unbekannt";
        };
    }

    /** The same with how long it has been so: "Kurzfristig aufwärts seit 12 Handelstagen". */
    public static String sentence(TrendReading reading) {
        return reading.isKnown() ? brief(reading) + " " + since(reading) : brief(reading);
    }

    private static String since(TrendReading reading) {
        int sessions = reading.sessions();
        if (sessions > COUNTED) return (reading.longer() ? "mindestens seit dem " : "seit dem ") + DAY.format(reading.since());
        if (reading.longer()) return "seit mindestens " + (sessions == 1 ? "einem Handelstag" : sessions + " Handelstagen");
        return sessions == 1 ? "erst seit einem Handelstag" : "seit " + sessions + " Handelstagen";
    }

    /**
     * The rule with its figures: "Der Kurs liegt 3,1 % über dem Schnitt der letzten 20 Handelstage (142,10 $), und der steigt."
     *
     * @param currency what the price is in; may be empty
     */
    public static String reckoning(TrendReading reading, String currency) {
        String average = "Schnitt der letzten " + reading.horizon().average() + " Handelstage";
        if (!reading.isKnown()) {
            return "Für den " + average + " braucht es " + reading.horizon().needed() + " Handelstage, bekannt sind erst " + reading.known() + ".";
        }
        double distance = Math.abs(reading.distance());
        boolean above = reading.distance() > 0;
        return "Der Kurs liegt " + (distance < 0.05 ? "auf dem " : BriefingText.percent(distance) + (above ? " über dem " : " unter dem ")) + average + " ("
                + BriefingText.price(BigDecimal.valueOf(reading.average()), currency) + "), "
                + (reading.trend() == Situation.Trend.SIDEWAYS ? "aber der " + (reading.rising() ? "steigt" : "fällt") + " noch."
                : "und der " + (reading.rising() ? "steigt." : "fällt."));
    }

    /**
     * What became of such trends: "Begann so ein Trend, stand der Kurs nach zehn Handelstagen in 54 % der Fälle höher (sonst 52 %).
     * Kein messbarer Vorteil."
     *
     * @param report the measured record of the trend ({@code TrendSubjects.of})
     * @param share  whether the security is a share, because shares are what is measured
     * @return empty where there are too few cases for a statement
     */
    public static String record(TrendHorizon horizon, EvidenceReport report, boolean share) {
        Outcome outcome = report.after(horizon.outlook()).orElseGet(report::headline);
        if (!outcome.enough()) return "";
        Expectation expectation = report.subject().expectation();
        return (share ? "Begann so ein Trend, stand der Kurs " : "Begann bei Aktien so ein Trend, stand der Kurs ") + "nach "
                + EvidenceText.tradingDays(outcome.days()) + " in " + EvidenceText.share(outcome.hits(expectation)) + " der Fälle "
                + (expectation == Expectation.LOWER ? "tiefer" : "höher") + " (sonst " + EvidenceText.share(outcome.usualHits(expectation)) + "). "
                + EvidenceText.verdict(report, outcome);
    }
}
