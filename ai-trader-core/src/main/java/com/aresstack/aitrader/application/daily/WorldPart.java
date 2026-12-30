package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * World affairs of the period: which subjects the news are about, one headline for each, and which industries
 * and which of the user's own securities feel it. Counted by the headlines' words, so every sentence can be traced
 * back to the reports behind it.
 */
final class WorldPart {
    private static final int THEMES = 3;
    private static final int READ_THEMES = 2;
    private static final int HEADLINES = 3;
    /** Countries with an article or in the plural, the way "aus …" needs them. */
    private static final Map<String, String> FROM = Map.ofEntries(Map.entry("US", "den USA"), Map.entry("NL", "den Niederlanden"), Map.entry("CH", "der Schweiz"),
            Map.entry("TR", "der Türkei"), Map.entry("UA", "der Ukraine"), Map.entry("SK", "der Slowakei"), Map.entry("IR", "dem Iran"), Map.entry("IQ", "dem Irak"),
            Map.entry("LB", "dem Libanon"), Map.entry("SD", "dem Sudan"), Map.entry("YE", "dem Jemen"), Map.entry("VA", "dem Vatikan"), Map.entry("MN", "der Mongolei"),
            Map.entry("AE", "den Vereinigten Arabischen Emiraten"), Map.entry("PH", "den Philippinen"), Map.entry("CZ", "Tschechien"), Map.entry("EU", "der EU"),
            Map.entry("DO", "der Dominikanischen Republik"), Map.entry("CD", "der Demokratischen Republik Kongo"), Map.entry("CF", "der Zentralafrikanischen Republik"));

    private final DailyInputs in;
    private final WorldCountries countries;
    private final PartDraft draft = new PartDraft(DailySection.WORLD);
    private int weight = 100;

    private WorldPart(DailyInputs in, WorldCountries countries) {
        this.in = in;
        this.countries = countries;
    }

    static PartDraft of(DailyInputs in, WorldCountries countries) {
        return new WorldPart(in, countries).draft();
    }

    private record Story(WorldTheme theme, List<DailyInputs.Headline> headlines, double score) {
    }

    private PartDraft draft() {
        List<Story> stories = stories();
        int told = 0;
        for (Story story : stories) {
            if (told == THEMES) break;
            boolean aloud = told < READ_THEMES;
            theme(story, aloud);
            told++;
        }
        if (stories.isEmpty()) {
            String since = since();
            draft.say(in.headlines().isEmpty()
                    ? DailyFact.of(DailySection.WORLD, "Zur Weltlage liegen " + since + " keine Meldungen vor.", weight--)
                    : DailyFact.of(DailySection.WORLD, "Politisch war es " + since + " ruhig, keine Meldung betrifft die Märkte als Ganzes.", weight--)
                    .from(in.headlines().size() + " gelesene Meldungen", in.now(), "").shownIn(DailyPlace.of(DailyPlace.Window.WORLD)));
        }
        return draft;
    }

    /** What the news are about, the most telling subject first. News about one company count less than news about a country. */
    private List<Story> stories() {
        Map<WorldTheme, List<DailyInputs.Headline>> byTheme = new EnumMap<>(WorldTheme.class);
        Set<String> said = new LinkedHashSet<>();
        for (DailyInputs.Headline headline : in.headlines()) {
            if (!said.add(gist(headline.text()))) continue;
            WorldTheme.of(headline.text()).ifPresent(theme -> byTheme.computeIfAbsent(theme, key -> new ArrayList<>()).add(headline));
        }
        List<Story> stories = new ArrayList<>();
        byTheme.forEach((theme, headlines) -> {
            double score = 0;
            for (DailyInputs.Headline headline : headlines) score += headline.company() ? 0.25 : headline.countries().isEmpty() ? 0.6 : 1;
            // A subject only companies talk about is no world affair.
            if (score >= 0.6) stories.add(new Story(theme, headlines, theme.weight() * Math.sqrt(score)));
        });
        stories.sort(Comparator.comparingDouble(Story::score).reversed());
        return stories;
    }

