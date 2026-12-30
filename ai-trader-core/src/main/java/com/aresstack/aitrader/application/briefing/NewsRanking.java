package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsScope;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Which of many headlines about one security matter: results and forecasts, takeovers, lawsuits and approvals
 * before contracts and appointments, and all of them before chart commentary and lists of "stocks to watch".
 * Judged by the headline's words alone, so the order can be explained and never costs anything.
 */
public final class NewsRanking {
    /** What a headline is about, the heaviest first. */
    public enum Topic {
        INSOLVENCY("Insolvenz", 8, "insolven|bankrupt|chapter 11|zahlungsunfähig|gläubigerschutz"),
        TAKEOVER("Übernahme", 7, "übernahme|übernimmt|fusion|takeover|acqui(re|sition)|\\bmerger?\\b|buyout|to buy\\b|kaufangebot"),
        FORECAST("Prognose", 7, "prognose|ausblick|gewinnwarnung|jahresziel|guidance|outlook|forecast|profit warning|(raises|cuts|lowers|lifts) .*(view|target|expectations)"),
        RESULTS("Zahlen", 6, "quartal|\\bzahlen\\b|ergebnis|umsatz|gewinn (steigt|sinkt|bricht)|bilanz|earnings|results|revenue|\\beps\\b|\\bq[1-4]\\b|beats|misses|tops estimates"),
        APPROVAL("Zulassung", 6, "zulassung|\\bfda\\b|approv|\\bstudie\\b|\\btrial\\b|\\bphase (2|3|ii|iii)\\b"),
        LEGAL("Rechtsstreit", 5, "klage|verklagt|ermittl|untersuchung|bußgeld|strafe|kartell|lawsuit|\\bsue[sd]?\\b|probe|investigat|\\bfined?\\b|settle|antitrust|\\bban(s|ned)?\\b|verbot"),
        RECALL("Rückruf", 5, "rückruf|\\brecall|datenleck|data breach|hackerangriff|cyberangriff|\\bhack"),
        CAPITAL("Kapital", 4, "dividende|rückkauf|kapitalerhöhung|aktiensplit|dividend|buyback|repurchase|stock split|share split|offering|platzierung"),
        ADVICE("Analysten", 4, "kursziel|stuft|hochstuf|abstuf|downgrade|upgrade|price target|initiates coverage|einstufung"),
        PEOPLE("Führung", 4, "\\bceo\\b|\\bcfo\\b|vorstandschef|konzernchef|finanzchef|rücktritt|tritt zurück|resign|steps down|appoints|names .* (chief|ceo|cfo)"),
        JOBS("Arbeitsplätze", 4, "stellenabbau|entlass|layoff|job cuts|streik|\\bstrike\\b"),
        ORDER("Auftrag", 3, "auftrag|vertrag|partnerschaft|kooperation|contract|\\bdeal\\b|partnership|\\border\\b"),
        MOVE("Kursbewegung", 3, "aktie im fokus|aktien? (fällt|fallen|steigt|steigen|bricht|springt|stürzt)|shares (fall|drop|slump|plunge|rise|jump|surge|soar|climb|slide|tumble)|stock (falls|drops|slumps|plunges|rises|jumps|surges|soars|slides|tumbles)");

        private final String label;
        private final int weight;
        private final Pattern words;

        Topic(String label, int weight, String words) {
            this.label = label;
            this.weight = weight;
            this.words = Pattern.compile(words, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
        }

        public String label() {
            return label;
        }

        public int weight() {
            return weight;
        }
    }

