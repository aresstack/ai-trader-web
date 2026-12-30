package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WordFinder;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.domain.world.CaseDirection;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads a headline by its words: what it is about, which companies and countries it names, whether it only passes on
 * a rumour. The lists are those of the world situation and of the briefing, so every window means the same by a theme.
 */
public final class HeadlineReader {
    /** What agencies put in front of a headline; it says nothing about the event. */
    private static final Pattern LABEL = Pattern.compile("^(simulierte meldung|simulated headline|demo|aktie im fokus( \\d+)?|aktien im fokus( \\d+)?"
            + "|analyse-flash|roundup( \\d+)?|update( \\d+)?|kreise|presse|bericht|eqs-[a-z]+|dgap-[a-z]+|ots|wdh( \\d+)?|berichtigung|korrektur"
            + "|eilmeldung|exclusive|exklusiv|breaking|analysis|zusammenfassung|gesamt|nachricht)\\s*(/[^:]{0,24})?:\\s*", Pattern.CASE_INSENSITIVE);
    private static final Set<String> STOP_WORDS = Set.of("the", "a", "an", "of", "to", "in", "on", "for", "and", "or", "as", "at", "by", "with",
            "from", "is", "are", "its", "it", "after", "amid", "over", "that", "this", "has", "have", "will", "be", "new", "says", "said", "der", "die",
            "das", "den", "dem", "des", "und", "im", "auf", "mit", "von", "vom", "zu", "zum", "zur", "für", "nach", "ein", "eine", "einen", "einer", "am",
            "bei", "aus", "ist", "sich", "wird", "werden", "auch", "vor", "über", "um", "update", "roundup", "ag", "se", "inc", "corp", "plc");
    private static final Pattern RUMOUR = Pattern.compile("^(kreise|presse|bericht|insider)\\b|\\b(gerüchte?n?|kreisen|laut (medien|bericht|presse|insidern)"
            + "|medienbericht|reportedly|sources( say| said)?|people familiar|in talks|said to|mulls?|weighs|explor(es|ing)|considers|considering|erwägt"
            + "|soll angeblich|offenbar|angeblich)\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
    /** Reports about a whole market; the companies they name are examples, not what the report is about. */
    private static final Pattern MARKET = Pattern.compile("^(aktien (frankfurt|new york|europa|asien|wien|schweiz|osteuropa|deutschland|usa)|aktienmarkt|börse(n)?\\b"
            + "|devisen|(us|deutsche|euro)-?\\s?anleihen|rohstoffe|dax\\b|mdax\\b|dow jones|wall street|s&p 500|nasdaq\\b|stocks\\b|(european|asian|us|u\\.s\\.) (shares|stocks)"
            + "|stock market|futures|morning bid|marktbericht|tagesvorschau|wochenvorschau|ausblick:|presseschau|pressespiegel|premarket|marktüberblick)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    /** Themes where headlines of the same hours that point the same way are about the same thing: a decision, a figure, a price. */
    private static final Set<String> ONE_AT_A_TIME = Set.of("Zinsen", "Konjunktur", "Zölle", "Energie und Rohstoffe");
    /** Industries that belong to a theme of the world situation whatever a headline about their companies says. */
    private static final Map<String, String> THEME_OF = Map.ofEntries(Map.entry("halbleiter", "Chips und KI"), Map.entry("chipausruester", "Chips und KI"),
            Map.entry("rechenzentren", "Chips und KI"), Map.entry("oelgas", "Energie und Rohstoffe"), Map.entry("gas", "Energie und Rohstoffe"),
            Map.entry("raffinerien", "Energie und Rohstoffe"), Map.entry("pipelines", "Energie und Rohstoffe"), Map.entry("oelservice", "Energie und Rohstoffe"),
            Map.entry("versorger", "Energie und Rohstoffe"), Map.entry("erneuerbare", "Energie und Rohstoffe"), Map.entry("gold", "Energie und Rohstoffe"),
            Map.entry("metalle", "Energie und Rohstoffe"), Map.entry("ruestung", "Krieg und Sicherheit"));

    private final WorldTopics topics;
    private final HeadlinePlaces places;
    private final Companies companies;

    public HeadlineReader(WorldTopics topics, HeadlinePlaces places, Companies companies) {
        this.topics = topics;
        this.places = places;
        this.companies = companies;
    }

    public Companies companies() {
        return companies;
    }

    /**
     * Every theme a story can be filtered by.
     *
     * @param company what is reported about companies, e.g. "Übernahmen"
     * @param world   the themes of the world situation, by the same names
     */
    public record Themes(List<String> company, List<String> world) {
        public Themes {
            company = List.copyOf(company);
            world = List.copyOf(world);
        }
    }

    public Themes themes() {
        return new Themes(StoryMaker.COMPANY_THEMES, topics.themes().stream().filter(theme -> !StoryMaker.COMPANY_THEMES.contains(theme)).toList());
    }

    /** The headline without the label an agency puts in front, e.g. without "ROUNDUP 2:". */
    public static String plain(String title) {
        String text = title == null ? "" : title.strip();
        for (int i = 0; i < 3; i++) {
            String shorter = LABEL.matcher(text).replaceFirst("");
            if (shorter.isBlank() || shorter.equals(text)) break;
            text = shorter;
        }
        return text;
    }

    /**
     * @param publisher   who published it; a release of the Federal Reserve is about the United States even when its title does not say so
     * @param countryTags countries the source tagged it with, as they came
     */
    public HeadlineTraits read(String title, String publisher, List<String> countryTags) {
        String plain = plain(title);
        Map<String, List<WordFinder.Hit>> named = places.named(plain);
        Set<String> about = places.tagged(countryTags);
        about.addAll(places.countries(publisher));
        List<WorldTopics.Match> matches = topics.match(plain, named, about);
        Set<String> themes = new LinkedHashSet<>();
        Set<String> events = new HashSet<>();
        boolean decided = false;
        for (WorldTopics.Match match : matches) {
            themes.add(match.topic().theme());
            CaseDirection direction = topics.direction(match.topic(), plain);
            if (direction == CaseDirection.OPEN) continue;
            decided = true;
            if (ONE_AT_A_TIME.contains(match.topic().theme())) events.add(match.caseId() + " " + direction);
        }
        Set<String> mentioned = companies.named(plain);
        Set<String> countries = new LinkedHashSet<>(places.countries(plain));
        countries.addAll(about);
        return new HeadlineTraits(words(plain), NewsRanking.topic(plain), RUMOUR.matcher(title).find(), NewsRanking.mandatory(title),
                NewsRanking.routine(title), MARKET.matcher(plain).find(), mentioned, themes, events, decided, countries);
    }

    /** The theme a company's news belong to by its industry; empty for most. */
    public Set<String> themesOf(String isin) {
        Set<String> themes = new LinkedHashSet<>();
        companies.find(isin).map(Company::main).map(THEME_OF::get).ifPresent(themes::add);
        return themes;
    }

    /** The telling words in a plain form: small letters, no endings that only show number or case. */
    static Set<String> words(String title) {
        Set<String> words = new HashSet<>();
        Arrays.stream(title.toLowerCase(Locale.ROOT).replaceAll("(?<=\\d)[.,](?=\\d)", "_").replaceAll("[^\\p{L}\\p{Nd}_]+", " ").strip().split(" "))
                .filter(word -> word.length() > 1 && !STOP_WORDS.contains(word)).map(HeadlineReader::stem).forEach(words::add);
        return words;
    }

    private static String stem(String word) {
        if (Character.isDigit(word.charAt(0))) return word;
        if (word.length() > 6 && (word.endsWith("en") || word.endsWith("er") || word.endsWith("es") || word.endsWith("em"))) return word.substring(0, word.length() - 2);
        if (word.length() > 4 && (word.endsWith("s") || word.endsWith("e") || word.endsWith("n")) && !word.endsWith("ss")) return word.substring(0, word.length() - 1);
        return word;
    }
}
