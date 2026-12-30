package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.domain.insider.InsiderTransaction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reports of insiders in plain German: the code of a deal as a word with what lies behind it, and the English function
 * as what the person does. Nothing here says whether the share is worth buying.
 */
public final class InsiderWords {
    private record Kind(String name, String meaning) {
    }

    /** What is neither a purchase nor a sale, by the letters the US authority gives it. */
    private static final Map<String, Kind> OTHERS = Map.of(
            "F", new Kind("Steuern bezahlt", "Die Firma hat einen Teil der Aktien behalten, um damit Steuern oder den Preis von Optionen zu bezahlen. An der Börse hat niemand verkauft."),
            "G", new Kind("Geschenk", "Verschenkt oder geschenkt bekommen, oft innerhalb der Familie oder an eine Stiftung."),
            "D", new Kind("An die Firma zurück", "Die Aktien gingen zurück an die Firma und nicht an die Börse."),
            "W", new Kind("Erbe", "Geerbt oder vererbt."),
            "L", new Kind("Kleiner Kauf", "Ein Kauf, der so klein ist, dass er erst später gemeldet werden muss."),
            "U", new Kind("Übernahme", "Bei einer Übernahme an den Käufer der Firma abgegeben."),
            "I", new Kind("Umgeschichtet", "Innerhalb eines Vorsorgeplans der Firma umgeschichtet."),
            "E", new Kind("Verfallen", "Eine Option ist abgelaufen."),
            "H", new Kind("Verfallen", "Eine Option ist abgelaufen."));
    private static final Kind OTHER = new Kind("Anderer Vorgang", "Weder ein Kauf noch ein Verkauf an der Börse.");

    /** Functions by the words US reports use for them, the most telling first. */
    private static final Map<Pattern, String> OFFICES = offices();
    private static final Pattern BOARD = Pattern.compile("(?i)^(?:director|member of (?:the )?board(?: of directors)?)(?:\\s*,\\s*|$)");
    private static final Pattern OWNER = Pattern.compile("(?i),?\\s*(?:10\\s?%|10 percent|ten percent)\\s*(?:beneficial\\s*)?(?:owner|stockholder|shareholder|holder)");

    private InsiderWords() {
    }

    private static Map<Pattern, String> offices() {
        Map<Pattern, String> all = new LinkedHashMap<>();
        all.put(words("chief executive|ceo|co-ceo"), "Vorstandsvorsitz");
        all.put(words("chief financial|cfo"), "Finanzvorstand");
        all.put(words("chief operating|coo"), "Vorstand Tagesgeschäft");
        all.put(words("general counsel|chief legal|clo"), "Leitung Recht");
        all.put(words("chief accounting|principal accounting|cao|controller"), "Leitung Buchhaltung");
        all.put(words("chief technology|chief information|chief digital|chief product|chief scientific|cto|cio|cso"), "Leitung Technik");
        all.put(words("chief human|chief people|chro"), "Leitung Personal");
        all.put(words("chief marketing|chief commercial|chief revenue|chief sales|cmo|cro"), "Leitung Vertrieb");
        all.put(words("chair|chairman|chairwoman|chairperson"), "Vorsitz Verwaltungsrat");
        // Some reports name the office only in a footnote.
        all.put(words("officer|president|vice president|evp|svp|vp|chief|secretary|treasurer|head of|see remarks?|see footnotes?|see explanation"), "Führungskraft");
        all.put(words("affiliate|other"), "Der Firma verbunden");
        return all;
    }

    private static Pattern words(String any) {
        return Pattern.compile("(?i)(?<![\\p{L}])(?:" + any + ")(?![\\p{L}])");
    }

    // ── The deal ──────────────────────────────────────────────

