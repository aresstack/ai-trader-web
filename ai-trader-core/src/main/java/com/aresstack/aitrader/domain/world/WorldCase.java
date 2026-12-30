package com.aresstack.aitrader.domain.world;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An event in the world that goes on for days or weeks ("Vorgang"): a round of tariffs, a central bank's course, an
 * election. It gathers the reports about it instead of showing each as a headline of its own.
 *
 * @param id        stable name, e.g. "handelsstreit@CN"; the same event keeps it as long as it is reported
 * @param topic     the kind of event it belongs to
 * @param theme     the group the user filters by, e.g. "Zölle"
 * @param title     "Handelsstreit zwischen den USA und China"
 * @param towards   the first direction in words, "Neue Zölle und Gegenzölle"
 * @param back      the opposite in words; empty when the event knows only one
 * @param rules     name of the rule set of its impact chain
 * @param actors    countries that act or that the event is about, as ISO codes; "EU" for the euro area
 * @param partner   the country the event is with, "CN"; empty when it has none
 * @param named     how many reports name which country, most frequent first
 * @param direction where the newest reports say it is heading
 * @param votes     how many reports say so, how many the opposite
 * @param reports   newest first, never empty
 */
public record WorldCase(String id, String topic, String theme, String title, String towards, String back, String rules,
                        List<String> actors, String partner, Map<String, Integer> named, CaseDirection direction,
                        Votes votes, List<CaseReport> reports) {
    /** A pause of this length ends an episode; what is reported afterwards is a new one. */
    public static final Duration PAUSE = Duration.ofDays(12);
    private static final Duration FRESH = Duration.ofHours(36);
    private static final Duration RUNNING = Duration.ofDays(4);

    /** @param towards reports pointing in the first direction, @param back in the opposite */
    public record Votes(int towards, int back) {
        public int total() {
            return towards + back;
        }
    }

    /** How alive the event is. */
    public enum State {
        NEW("neu"), RUNNING("läuft"), QUIET("ruhig");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * One day of the event's course.
     *
     * @param lead the report that stands for the day: the one carried by most sources, the newest among equals
     */
    public record Day(LocalDate date, int count, CaseReport lead, List<CaseReport> reports) {
    }

    public WorldCase {
        actors = List.copyOf(actors);
        partner = partner == null ? "" : partner;
        back = back == null ? "" : back;
        named = Collections.unmodifiableMap(new LinkedHashMap<>(named));
        reports = List.copyOf(reports);
        if (reports.isEmpty()) throw new IllegalArgumentException("An event needs at least one report.");
    }

    /** Every country the event is about: those acting and the partner. */
    public Set<String> countries() {
        Set<String> all = new LinkedHashSet<>(actors);
        if (!partner.isEmpty()) all.add(partner);
        return all;
    }

    /** When the present episode began: the first report after the last long pause. */
    public Instant begun() {
        Instant begin = null;
        for (CaseReport report : reports) {
            if (report.time() == null) continue;
            if (begin != null && Duration.between(report.time(), begin).compareTo(PAUSE) > 0) break;
            begin = report.time();
        }
        return begin;
    }

    /** When it was reported last; null when no report names a time. */
    public Instant latest() {
        for (CaseReport report : reports) if (report.time() != null) return report.time();
        return null;
    }

    public State state(Instant now) {
        Instant latest = latest();
        Instant begun = begun();
        if (latest == null || Duration.between(latest, now).compareTo(RUNNING) > 0) return State.QUIET;
        return Duration.between(begun, now).compareTo(FRESH) <= 0 ? State.NEW : State.RUNNING;
    }

    /** The reports of the present episode, newest first; reports without a time belong to it. */
    public List<CaseReport> episode() {
        Instant begun = begun();
        return begun == null ? reports
                : reports.stream().filter(report -> report.time() == null || !report.time().isBefore(begun)).toList();
    }

    /** The course of the present episode by day, newest day first. */
    public List<Day> course(ZoneId zone) {
        Map<LocalDate, List<CaseReport>> byDay = new LinkedHashMap<>();
        for (CaseReport report : episode()) {
            if (report.time() != null) byDay.computeIfAbsent(report.time().atZone(zone).toLocalDate(), day -> new ArrayList<>()).add(report);
        }
        List<Day> days = new ArrayList<>();
        byDay.forEach((date, list) -> {
            CaseReport lead = list.get(0);
            for (CaseReport report : list) if (report.carriers() > lead.carriers()) lead = report;
            days.add(new Day(date, list.size(), lead, List.copyOf(list)));
        });
        return List.copyOf(days);
    }

    /** The day most was reported about it within a period, the newest among equals; null without dated reports. */
    public LocalDate peak(ZoneId zone, LocalDate notBefore) {
        Day best = null;
        for (Day day : course(zone)) {
            if (notBefore != null && day.date().isBefore(notBefore)) break;
            if (best == null || day.count() > best.count()) best = day;
        }
        return best == null ? null : best.date();
    }

    /** How much is reported about it right now: each report counts less the older it is. */
    public double attention(Instant now) {
        double sum = 0;
        for (CaseReport report : reports) {
            if (report.time() == null) continue;
            double days = Math.max(0, Duration.between(report.time(), now).toMinutes() / 1440.0);
            sum += Math.exp(-days / 3.0);
        }
        return sum;
    }

    /** The publishers of its reports, most frequent first. */
    public List<String> sources() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (CaseReport report : reports) if (!report.origin().isEmpty()) counts.merge(report.origin(), 1, Integer::sum);
        return counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).map(Map.Entry::getKey).toList();
    }

    /** A direction of this event in its own words; empty for {@link CaseDirection#OPEN}. */
    public String words(CaseDirection wanted) {
        return wanted == CaseDirection.TOWARDS ? towards : wanted == CaseDirection.BACK ? back : "";
    }

    /** True when the event can go both ways, so an assumption can be chosen. */
    public boolean twoWays() {
        return !back.isEmpty();
    }
}
