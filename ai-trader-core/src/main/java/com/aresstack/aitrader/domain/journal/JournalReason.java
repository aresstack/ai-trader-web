package com.aresstack.aitrader.domain.journal;

import java.util.List;
import java.util.Locale;

/**
 * Why somebody bought, roughly: purchases with the same reason can be compared. The names are stored, never rename one.
 * The user writes a sentence; the reason is read out of it and can be corrected.
 */
public enum JournalReason {
    PULLBACK("Rücksetzer", "rücksetzer", "ruecksetzer", "gefallen", "dip", "abverkauf", "überverkauft", "erholung", "korrektur", "billig"),
    BREAKOUT("Ausbruch", "ausbruch", "ausgebrochen", "ausbricht", "durchbruch", "neues hoch", "allzeithoch", "über den widerstand"),
    REPORT("Quartalszahlen", "quartalszahlen", "zahlen", "bilanz", "earnings", "ausblick", "prognose"),
    NEWS("Nachricht", "nachricht", "meldung", "news", "analyst", "kursziel", "hochgestuft", "notenbank", "zinsen", "übernahme"),
    CHART("Chartsignal", "chart", "muster", "kerze", "indikator", "rsi", "macd", "unterstützung", "signal", "strategie", "linie"),
    TREND("Trend", "trend", "läuft gut", "momentum", "steigt seit"),
    VALUE("Günstig bewertet", "bewertung", "kgv", "unterbewertet", "dividende", "langfristig"),
    TIP("Tipp", "tipp", "empfehlung", "forum", "video", "youtube", "freund", "kollege", "börsenbrief", "gelesen"),
    FEELING("Bauchgefühl", "bauch", "gefühl", "langeweile", "lust", "einfach so", "nicht verpassen", "fomo", "zurückholen");

    private final String label;
    private final List<String> words;

    JournalReason(String label, String... words) {
        this.label = label;
        this.words = List.of(words);
    }

    public String label() {
        return label;
    }

    /** The reason a sentence names first; {@code null} when it names none of them. */
    public static JournalReason in(String sentence) {
        String text = sentence == null ? "" : sentence.toLowerCase(Locale.GERMAN);
        JournalReason found = null;
        int at = Integer.MAX_VALUE;
        for (JournalReason reason : values()) {
            for (String word : reason.words) {
                int place = place(text, word);
                if (place >= 0 && place < at) {
                    at = place;
                    found = reason;
                }
            }
        }
        return found;
    }

    /** Where a word begins in the text; words of others that merely contain it do not count. */
    private static int place(String text, String word) {
        for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + 1)) {
            boolean begins = at == 0 || !Character.isLetter(text.charAt(at - 1));
            int after = at + word.length();
            // Short words are whole words: "dip" is not in "Diplom". Longer ones may go on, German likes to.
            boolean ends = word.length() > 4 || after == text.length() || !Character.isLetter(text.charAt(after));
            if (begins && ends) return at;
        }
        return -1;
    }
}
