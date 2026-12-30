package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Puts headlines together into the events they are about ("Vorgänge") and reads from them where each is heading. */
final class CaseBundler {
    /** So many of the newest reports decide the direction; older ones describe an earlier state. */
    private static final int VOTERS = 12;
    private static final double MAJORITY = 0.6;
    /** So long the same words are the same report sent again; what comes back day after day at its hour is a new one. */
    private static final Duration REPEATED = Duration.ofHours(20);
    /** "ROUNDUP 2:", "WDH/KORREKTUR:", "UPDATE 1-". */
    private static final Pattern MARKS = Pattern.compile("^(?:(?:roundup|wdh|wiederholung|korrektur|berichtigung|aktualisiert|eilmeldung|eil"
            + "|breaking news|breaking|update|wrapup|corrected|correction|refile|rpt|exclusive|exklusiv)(?:\\s*\\d+)?\\s*[:/\\-–]\\s*)+",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    static final Comparator<CaseReport> NEWEST_FIRST = Comparator.comparing(
            (CaseReport report) -> report.time() == null ? Instant.MIN : report.time()).reversed();

    private record Reading(List<WorldTopics.Match> matches, List<String> named) {
    }

    /** @param cases in no particular order, @param others reports that belong to no event, newest first */
    record Bundle(List<WorldCase> cases, List<CaseReport> others, List<CaseReport> matched) {
    }

    private final WorldTopics topics;
    private final HeadlinePlaces places;
    private final WorldCountries countries;
    /** What was understood of a headline; the same ones come back with every read. */
    private Map<String, Reading> readings = new HashMap<>();

    CaseBundler(WorldTopics topics, HeadlinePlaces places, WorldCountries countries) {
        this.topics = topics;
        this.places = places;
        this.countries = countries;
    }

    Bundle bundle(Collection<CaseReport> reports) {
        return bundle(reports, true);
    }

    /** The events of an earlier moment, from the reports known until then; what was understood of the later ones stays remembered. */
    Bundle earlier(Collection<CaseReport> reports) {
        return bundle(reports, false);
    }

    private Bundle bundle(Collection<CaseReport> reports, boolean all) {
        List<CaseReport> sorted = distinct(reports);
        Map<String, Reading> kept = new HashMap<>();
        Map<String, List<CaseReport>> byCase = new LinkedHashMap<>();
        Map<String, WorldTopics.Match> matchOf = new HashMap<>();
        Map<String, Map<String, Integer>> namedIn = new HashMap<>();
        List<CaseReport> others = new ArrayList<>();
        List<CaseReport> matched = new ArrayList<>();
        for (CaseReport report : sorted) {
            // The same words placed elsewhere by their source belong to another country's event.
            String key = report.headline() + "\n" + (report.countries().size() > 3 ? "" : report.countries());
            Reading reading = readings.containsKey(key) ? readings.get(key) : read(report);
            kept.put(key, reading);
            if (reading.matches().isEmpty()) {
                others.add(report);
                continue;
            }
            matched.add(report);
            for (WorldTopics.Match match : reading.matches()) {
                byCase.computeIfAbsent(match.caseId(), id -> new ArrayList<>()).add(report);
                matchOf.putIfAbsent(match.caseId(), match);
                Map<String, Integer> named = namedIn.computeIfAbsent(match.caseId(), id -> new HashMap<>());
                for (String code : reading.named()) named.merge(code, 1, Integer::sum);
            }
        }
        if (all) readings = kept;
        List<WorldCase> cases = new ArrayList<>();
        byCase.forEach((id, list) -> {
            if (!covered(id, byCase, matchOf)) cases.add(worldCase(matchOf.get(id), list, namedIn.get(id)));
        });
        return new Bundle(List.copyOf(cases), List.copyOf(others), List.copyOf(matched));
    }

    /**
     * True when everything reported about a country's event is already told by a more special one: two headlines about
     * tariffs on Taiwan's chips are the tariffs on chips, not a trade dispute with Taiwan besides.
     */
    private static boolean covered(String id, Map<String, List<CaseReport>> byCase, Map<String, WorldTopics.Match> matchOf) {
        WorldTopics.Match match = matchOf.get(id);
        if (match.country().isEmpty()) return false;
        List<CaseReport> own = byCase.get(id);
        for (Map.Entry<String, List<CaseReport>> other : byCase.entrySet()) {
            WorldTopics.Match special = matchOf.get(other.getKey());
            if (!special.country().isEmpty() || !special.topic().theme().equals(match.topic().theme())) continue;
            if (other.getValue().containsAll(own)) return true;
        }
        return false;
    }

    private Reading read(CaseReport report) {
        Map<String, List<WordFinder.Hit>> named = places.named(report.headline());
        return new Reading(topics.match(report.headline(), named, report.countries()), List.copyOf(named.keySet()));
    }

    /** The same words within a day are one report, however many sources and reads brought them, and however often. */
    private static List<CaseReport> distinct(Collection<CaseReport> reports) {
        List<CaseReport> oldestFirst = new ArrayList<>(reports);
        oldestFirst.sort(NEWEST_FIRST.reversed());
        List<CaseReport> found = new ArrayList<>();
        Map<String, Integer> latest = new HashMap<>();
        for (CaseReport report : oldestFirst) {
            if (report.headline().isEmpty()) continue;
            String words = words(report.headline());
            Integer before = latest.get(words);
            if (before != null && again(found.get(before).time(), report.time())) {
                found.set(before, found.get(before).joined(report));
            } else {
                latest.put(words, found.size());
                found.add(report);
            }
        }
        found.sort(NEWEST_FIRST);
        return found;
    }

    private static boolean again(Instant first, Instant then) {
        return first == null || then == null || Duration.between(first, then).compareTo(REPEATED) < 0;
    }

    /** The words of a headline without the marks an agency puts in front when it sends it again, for comparing. */
    static String words(String headline) {
        return MARKS.matcher(headline.strip()).replaceFirst("").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    private WorldCase worldCase(WorldTopics.Match match, List<CaseReport> reports, Map<String, Integer> named) {
        WorldTopic topic = match.topic();
        List<String> actors = new ArrayList<>(topic.countries());
        String partner = "";
        if (!match.country().isEmpty()) {
            if (actors.isEmpty()) actors.add(match.country());
            else partner = match.country();
        }
        Map<String, Integer> ordered = new LinkedHashMap<>();
        named.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .forEach(entry -> ordered.put(entry.getKey(), entry.getValue()));
        double towards = 0;
        double back = 0;
        int says = 0;
        int denies = 0;
        Instant newest = null;
        for (CaseReport report : reports) {
            if (says + denies >= VOTERS) break;
            CaseDirection direction = topics.direction(topic, report.headline());
            if (direction == CaseDirection.OPEN) continue;
            if (newest == null) newest = report.time();
            double days = newest == null || report.time() == null ? 3 : Duration.between(report.time(), newest).toMinutes() / 1440.0;
            double weight = Math.exp(-days / 3.0);
            if (direction == CaseDirection.TOWARDS) {
                towards += weight;
                says++;
            } else {
                back += weight;
                denies++;
            }
        }
        double total = towards + back;
        CaseDirection direction = total == 0 ? CaseDirection.OPEN : towards / total >= MAJORITY ? CaseDirection.TOWARDS
                : back / total >= MAJORITY ? CaseDirection.BACK : CaseDirection.OPEN;
        if (direction == CaseDirection.BACK && topic.back().isEmpty()) direction = CaseDirection.OPEN;
        return new WorldCase(match.caseId(), topic.id(), topic.theme(), title(topic, match.country()), topic.towards(), topic.back(),
                topic.rules(), actors, partner, ordered, direction, new WorldCase.Votes(says, denies), reports);
    }

    /** "Handelsstreit zwischen den USA und der EU", "Inflation im Euroraum", "Wahl in Frankreich". */
    String title(WorldTopic topic, String country) {
        if (country.isEmpty()) return topic.title();
        boolean euroArea = topic.euroArea() && HeadlinePlaces.EURO_AREA.equals(country);
        return topic.title().replace("{in Land}", euroArea ? "im Euroraum" : countries.inside(country))
                .replace("{Land}", euroArea ? "dem Euroraum" : countries.dative(country));
    }
}
