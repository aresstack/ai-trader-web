package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Verdict;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Puts a measured track record into words. The number of cases and the usual figure are always part of it. */
public final class EvidenceText {
    private static final String[] WORDS = {"", "einem", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun",
            "zehn", "elf", "zwölf"};
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy");

    private EvidenceText() {
    }

    /** One line for a tooltip or a table: "Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle". */
    public static String brief(EvidenceReport report) {
        return brief(report, report.headline());
    }

    public static String brief(EvidenceReport report, Outcome outcome) {
        if (!outcome.enough()) return outcome.cases() == 0 ? "Noch kein Fall gemessen" : "Erst " + cases(outcome.cases()) + ", zu wenige für eine Aussage";
        Expectation expectation = report.subject().expectation();
        return "Nach " + outcome.days() + (outcome.days() == 1 ? " Tag" : " Tagen") + " in " + share(outcome.hits(expectation)) + " "
                + direction(expectation) + " (sonst " + share(outcome.usualHits(expectation)) + "), " + cases(outcome.cases());
    }

    /**
     * The whole statement: "In 214 Fällen nach zehn Handelstagen im Mittel +1,1 % (sonst +0,6 %), in
     * 54 % höher (sonst 52 %). Kein messbarer Vorteil."
     */
    public static String sentence(EvidenceReport report) {
        return sentence(report, report.headline());
    }

    public static String sentence(EvidenceReport report, Outcome outcome) {
        if (!outcome.enough()) {
            return outcome.cases() == 0 ? "Das Signal kam in den gemessenen Kursen nicht vor."
                    : "Bisher nur " + cases(outcome.cases()) + ", das sind zu wenige für eine Aussage.";
        }
        Expectation expectation = report.subject().expectation();
        return "In " + number(outcome.cases()) + (outcome.cases() == 1 ? " Fall" : " Fällen") + " nach " + tradingDays(outcome.days())
                + " im Mittel " + percent(outcome.mean()) + " (sonst " + percent(outcome.usualMean()) + "), in "
                + share(outcome.hits(expectation)) + " " + direction(expectation) + " (sonst "
                + share(outcome.usualHits(expectation)) + "). " + verdict(report, outcome);
    }

    /** What the measurement means for the usual reading of the signal, as one sentence. */
    public static String verdict(EvidenceReport report, Outcome outcome) {
        Expectation expectation = report.subject().expectation();
        return switch (outcome.verdict()) {
            case BETTER -> expectation == Expectation.LOWER
                    ? "Der Kurs lief danach sogar messbar besser als üblich, die Warnung führte in die Irre."
                    : outcome.advantage() > report.costs() ? "Messbarer Vorteil."
                    : "Messbarer Vorteil, aber kleiner als die Kosten von Kauf und Verkauf.";
            case WORSE -> expectation == Expectation.HIGHER
                    ? "Der Kurs lief danach messbar schlechter als üblich, das Signal führte in die Irre."
                    : "Der Kurs lief danach messbar schlechter als üblich.";
            case NO_DIFFERENCE -> expectation == Expectation.HIGHER ? "Kein messbarer Vorteil." : "Kein messbarer Unterschied.";
            case TOO_FEW -> "Zu wenige Fälle für eine Aussage.";
        };
    }

    /** The answer to "Lohnt sich ein Kauf nach diesem Signal?". */
    public static String buyAnswer(EvidenceReport report, Outcome outcome) {
        String usual = "Andere Aktien in gleicher Trendlage brachten an denselben Tagen " + percent(outcome.usualMean()) + ".";
        return switch (outcome.verdict()) {
            case TOO_FEW -> "Das lässt sich nicht sagen, bisher " + (outcome.cases() == 0 ? "kam das Signal nicht vor." : "sind es nur " + cases(outcome.cases()) + ".");
            case NO_DIFFERENCE -> "Nicht wegen dieses Signals: Nach " + tradingDays(outcome.days()) + " waren es im Mittel "
                    + percent(outcome.mean()) + ". " + usual + " Der Unterschied ist nicht größer als der Zufall.";
            case WORSE -> "Nein. Nach " + tradingDays(outcome.days()) + " waren es im Mittel " + percent(outcome.mean()) + ". " + usual;
            case BETTER -> outcome.advantage() > report.costs()
                    ? "In der Vergangenheit ja. Nach " + tradingDays(outcome.days()) + " waren es im Mittel " + percent(outcome.mean())
                      + ", nach Kosten " + percent(report.afterCosts(outcome)) + ". " + usual
                    : "Kaum. Nach " + tradingDays(outcome.days()) + " waren es im Mittel " + percent(outcome.mean()) + ". " + usual
                      + " Der Unterschied ist kleiner als die Kosten von " + percent(report.costs()).replace("+", "") + ".";
        };
    }

    /** What the figures rest on: "US-Aktien, 512 Werte, 03/2017 bis 12/2026". */
    public static String basis(EvidenceReport report) {
        return report.situation().text() + ", " + number(report.securities()) + (report.securities() == 1 ? " Wert, " : " Werte, ")
                + MONTH.format(report.from()) + " bis " + MONTH.format(report.to());
    }

    /** "zehn Handelstagen", as it follows "nach". */
    public static String tradingDays(int days) {
        return (days > 0 && days < WORDS.length ? WORDS[days] : number(days)) + (days == 1 ? " Handelstag" : " Handelstagen");
    }

    /** With sign and one decimal; a move that rounds to nothing carries no sign. */
    public static String percent(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        if (rounded == 0) return "0,0 %";
        return new DecimalFormat("+#,##0.0;-#,##0.0", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(rounded) + " %";
    }

    /** A share of the cases, without decimals. */
    public static String share(double value) {
        return Math.round(value) + " %";
    }

    static String cases(int count) {
        return number(count) + (count == 1 ? " Fall" : " Fälle");
    }

    private static String direction(Expectation expectation) {
        return expectation == Expectation.LOWER ? "tiefer" : "höher";
    }

    private static String number(int value) {
        return new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    /** True when the signal did what it is said to do. */
    public static boolean keptItsWord(EvidenceReport report, Outcome outcome) {
        return switch (report.subject().expectation()) {
            case HIGHER -> outcome.verdict() == Verdict.BETTER;
            case LOWER -> outcome.verdict() == Verdict.WORSE;
            case OPEN -> false;
        };
    }
}