    private void theme(Story story, boolean aloud) {
        WorldTheme theme = story.theme();
        List<DailyInputs.Headline> best = story.headlines().stream().sorted(Comparator.comparing((DailyInputs.Headline headline) -> !headline.german())
                .thenComparing(DailyInputs.Headline::company).thenComparing(headline -> headline.countries().isEmpty())
                .thenComparing(headline -> headline.time() == null ? Instant.MIN : headline.time(), Comparator.reverseOrder())).toList();
        List<String> places = places(story.headlines());
        int count = story.headlines().size();
        String where = places.isEmpty() ? "" : ", vor allem aus " + DailyText.list(places);
        String statement = count == 1 ? theme.title() + ": eine Meldung " + since() + (places.isEmpty() ? "" : " aus " + DailyText.list(places)) + "."
                : theme.title() + ": " + count + " Meldungen " + since() + where + ".";
        String country = story.headlines().stream().flatMap(headline -> headline.countries().stream()).findFirst().orElse("");
        DailyPlace place = new DailyPlace(DailyPlace.Window.WORLD, mostNamed(story.headlines(), country));
        List<DailyFact> behind = new ArrayList<>();
        behind.add(draft.fact(DailyFact.of(DailySection.WORLD, theme.title(), statement, weight--).from("eigene Auswertung der Meldungen", in.now(), "").shownIn(place)));
        StringBuilder line = new StringBuilder(statement);
        int shown = 0;
        for (DailyInputs.Headline headline : best) {
            if (shown == HEADLINES) break;
            String text = headline.text().replaceAll("[.\\s]+$", "").replace("„", "").replace("“", "").replace("\"", "");
            String said = "„" + text + "“" + (headline.source().isBlank() ? "" : ", meldet " + headline.source()) + ".";
            DailyFact fact = draft.fact(DailyFact.of(DailySection.WORLD, theme.title(), said, weight--).named(countryNames(headline))
                    .from(headline.source(), headline.time(), headline.url()).shownIn(place));
            // A German voice cannot read an English headline; the advisor may put it into German words.
            if (shown == 0 && headline.german()) {
                behind.add(fact);
                line.append(' ').append(said);
            }
            shown++;
        }
        DailyFact consequence = draft.fact(DailyFact.of(DailySection.WORLD, theme.title(), theme.consequence(), weight--).named(theme.industries())
                .from("allgemeine Erfahrung", null, "").shownIn(place));
        behind.add(consequence);
        line.append(' ').append(theme.consequence());
        DailyFact mine = mine(theme);
        if (mine != null) {
            behind.add(mine);
            line.append(' ').append(mine.statement());
        }
        if (aloud) draft.line(line.toString(), behind);
    }

    /** Which of the user's own securities belong to the industries concerned. */
    private DailyFact mine(WorldTheme theme) {
        Map<String, List<String>> names = ValuePart.names(in);
        List<String> concerned = new ArrayList<>();
        List<String> called = new ArrayList<>();
        for (DailyInputs.Value value : in.values()) {
            DailyInputs.Value company = value.derivative() ? value.underlying() : value;
            if (company == null || company.industry().isEmpty() || !theme.industries().contains(company.industry())) continue;
            String name = ValuePart.spoken(names, company);
            if (concerned.contains(name)) continue;
            concerned.add(name);
            called.addAll(names.getOrDefault(company.key(), List.of(name)));
        }
        if (concerned.isEmpty()) return null;
        List<String> shown = concerned.subList(0, Math.min(3, concerned.size()));
        return draft.fact(DailyFact.of(DailySection.WORLD, "Deine Werte", "Von deinen Werten " + (shown.size() == 1 ? "gehört " : "gehören ") + DailyText.list(shown)
                + " dazu.", weight--).named(called).from("Branche der Firmen", null, ""));
    }

    private String since() {
        return switch (in.kind()) {
            case MORNING -> in.today().getDayOfWeek() == java.time.DayOfWeek.MONDAY ? "seit Freitagabend" : "seit gestern Abend";
            case BEFORE_NEW_YORK, EVENING -> "heute";
            case WEEK -> "in dieser Woche";
        };
    }

    /** The one or two countries most of the headlines name, as "aus …" needs them. */
    private List<String> places(List<DailyInputs.Headline> headlines) {
        Map<String, Integer> count = new HashMap<>();
        headlines.forEach(headline -> headline.countries().forEach(code -> count.merge(code, 1, Integer::sum)));
        return count.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(2).map(entry -> FROM.getOrDefault(entry.getKey(), countries.name(entry.getKey()))).toList();
    }

    private static String mostNamed(List<DailyInputs.Headline> headlines, String otherwise) {
        Map<String, Integer> count = new HashMap<>();
        headlines.forEach(headline -> headline.countries().forEach(code -> count.merge(code, 1, Integer::sum)));
        return count.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.<String, Integer>comparingByKey().reversed()))
                .map(Map.Entry::getKey).orElse(otherwise);
    }

    private List<String> countryNames(DailyInputs.Headline headline) {
        return headline.countries().stream().map(countries::name).toList();
    }

    /** The start of a headline without punctuation: the same story from the same agency counts once. */
    private static String gist(String headline) {
        String plain = headline.toLowerCase(Locale.ROOT).replaceAll("^(roundup( \\d)?|update( \\d)?|kreise|presse|simulierte meldung)\\s*:?\\s*", "")
                .replaceAll("[^\\p{L}\\p{Nd}]+", " ").strip();
        return plain.length() > 60 ? plain.substring(0, 60) : plain;
    }

    static boolean covers(DailyKind kind, Instant time, Instant now, java.time.ZoneId zone) {
        return time == null || !time.isBefore(start(kind, now, zone)) && !time.isAfter(now);
    }

    /** From when on a report counts the news: the evening before the last trading day ended, the day itself, or seven days. */
    static Instant start(DailyKind kind, Instant now, java.time.ZoneId zone) {
        java.time.LocalDate today = now.atZone(zone).toLocalDate();
        return switch (kind) {
            // On Monday the weekend counts too.
            case MORNING -> today.minusDays(today.getDayOfWeek() == java.time.DayOfWeek.MONDAY ? 3 : 1).atTime(18, 0).atZone(zone).toInstant();
            case BEFORE_NEW_YORK, EVENING -> today.atStartOfDay(zone).toInstant();
            case WEEK -> today.minusDays(7).atStartOfDay(zone).toInstant();
        };
    }
}