    /** What kind of deal it is, short enough for a column. */
    public static String kind(InsiderTransaction line) {
        return switch (line.type()) {
            case PURCHASE -> line.derivative() ? "Optionen gekauft" : "Kauf";
            case SALE -> line.derivative() ? "Optionen verkauft" : "Verkauf";
            case PLANNED_SALE -> "Verkauf angekündigt";
            case OPTION_EXERCISE -> "Optionen eingelöst";
            case GRANT -> line.derivative() ? "Optionen erhalten" : "Aktien erhalten";
            case OTHER -> OTHERS.getOrDefault(code(line), OTHER).name();
            case UNKNOWN -> "Unklar";
        };
    }

    /** What that means, in one or two sentences. */
    public static String meaning(InsiderTransaction line) {
        return switch (line.type()) {
            case PURCHASE -> "Freiwillig gekauft und mit eigenem Geld bezahlt.";
            case SALE -> "Verkauft und das Geld bekommen. Dafür gibt es viele Gründe, zum Beispiel Steuern, ein Hauskauf oder ein fester Plan.";
            case PLANNED_SALE -> "Der Verkauf ist angekündigt. Ob er schon stattgefunden hat, steht erst in einer weiteren Meldung.";
            case OPTION_EXERCISE -> "Optionen aus dem Gehalt in Aktien getauscht, meist weit unter dem Kurs an der Börse. Das ist kein Kauf am Markt.";
            case GRANT -> "Ein Teil des Gehalts. Bezahlt hat die Person dafür nichts.";
            case OTHER -> OTHERS.getOrDefault(code(line), OTHER).meaning();
            case UNKNOWN -> line.code().isBlank() ? "Die Meldung sagt nicht, was für ein Geschäft das war."
                    : "Die Meldung nennt nur das Kürzel „" + line.code() + "“. Was es heißt, ist nicht bekannt.";
        };
    }

    private static String code(InsiderTransaction line) {
        return line.code().strip().toUpperCase(Locale.ROOT);
    }

    // ── The person ────────────────────────────────────────────

    /** What the person does at the company; a function without a German word stays as the report names it. */
    public static String function(String role) {
        String rest = role == null ? "" : role.strip();
        if (rest.isEmpty()) return "";
        Set<String> parts = new LinkedHashSet<>();
        boolean owner = OWNER.matcher(rest).find();
        rest = OWNER.matcher(rest).replaceAll("").strip();
        // Reports name the seat on the board first and then the office: "Director, Chief Executive Officer".
        boolean seat = BOARD.matcher(rest).find();
        rest = BOARD.matcher(rest).replaceFirst("").strip();
        if (!rest.isEmpty()) {
            String office = rest;
            parts.add(OFFICES.entrySet().stream().filter(entry -> entry.getKey().matcher(office).find()).map(Map.Entry::getValue).findFirst().orElse(office));
        }
        // Whoever leads the board sits on it.
        if (seat && !parts.contains("Vorsitz Verwaltungsrat")) parts.add("Verwaltungsrat");
        if (owner) parts.add("Großaktionär");
        return String.join(", ", parts);
    }

    /** A name in readable letters, for US reports often shout it. The order of its parts stays as reported. */
    public static String person(String name) {
        List<String> people = new ArrayList<>();
        for (String one : name.strip().split("\\s*/\\s*")) people.add(calm(one));
        return String.join(" / ", people);
    }

    private static final Set<String> SHORT = Set.of("LLC", "LP", "LLP", "II", "III", "IV", "AG", "SE", "SA", "NV", "BV", "USA", "GP");

    private static String calm(String name) {
        if (!name.equals(name.toUpperCase(Locale.ROOT)) || name.length() < 4) return name;
        StringBuilder calm = new StringBuilder(name.length());
        for (String word : name.split("(?<=\\s)|(?=\\s)")) {
            boolean first = true;
            for (char letter : word.toCharArray()) {
                calm.append(first || SHORT.contains(word) ? letter : Character.toLowerCase(letter));
                first = !Character.isLetter(letter);
            }
        }
        return calm.toString();
    }
}