    private static final Pattern MANDATORY = Pattern.compile("\\b(ad[- ]?hoc|eqs-adhoc|dgap-adhoc|8-k|insiderinformation)\\b", Pattern.CASE_INSENSITIVE);
    /** Overviews, chart commentary, product advertising and routine notices. */
    private static final Pattern NOISE = Pattern.compile("to watch|should you buy|better buy|stocks? to buy|\\b\\d+ (top |best |cheap )?(stocks|aktien)\\b"
            + "|chartanalyse|chart-check|charttechnik|technische analyse|optionsschein|zertifikat|knock-out|turbo|hebelprodukt|stimmrecht|eqs-pvr"
            + "|gesamtstimmrecht|analysten-einstufungen|index-flash|xetra-(start|schluss)|tagesausblick|wochenausblick|börsentag|musterdepot"
            + "|is it (too late|a buy)|here's why|motley", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern GERMAN = Pattern.compile("[äöüß]|\\b(der|die|das|und|für|mit|von|nach|bei|auf|im|ein|eine|aktie|aktien|zahlen|meldung|gegen|wegen|legt|meldet|hebt|senkt|steigt|fällt)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern ENGLISH = Pattern.compile("\\b(the|and|for|with|of|after|as|to|its|shares|stock|stocks|reports|announces|says|by|on|from|is|are|results|amid)\\b", Pattern.CASE_INSENSITIVE);

    /**
     * One headline with what it is about.
     *
     * @param topic   null when its words name none
     * @param german  true when the headline is written in German
     * @param weight  how much it matters, without its age
     * @param reports how many further publishers carried the same story
     */
    public record Ranked(String id, Instant time, String headline, String source, String url, boolean german, Topic topic, int weight, int reports) {
    }

    private NewsRanking() {
    }

    /**
     * The headlines that concern the security, heaviest first; equally heavy ones newest first.
     *
     * @param entries      the combined list; entries without a link to the security are left out
     * @param instrumentId id the entries about the security are tagged with
     * @param name         name of the company; a headline that names it beats one that only lists it
     */
    public static List<Ranked> of(Collection<NewsEntry> entries, String instrumentId, String name, Instant now) {
        List<Ranked> ranked = new ArrayList<>();
        Set<String> said = new HashSet<>();
        String[] words = nameWords(name);
        for (NewsEntry entry : entries) {
            if (!entry.headline().mentions(instrumentId) || entry.headline().time().isAfter(now)) continue;
            if (!said.add(gist(entry.headline().headline()))) continue;
            ranked.add(rank(entry, words));
        }
        ranked.sort(Comparator.comparingDouble((Ranked item) -> score(item, now)).reversed().thenComparing(Comparator.comparing(Ranked::time).reversed()));
        return ranked;
    }

    private static Ranked rank(NewsEntry entry, String[] nameWords) {
        // Among reports about the same story a German one reads best; the first report is the fallback.
        NewsEntry shown = german(entry) ? entry : entry.similar().stream().filter(NewsRanking::german).findFirst().orElse(entry);
        String text = entry.headline().headline();
        Topic topic = topic(text);
        int weight = topic == null ? 1 : topic.weight();
        if (MANDATORY.matcher(text).find()) weight += 3;
        if (NOISE.matcher(text).find()) weight -= 6;
        if (names(text, nameWords)) weight += 2;
        else if (entry.links().stream().anyMatch(link -> link.scope() == NewsScope.COMPANY && !link.certain())) weight -= 2;
        weight += Math.min(3, entry.similar().size());
        return new Ranked(shown.id(), entry.headline().time(), shown.headline().headline(), shown.headline().source(), shown.url(), german(shown),
                topic, weight, entry.similar().size());
    }

    /** Old news lose weight: a day old still counts in full, a week old only when it was important. */
    private static double score(Ranked item, Instant now) {
        double days = Math.max(0, Duration.between(item.time(), now).toHours() / 24.0);
        return item.weight() - (days <= 1 ? 0 : Math.min(8, (days - 1) * 0.6)) + (item.german() ? 0.4 : 0);
    }

    /** What a headline is about; the heaviest topic its words name, null when they name none. */
    public static Topic topic(String headline) {
        for (Topic topic : Topic.values()) if (topic.words.matcher(headline).find()) return topic;
        return null;
    }

    /** Whether a headline is a notice the company had to publish at once. */
    public static boolean mandatory(String headline) {
        return MANDATORY.matcher(headline).find();
    }

    /** Whether a headline is an overview, chart commentary, product advertising or a routine notice. */
    public static boolean routine(String headline) {
        return NOISE.matcher(headline).find();
    }

    private static boolean german(NewsEntry entry) {
        return entry.language().isBlank() ? german(entry.headline().headline()) : entry.language().toLowerCase(Locale.ROOT).startsWith("de");
    }

    /** Whether a text reads German, by its small words and umlauts. */
    public static boolean german(String text) {
        return count(GERMAN, text) >= Math.max(1, count(ENGLISH, text));
    }

    private static int count(Pattern pattern, String text) {
        return (int) pattern.matcher(text).results().count();
    }

    /** The telling words of a company name: "Demo US Corp" is found by "demo us", not by "corp". */
    private static String[] nameWords(String name) {
        if (name == null) return new String[0];
        return java.util.Arrays.stream(name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd} ]", " ").split("\\s+"))
                .filter(word -> !word.isBlank() && !word.matches("ag|se|inc|corp|corporation|co|company|plc|ltd|nv|sa|kgaa|gmbh|vz|vorzugsaktien|namens|inhaber|stammaktien|aktien|aktie|on|o|n|dl|the|group|holding|holdings|class|cl|a|b|c|reg|registered|shares"))
                .limit(2).toArray(String[]::new);
    }

    private static boolean names(String headline, String[] words) {
        if (words.length == 0) return false;
        String text = headline.toLowerCase(Locale.ROOT);
        return text.contains(words[0]) && (words[0].length() >= 4 || words.length == 1 || text.contains(words[1]));
    }

    /** The start of a headline without punctuation: the same story from the same agency is said once. */
    private static String gist(String headline) {
        String plain = headline.toLowerCase(Locale.ROOT).replaceAll("^(aktie im fokus( \\d)?|roundup( \\d)?|update( \\d)?|simulierte meldung|kreise|presse)\\s*:?\\s*", "")
                .replaceAll("[^\\p{L}\\p{Nd}]+", " ").strip();
        return plain.length() > 60 ? plain.substring(0, 60) : plain;
    }
}
