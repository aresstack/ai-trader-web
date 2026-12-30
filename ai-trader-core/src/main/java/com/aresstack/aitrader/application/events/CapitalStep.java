package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventKind;

import java.util.List;
import java.util.Locale;

/**
 * What a company does with its shares on the day of a split, new shares or the like, and what that means for whoever
 * holds them. The sources give a few words only; which step they mean is read from those.
 */
public enum CapitalStep {
    /** Read before the split, because a merger of shares is often called a reverse split. */
    MERGER(List.of("zusammenlegung", "reverse", "umgekehrter"), "werden Aktien von %s zusammengelegt, der Kurs steigt dabei im selben Verhältnis",
            "Aus mehreren Aktien wird eine, und der Kurs steigt im selben Verhältnis. Der Wert deiner Aktien bleibt gleich. "
                    + "Oft tun das Firmen, deren Kurs sehr tief gefallen ist."),
    SPLIT(List.of("split"), "wird die Aktie von %s geteilt, der Kurs sinkt dabei im selben Verhältnis",
            "Aus einer Aktie werden mehrere, und der Kurs sinkt im selben Verhältnis. Der Wert deiner Aktien bleibt gleich. "
                    + "Alte Kursalarme und Stoppkurse passen danach nicht mehr."),
    FREE_SHARES(List.of("gratisaktie", "berichtigungsaktie", "aktiendividende"), "gibt %s Gratisaktien aus, der Kurs sinkt dabei im selben Verhältnis",
            "Jeder Aktionär bekommt neue Aktien, ohne dafür zu bezahlen, und der Kurs sinkt im selben Verhältnis. Der Wert deiner Aktien bleibt gleich."),
    SPIN_OFF(List.of("abspaltung", "spin-off", "spin off", "spinoff"), "macht %s einen Teil der Firma selbständig, der Kurs sinkt dabei meist um dessen Wert",
            "Ein Teil der Firma wird selbständig. Aktionäre bekommen meist Aktien der neuen Firma, und der Kurs der alten sinkt um deren Wert."),
    NEW_SHARES(List.of("kapitalerhöhung", "bezugsrecht", "neue aktien"), "steht bei %s eine Kapitalerhöhung an, der Kurs gibt dabei oft nach",
            "Die Firma gibt neue Aktien aus und nimmt damit Geld ein. Der Gewinn verteilt sich danach auf mehr Aktien, deshalb gibt der Kurs oft nach. "
                    + "Wer die Aktie schon hat, bekommt oft ein Bezugsrecht und kann es nutzen oder verkaufen."),
    REDUCTION(List.of("kapitalherabsetzung"), "steht bei %s eine Kapitalherabsetzung an, dabei werden oft Aktien zusammengelegt",
            "Die Firma verringert ihr Grundkapital, oft nach hohen Verlusten. Dabei werden häufig mehrere Aktien zu einer zusammengelegt."),
    OTHER(List.of(), "ändert sich etwas an den Aktien von %s", "Die Firma ändert etwas an ihren Aktien. Was genau, steht in ihrer eigenen Mitteilung.");

    /** What happens to warrants and certificates on the share. */
    static final String PRODUCTS = "Bei Optionsscheinen und Zertifikaten darauf passt der Emittent Basispreis und Bezugsverhältnis an.";

    private final List<String> words;
    private final String announced;
    private final String meaning;

    CapitalStep(List<String> words, String announced, String meaning) {
        this.words = words;
        this.announced = announced;
        this.meaning = meaning;
    }

    /** The step an entry announces: its own words first, else what its kind says. */
    public static CapitalStep of(CalendarEntry entry) {
        String text = entry.timing().rawText().toLowerCase(Locale.GERMAN);
        for (CapitalStep step : values()) if (step.words.stream().anyMatch(text::contains)) return step;
        return entry.kind() == EventKind.STOCK_SPLIT ? SPLIT : OTHER;
    }

    /** The rest of a sentence that begins with a day, e.g. "wird die Aktie von Demo Chemie geteilt, der Kurs sinkt ...". */
    public String announced(String company) {
        return announced.formatted(company);
    }

    /** What it means for a shareholder. */
    public String meaning() {
        return meaning;
    }
}
