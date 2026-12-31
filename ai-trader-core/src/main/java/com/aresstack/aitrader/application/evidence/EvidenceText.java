package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.PastCase;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.TypicalWarrant;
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
    /** With fewer cases of a share the number that would be usual says nothing. */
    private static final int FEWEST_COUNTED = 5;

    /** What the figures cannot say; belongs under every longer answer. */
    public static final String LIMITS = "Grenzen: Gemessen wird an Aktien, die heute in den großen Indizes stehen; wer abgestürzt und "
            + "ausgeschieden ist, fehlt, deshalb sehen Käufe nach großen Verlusten eher zu gut aus. Kurse ohne Dividenden, vergangene Kurse, keine Zusage.";

    /** Which warrant is meant and how it is reckoned; belongs near every figure about one. */
    public static final String WARRANT = "Gerechnet mit einem Call, Basispreis in Höhe des Kurses, der beim Verkauf noch mindestens "
            + TypicalWarrant.LEFT / 30 + " Monate läuft. Alte Kurse von Scheinen gibt es nicht, der Preis kommt aus einem Modell: Es verlangt "
            + share((TypicalWarrant.SURCHARGE - 1) * 100) + " mehr Schwankung, als nach den Kursen bis dahin zu erwarten war; nach einem Kurssturz ist "
            + "das viel, und wenn sich die Aktie beruhigt, verliert der Schein dadurch an Wert. Die Spanne von "
            + percent(TypicalWarrant.SPREAD * 100).substring(1) + " ist abgezogen, Gebühren und Wechselkurs sind es nicht.";

    private EvidenceText() {
    }

    /** One line for a tooltip or a table: "Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle". */
    public static String brief(EvidenceReport report) {
        return brief(report, report.headline());
    }

    public static String brief(EvidenceReport report, Outcome outcome) {
        if (!outcome.enough()) {
            return outcome.cases() == 0 ? "Noch kein Fall gemessen"
                    : outcome.cases() < Outcome.FEWEST_CASES ? "Erst " + cases(outcome.cases()) + ", zu wenige für eine Aussage"
                    : cases(outcome.cases()) + " aus zu wenigen Zeiträumen für eine Aussage";
        }
        Expectation expectation = report.subject().expectation();
        return "Nach " + outcome.days() + (outcome.days() == 1 ? " Tag" : " Tagen") + " in " + share(outcome.hits(expectation)) + " "
                + direction(expectation) + " (sonst " + share(outcome.usualHits(expectation)) + "), " + cases(outcome.cases());
    }

    /** For a legend or a narrow column: "54 % höher (sonst 52 %)"; empty as long as nothing can be said. */
    public static String rate(EvidenceReport report) {
        Outcome outcome = report.headline();
        if (!outcome.enough()) return "";
        Expectation expectation = report.subject().expectation();
        return share(outcome.hits(expectation)) + " " + direction(expectation) + " (sonst " + share(outcome.usualHits(expectation)) + ")";
    }

    /**
     * For the box at the mouse, where little has room: "Trefferquote 54% (sonst 52%)", like the "82% Übereinstimmung"
     * above it without a space before the sign. Empty as long as nothing can be said, and for a signal nobody reads as a
     * forecast.
     */
    public static String hitRate(EvidenceReport report) {
        Outcome outcome = report.headline();
        Expectation expectation = report.subject().expectation();
        return !outcome.enough() || expectation == Expectation.OPEN ? ""
                : "Trefferquote " + Math.round(outcome.hits(expectation)) + "% (sonst " + Math.round(outcome.usualHits(expectation)) + "%)";
    }

    /**
     * The whole statement: "In 214 Fällen nach zehn Handelstagen im Mittel +1,1 % (sonst +0,6 %), in
     * 54 % höher (sonst 52 %). Kein messbarer Vorteil."
     */
    public static String sentence(EvidenceReport report) {
        return sentence(report, report.headline());
    }

    public static String sentence(EvidenceReport report, Outcome outcome) {
        return outcome.enough() ? facts(report, outcome) + " " + verdict(report, outcome) : facts(report, outcome);
    }

    /** The statement without what follows from it. */
    public static String facts(EvidenceReport report, Outcome outcome) {
        return facts(report, outcome, " nach " + tradingDays(outcome.days()));
    }

    /** The same where the number of days is said already: "In 214 Fällen im Mittel +1,1 % (sonst +0,6 %), in 54 % höher (sonst 52 %)." */
    public static String figures(EvidenceReport report, Outcome outcome) {
        return facts(report, outcome, "");
    }

    private static String facts(EvidenceReport report, Outcome outcome, String after) {
        if (!outcome.enough()) {
            return outcome.cases() == 0 ? "Das Signal kam in den gemessenen Kursen nicht vor."
                    : outcome.cases() < Outcome.FEWEST_CASES ? "Bisher nur " + cases(outcome.cases()) + ", das sind zu wenige für eine Aussage."
                    : "Es gibt " + cases(outcome.cases()) + ", aber sie stammen aus zu wenigen verschiedenen Zeiträumen für eine Aussage.";
        }
        Expectation expectation = report.subject().expectation();
        return "In " + number(outcome.cases()) + (outcome.cases() == 1 ? " Fall" : " Fällen") + after
                + " im Mittel " + percent(outcome.mean()) + " (sonst " + percent(outcome.usualMean()) + "), in "
                + share(outcome.hits(expectation)) + " " + direction(expectation) + " (sonst "
                + share(outcome.usualHits(expectation)) + ").";
    }

    /**
     * What a warrant instead of the share had made of it: "Mit einem Optionsschein im Mittel +3 % (sonst +1 %), in 44 % mit
     * Gewinn (sonst 41 %)." Empty where nothing can be said.
     */
    public static String warrant(EvidenceReport report, Outcome outcome) {
        return outcome.warrantIfEnough().map(warrant -> "Mit einem " + warrantOn(report) + " im Mittel " + whole(warrant.mean()) + " (sonst "
                + whole(warrant.usualMean()) + "), in " + share(warrant.gains()) + " mit Gewinn (sonst " + share(warrant.usualGains()) + ").").orElse("");
    }

    /** After a signal for falling prices one might think of the other kind, so there it says which way the warrant goes. */
    private static String warrantOn(EvidenceReport report) {
        return report.subject().expectation() == Expectation.LOWER ? "Optionsschein auf steigende Kurse" : "Optionsschein";
    }

    /** How sure the difference is: "Der Unterschied liegt mit 95 % Sicherheit zwischen −0,1 und +1,1 Punkten." */
    public static String certainty(Outcome outcome) {
        return "Der Unterschied liegt mit 95 % Sicherheit zwischen " + points(outcome.low()) + " und " + points(outcome.high()) + " Punkten.";
    }

    /**
     * Every figure of one outcome in one line: "nach 10 Handelstagen: 214 Fälle an 180 Tagen | im Mittel +1,1 %,
     * vergleichbare Aktien +0,6 % | Median +0,8 % | höher in 54 %, sonst 52 % | Unterschied +0,5 Punkte, mit 95 %
     * Sicherheit zwischen −0,1 und +1,1 | Prüfzeitraum +0,4 Punkte in 70 Fällen | kein messbarer Unterschied".
     */
    public static String row(EvidenceReport report, Outcome outcome) {
        String after = "nach " + outcome.days() + (outcome.days() == 1 ? " Handelstag: " : " Handelstagen: ");
        if (outcome.cases() == 0) return after + "kein Fall";
        String text = after + cases(outcome.cases()) + " an " + number(outcome.dates()) + (outcome.dates() == 1 ? " Tag" : " Tagen")
                + " | im Mittel " + percent(outcome.mean()) + ", vergleichbare Aktien " + percent(outcome.usualMean())
                + " | Median " + percent(outcome.median()) + " | höher in " + share(outcome.higher()) + ", sonst " + share(outcome.usualHigher())
                + " | Unterschied " + points(outcome.advantage()) + " Punkte";
        if (!outcome.enough()) return text + " | zu wenige Fälle für eine Aussage";
        return text + ", mit 95 % Sicherheit zwischen " + points(outcome.low()) + " und " + points(outcome.high()) + " | Prüfzeitraum "
                + points(outcome.checkAdvantage()) + " Punkte in " + cases(outcome.checkCases()).replace("Fälle", "Fällen") + " | "
                + outcome.verdict().label() + outcome.warrantIfEnough().map(warrant -> " | mit Optionsschein im Mittel " + whole(warrant.mean()) + ", sonst "
                + whole(warrant.usualMean()) + ", Gewinn in " + share(warrant.gains()) + ", sonst " + share(warrant.usualGains())).orElse("");
    }

    private static String points(double value) {
        return percent(value).replace(" %", "");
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

    /**
     * The answer to "Lohnt sich ein Kauf nach diesem Signal?": about the usual ten days, about the other
     * numbers of days where only they showed a difference, and about a warrant instead of the share.
     */
    public static String buyAnswer(EvidenceReport report) {
        Outcome headline = report.headline();
        StringBuilder text = new StringBuilder(buyAnswer(report, headline));
        if (headline.verdict() == Verdict.NO_DIFFERENCE) {
            for (Outcome other : report.outcomes()) {
                if (other.verdict() != Verdict.BETTER && other.verdict() != Verdict.WORSE) continue;
                text.append(" Nach ").append(tradingDays(other.days())).append(" war der Unterschied messbar: ").append(percent(other.mean()))
                        .append(" statt ").append(percent(other.usualMean())).append('.');
            }
        }
        headline.warrantIfEnough().ifPresent(warrant -> text.append(headline.verdict() == Verdict.BETTER && warrant.mean() <= 0
                ? " Für einen Optionsschein reichte das nicht: im Mittel " : " Mit einem " + warrantOn(report) + " waren es nach " + tradingDays(headline.days()) + " im Mittel ")
                .append(whole(warrant.mean())).append(", ").append(share(warrant.gains())).append(" der Käufe endeten mit Gewinn, sonst ")
                .append(share(warrant.usualGains())).append('.'));
        return text.toString();
    }

    public static String buyAnswer(EvidenceReport report, Outcome outcome) {
        String usual = "Andere Aktien in gleicher Trendlage brachten an denselben Tagen " + percent(outcome.usualMean()) + ".";
        return switch (outcome.verdict()) {
            case TOO_FEW -> "Das lässt sich nicht sagen, bisher " + (outcome.cases() == 0 ? "kam das Signal nicht vor." : "sind es nur " + cases(outcome.cases()) + ".");
            case NO_DIFFERENCE -> "Nicht wegen dieses Signals: Nach " + tradingDays(outcome.days()) + " waren es im Mittel "
                    + percent(outcome.mean()) + ". " + usual + " Der Unterschied kann Zufall sein.";
            case WORSE -> "Nein. Nach " + tradingDays(outcome.days()) + " waren es im Mittel " + percent(outcome.mean()) + ". " + usual;
            case BETTER -> outcome.advantage() > report.costs()
                    ? "In der Vergangenheit ja. Nach " + tradingDays(outcome.days()) + " waren es im Mittel " + percent(outcome.mean())
                      + ", nach Kosten " + percent(report.afterCosts(outcome)) + ". " + usual
                    : "Kaum. Nach " + tradingDays(outcome.days()) + " waren es im Mittel " + percent(outcome.mean()) + ". " + usual
                      + " Der Unterschied ist kleiner als die Kosten von " + percent(report.costs()).replace("+", "") + ".";
        };
    }

    /**
     * How the cases of a single share went. They are too few for a rate, so they are counted: "Nach 10 Tagen stand der Kurs in
     * 9 von 14 Fällen höher, üblich wären 7." Empty as long as none has lasted that long.
     */
    public static String counted(PastCases cases, Expectation expectation) {
        if (cases.finished() == 0) return "";
        String after = "Nach " + cases.days() + (cases.days() == 1 ? " Tag" : " Tagen") + " stand der Kurs ", way = direction(expectation);
        int hits = cases.hits(expectation);
        if (cases.finished() == 1) return after + (hits == 1 ? way : "nicht " + way) + ".";
        double usual = cases.usualHits(expectation);
        return after + "in " + (hits == 0 ? "keinem" : number(hits)) + " von " + number(cases.finished()) + " Fällen " + way
                + (cases.finished() < FEWEST_COUNTED || Double.isNaN(usual) ? "." : ", üblich wären " + number((int) Math.round(usual)) + ".");
    }

    /**
     * What came of one case: "Zum ersten Kurs am Tag danach gekauft, nach zehn Handelstagen +4,2 %."
     *
     * @param days trading days the share would have been held; a case that has not lasted that long says so
     */
    public static String told(PastCase one, int days) {
        if (one.move() == null) return "Das Signal ist vom neuesten Handelstag, danach gab es noch keinen Kurs.";
        return "Zum ersten Kurs am Tag danach gekauft, nach "
                + (one.passed() < days ? (one.passed() < WORDS.length ? WORDS[one.passed()] : number(one.passed())) + " von " : "") + tradingDays(days) + " "
                + percent(one.move()) + ".";
    }

    /** What the figures rest on: "US-Aktien, 512 Werte, 03/2017 bis 12/2026". */
    public static String basis(EvidenceReport report) {
        return report.situation().text() + ", " + number(report.securities()) + (report.securities() == 1 ? " Wert, " : " Werte, ")
                + MONTH.format(report.from()) + " bis " + MONTH.format(report.to());
    }

    /** The same as a line of its own, so with a capital: "Deutsche Aktien im Aufwärtstrend, 41 Werte, 03/2017 bis 12/2026". */
    public static String basisLine(EvidenceReport report) {
        String basis = basis(report);
        return Character.toUpperCase(basis.charAt(0)) + basis.substring(1);
    }

    /** "zehn Handelstagen", as it follows "nach". */
    public static String tradingDays(int days) {
        return (days > 0 && days < WORDS.length ? WORDS[days] : number(days)) + (days == 1 ? " Handelstag" : " Handelstagen");
    }

    /** With sign and one decimal; a move that rounds to nothing carries no sign. */
    public static String percent(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        if (rounded == 0) return "0,0 %";
        return new DecimalFormat("+#,##0.0;−#,##0.0", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(rounded) + " %";
    }

    /** With sign and without decimals, for what is only reckoned; a figure that rounds to nothing carries no sign. */
    public static String whole(double value) {
        return new DecimalFormat("+#,##0;−#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(Math.round(value)).replaceFirst("^[+−]0$", "0") + " %";
    }

    /** A share of the cases, without decimals. */
    public static String share(double value) {
        return Math.round(value) + " %";
    }

    public static String cases(int count) {
        return number(count) + (count == 1 ? " Fall" : " Fälle");
    }

    private static String direction(Expectation expectation) {
        return expectation == Expectation.LOWER ? "tiefer" : "höher";
    }

    /** With a dot between the thousands. */
    public static String number(int value) {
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
