package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.CaseDirection;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tells which running event a headline belongs to, by the words it uses. The lists are a text resource that can be
 * read and extended without touching code; its head explains how a line is written.
 *
 * <p>It reads words, not meaning: a headline may be put under an event it only mentions. That is why an event shows
 * its headlines, and why the chain from it says how sure each step is.
 */
public final class WorldTopics {
    private static final String RESOURCE = "topics.txt";

    /**
     * An event a headline belongs to.
     *
     * @param country the country for a topic that exists once per country; empty otherwise
     */
    public record Match(WorldTopic topic, String country) {
        /** "fed" or "wahl@FR". */
        public String caseId() {
            return country.isEmpty() ? topic.id() : topic.id() + "@" + country;
        }
    }

    /** All groups must be found; in a group one word is enough. */
    private record Condition(List<BitSet> groups) {
    }

    private record Words(BitSet towards, BitSet back) {
    }

    private static final class Entry {
        final Map<String, List<String>> lines = new LinkedHashMap<>();
        final String name;

        Entry(String name) {
            this.name = name;
        }

        String one(String key) {
            List<String> found = lines.get(key);
            return found == null ? "" : found.get(0);
        }

        List<String> all(String key) {
            return lines.getOrDefault(key, List.of());
        }

        Set<String> codes(String key) {
            return one(key).isBlank() ? Set.of() : new LinkedHashSet<>(Arrays.asList(one(key).split("\\s+")));
        }
    }

    private final WordFinder finder = new WordFinder();
    private final Map<String, Integer> known = new HashMap<>();
    private final Map<String, WorldTopic> topics = new LinkedHashMap<>();
    private final Map<String, List<Condition>> conditions = new HashMap<>();
    private final Map<String, BitSet> exclusions = new HashMap<>();
    private final Map<String, Words> directions = new HashMap<>();
    private final Map<String, String> directionOf = new HashMap<>();

    /** The list shipped with the application. */
    public static WorldTopics bundled() {
        try (InputStream in = WorldTopics.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Liste der Vorgänge fehlt: " + RESOURCE);
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) lines.add(line);
            }
            return new WorldTopics(lines);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** @param lines blocks as described at the head of {@code topics.txt} */
    public WorldTopics(List<String> lines) {
        for (Entry entry : blocks(lines)) {
            if (entry.name.startsWith("richtung ")) {
                directions.put(entry.name.substring("richtung ".length()).strip(), new Words(group(entry.one("hin")), group(entry.one("her"))));
                continue;
            }
            List<Condition> alternatives = new ArrayList<>();
            for (String line : entry.all("wörter")) {
                List<BitSet> groups = new ArrayList<>();
                for (String part : line.split("\\s\\+\\s")) groups.add(group(part));
                alternatives.add(new Condition(groups));
            }
            if (alternatives.isEmpty() || entry.one("titel").isEmpty()) {
                throw new IllegalArgumentException("Vorgang ohne Titel oder Wörter: " + entry.name);
            }
            topics.put(entry.name, new WorldTopic(entry.name, entry.one("thema"), entry.one("titel"), entry.one("hin"), entry.one("her"),
                    entry.one("regeln"), List.copyOf(entry.codes("land")), "land".equals(entry.one("je")), entry.codes("ohne"),
                    entry.codes("nur"), !entry.one("zusammen").isEmpty(),
                    "ja".equals(entry.one("euroraum")), "ja".equals(entry.one("allein")), figures(entry.one("termine"))));
            conditions.put(entry.name, alternatives);
            exclusions.put(entry.name, group(String.join("|", entry.all("nicht"))));
            directionOf.put(entry.name, entry.one("richtung"));
        }
    }

    /** "zinsentscheid US | inflation" */
    private static List<WorldTopic.Figures> figures(String line) {
        return Arrays.stream(line.split("\\|")).map(String::strip).filter(text -> !text.isEmpty()).map(text -> {
            String[] words = text.split("\\s+");
            return new WorldTopic.Figures(words[0], words.length == 1 ? "" : words[1]);
        }).toList();
    }

    private static List<Entry> blocks(List<String> lines) {
        List<Entry> entries = new ArrayList<>();
        Entry open = null;
        for (String line : lines) {
            String text = line.strip();
            if (text.isEmpty() || text.startsWith("#")) continue;
            if (text.startsWith("[") && text.endsWith("]")) {
                open = new Entry(text.substring(1, text.length() - 1).strip());
                entries.add(open);
                continue;
            }
            int equals = text.indexOf(" = ");
            if (open == null || equals < 0) throw new IllegalArgumentException("Zeile ohne Vorgang oder Zuordnung: " + text);
            open.lines.computeIfAbsent(text.substring(0, equals).strip(), key -> new ArrayList<>()).add(text.substring(equals + 3).strip());
        }
        return entries;
    }

