package com.aresstack.aitrader.domain.alerts;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What an advisor says aloud about an alarm that went off: one sentence for the ear, with the name people use and
 * without the signs a voice stumbles over. "Demo Industrie ist unter 200 Euro gefallen, minus 3,1 Prozent, seit den
 * Zahlen von heute Morgen."
 */
public final class AlertSpeech {
    /** What stands behind a company's name in the lists of the exchanges and what nobody says. */
    private static final Set<String> FORMS = Set.of("AG", "SE", "KGAA", "O.N.", "ON", "N.A.", "NA", "INC", "INC.", "CORP", "CORP.", "PLC",
            "NV", "N.V.", "SA", "S.A.", "SPA", "S.P.A.", "LTD", "LTD.", "CO", "CO.", "&", "AB", "ASA", "OYJ", "A/S", "VZ", "VZ.", "VZO", "VZO.",
            "ST", "ST.", "NAMENS-AKTIEN", "INHABER-AKTIEN", "REGISTERED", "SHARES");

    private AlertSpeech() {
    }

    /**
     * @param dayChange the change of the day in percent, or null
     * @param reason    what the price has moved since, as {@link com.aresstack.aitrader.application.alerts.AlertReason#spoken}; may be empty
     */
    public static String of(Alert alert, BigDecimal dayChange, String reason) {
        AlertHit hit = alert.last();
        if (hit == null) return "";
        String sentence = hit.sentence();
        StringBuilder words = new StringBuilder(alert.name().isEmpty() ? sentence
                : name(alert.name()) + (sentence.startsWith(":") ? "" : " ") + sentence);
        boolean price = alert.condition().needs().contains(AlertNeed.PRICE);
        if (price && dayChange != null && !sentence.contains("%")) {
            words.append(reason.isEmpty() && !sentence.contains("heute") ? ", heute " : ", ").append(AlertText.signedPercent(dayChange.doubleValue()));
        }
        if (price && !reason.isEmpty()) words.append(", ").append(reason);
        String said = aloud(words.toString());
        return said.isEmpty() || said.matches(".*[.!?]") ? said : said + ".";
    }

    /** "Demo Industrie" for "DEMO INDUSTRIE AG NA O.N.". */
    public static String name(String listed) {
        List<String> words = new ArrayList<>(Arrays.asList(listed.strip().split("\\s+")));
        while (words.size() > 1 && FORMS.contains(words.getLast().toUpperCase(Locale.ROOT))) words.removeLast();
        words.replaceAll(AlertSpeech::plain);
        return String.join(" ", words);
    }

    /** A voice spells out capitals; an abbreviation such as SAP or BASF wants that, a whole name does not. */
    private static String plain(String word) {
        if (word.length() < 5 || !word.equals(word.toUpperCase(Locale.ROOT)) || word.chars().anyMatch(Character::isDigit)) return word;
        StringBuilder plain = new StringBuilder(word.length());
        boolean start = true;
        for (char letter : word.toCharArray()) {
            plain.append(start ? letter : Character.toLowerCase(letter));
            start = !Character.isLetter(letter);
        }
        return plain.toString();
    }

    /** Writes out what is only a sign on paper. */
    static String aloud(String text) {
        return text.replaceAll("(\\d)\\.(\\d{3})(?!\\d)", "$1$2").replaceAll("(\\d),0+(?!\\d)", "$1")
                .replace("€", "Euro").replace("$", "Dollar").replace("£", "Pfund").replace("Pkt.", "Punkte").replace("%", "Prozent")
                .replaceAll("(^|\\s)[−–-](?=\\d)", "$1minus ").replaceAll("(^|\\s)\\+(?=\\d)", "$1plus ")
                .replaceAll("[„“”\"()]", "").replaceAll("\\s+", " ").replace(" ,", ",").strip();
    }
}