    private BitSet group(String words) {
        BitSet group = new BitSet();
        for (String word : words.split("\\|")) {
            String text = word.strip();
            if (!text.isEmpty()) group.set(known.computeIfAbsent(text, finder::add));
        }
        return group;
    }

    public List<WorldTopic> topics() {
        return List.copyOf(topics.values());
    }

    public Optional<WorldTopic> topic(String id) {
        return Optional.ofNullable(topics.get(id));
    }

    /** The groups the user filters by, in the order of the list. */
    public List<String> themes() {
        return topics.values().stream().map(WorldTopic::theme).distinct().toList();
    }

    /**
     * The events a headline belongs to; empty when it is about none of them.
     *
     * @param places where the headline names which country, see {@link HeadlinePlaces#named}
     * @param about  the country a source or a provider places the headline in when it names none itself; may be empty
     */
    public List<Match> match(String headline, Map<String, List<WordFinder.Hit>> places, Set<String> about) {
        List<WordFinder.Hit> hits = finder.find(headline);
        if (hits.isEmpty()) return List.of();
        BitSet found = new BitSet();
        for (WordFinder.Hit hit : hits) found.set(hit.term());
        List<Match> matches = new ArrayList<>();
        Set<String> themes = new LinkedHashSet<>();
        for (WorldTopic topic : topics.values()) {
            if (exclusions.get(topic.id()).intersects(found)) continue;
            if (topic.alone() && themes.contains(topic.theme())) continue;
            Condition met = null;
            for (Condition condition : conditions.get(topic.id())) {
                if (condition.groups().stream().allMatch(group -> group.intersects(found))) {
                    met = condition;
                    break;
                }
            }
            if (met == null) continue;
            if (!topic.perCountry()) {
                matches.add(new Match(topic, ""));
                themes.add(topic.theme());
                continue;
            }
            String country = nearest(topic, met.groups().get(0), hits, places, about);
            if (country.isEmpty()) continue;
            matches.add(new Match(topic, country));
            themes.add(topic.theme());
        }
        return matches;
    }

    /** The country standing closest to the topic's own words: "US warns Iran before the election in Iraq" is about Iraq. */
    private static String nearest(WorldTopic topic, BitSet words, List<WordFinder.Hit> hits,
                                  Map<String, List<WordFinder.Hit>> places, Set<String> about) {
        String best = "";
        int distance = Integer.MAX_VALUE;
        for (Map.Entry<String, List<WordFinder.Hit>> place : places.entrySet()) {
            String code = counted(topic, place.getKey());
            if (code.isEmpty()) continue;
            for (WordFinder.Hit where : place.getValue()) {
                for (WordFinder.Hit hit : hits) {
                    if (!words.get(hit.term()) || hit.distance(where) >= distance) continue;
                    distance = hit.distance(where);
                    best = code;
                }
            }
        }
        if (!best.isEmpty() || !places.isEmpty()) return best;
        Set<String> single = new LinkedHashSet<>();
        for (String code : about) single.add(counted(topic, code));
        single.remove("");
        return single.size() == 1 ? single.iterator().next() : "";
    }

    private static String counted(WorldTopic topic, String code) {
        String wanted = topic.merged() && HeadlinePlaces.euroMembers().contains(code) ? HeadlinePlaces.EURO_AREA : code;
        if (topic.without().contains(wanted) || !topic.only().isEmpty() && !topic.only().contains(wanted)) return "";
        return wanted;
    }

    /** Which way a headline says the event is heading; {@link CaseDirection#OPEN} when it says neither or both. */
    public CaseDirection direction(WorldTopic topic, String headline) {
        Words words = directions.get(directionOf.getOrDefault(topic.id(), ""));
        if (words == null) return CaseDirection.OPEN;
        int towards = 0;
        int back = 0;
        CaseDirection first = CaseDirection.OPEN;
        for (WordFinder.Hit hit : finder.find(headline)) {
            CaseDirection says = words.towards().get(hit.term()) ? CaseDirection.TOWARDS
                    : words.back().get(hit.term()) ? CaseDirection.BACK : CaseDirection.OPEN;
            if (says == CaseDirection.OPEN) continue;
            if (first == CaseDirection.OPEN) first = says;
            if (says == CaseDirection.TOWARDS) towards++;
            else back++;
        }
        return towards == back ? first : towards > back ? CaseDirection.TOWARDS : CaseDirection.BACK;
    }
}
