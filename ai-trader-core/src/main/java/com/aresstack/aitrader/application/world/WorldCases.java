package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The events running in the world ("Vorgänge"): the headlines of all news sources gathered into what they are about.
 * One instance serves the Weltlage window, the advisors' tools and every other window, so all of them speak of the
 * same events. The reports of an event are kept when the news sources have dropped them, so its course stays readable.
 */
public final class WorldCases {
    /** Reports are kept this long; an event reported about less recently is gone. */
    public static final int KEPT_DAYS = 120;
    private static final int KEPT_REPORTS = 8_000;

    /**
     * The events at one moment.
     *
     * @param cases   the most reported first, seen from now
     * @param others  headlines that belong to no event, newest first
     * @param sources one line per news source: what it delivered or why it delivered nothing
     * @param readAt  when the sources were last read; null before the first read
     */
    public record Board(List<WorldCase> cases, List<CaseReport> others, List<String> sources, Instant readAt) {
        public static Board none() {
            return new Board(List.of(), List.of(), List.of(), null);
        }

        public Optional<WorldCase> find(String id) {
            return cases.stream().filter(worldCase -> worldCase.id().equals(id)).findFirst();
        }

        /**
         * The events that concern one of the countries, those about it before those that only mention it.
         *
         * @param codes ISO codes; the euro area's members also stand for {@link HeadlinePlaces#EURO_AREA}
         */
        public List<WorldCase> in(Collection<String> codes) {
            Set<String> wanted = new HashSet<>(codes);
            if (codes.stream().anyMatch(HeadlinePlaces.euroMembers()::contains)) wanted.add(HeadlinePlaces.EURO_AREA);
            List<WorldCase> about = new ArrayList<>();
            List<WorldCase> mentioned = new ArrayList<>();
            for (WorldCase worldCase : cases) {
                if (worldCase.countries().stream().anyMatch(wanted::contains)) about.add(worldCase);
                else if (wanted.stream().anyMatch(code -> worldCase.named().getOrDefault(code, 0) >= 2)) mentioned.add(worldCase);
            }
            about.addAll(mentioned);
            return about;
        }
    }

    private final WorldSituation situation;
    private final WorldTopics topics;
    private final HeadlinePlaces places;
    private final WorldCountries countries;
    private final CaseBundler bundler;
    private final CaseArchive archive;
    private final Object reading = new Object();
    private List<CaseReport> kept;
    /** Every report the last reading went by, for the events of an earlier moment. */
    private List<CaseReport> known = List.of();
    private boolean unsaved;
    /** The news the events were last put together from. */
    private WorldSituation.News bundled;
    private volatile Board board = Board.none();

    public WorldCases(WorldSituation situation, HeadlinePlaces places, WorldCountries countries, WorldTopics topics, CaseArchive archive) {
        this.situation = situation;
        this.topics = topics;
        this.places = places;
        this.countries = countries;
        this.bundler = new CaseBundler(topics, places, countries);
        this.archive = archive;
    }

    public WorldCountries countries() {
        return countries;
    }

    public WorldTopics topics() {
        return topics;
    }

    public WorldSituation situation() {
        return situation;
    }

    /** What was read last; empty before the first read. Never waits. */
    public Board last() {
        return board;
    }

    /**
     * The events as the last run of the program left them, so there is something to see while the sources are read for
     * the first time; {@code readAt} is null then. Afterwards the same as {@link #last()}. Reads a file: call from a worker.
     */
    public Board remembered() {
        synchronized (reading) {
            if (board.readAt() != null) return board;
            if (kept == null) kept = loadKept();
            Instant now = situation.clock().instant();
            List<CaseReport> before = kept.stream().filter(report -> !old(report, now)).toList();
            return new Board(sorted(bundler.earlier(before), now), List.of(), List.of(), null);
        }
    }

    /** The events as of now, put together again when there are other news than the last time; call from a worker. */
    public Board read() {
        WorldSituation.News news = situation.news();
        synchronized (reading) {
            if (news == bundled) return board;
            if (kept == null) kept = loadKept();
            Instant now = situation.clock().instant();
            List<CaseReport> all = new ArrayList<>();
            for (WorldSituation.Report report : news.reports()) all.add(report(report));
            all.addAll(kept);
            all.removeIf(report -> old(report, now));
            CaseBundler.Bundle bundle = bundler.bundle(all);
            board = new Board(sorted(bundle, now), bundle.others(), news.sources(), news.readAt());
            known = List.copyOf(all);
            bundled = news;
            keep(bundle.matched());
            return board;
        }
    }

    /**
     * The events as they stood at an earlier moment, told by the reports published until then. Reads the news sources
     * when nobody has yet; call from a worker.
     */
    public Board at(Instant moment) {
        if (board.readAt() == null) read();
        synchronized (reading) {
            List<CaseReport> then = known.stream().filter(report -> report.time() != null && !report.time().isAfter(moment)).toList();
            CaseBundler.Bundle bundle = bundler.earlier(then);
            return new Board(sorted(bundle, moment), bundle.others(), board.sources(), board.readAt());
        }
    }

    private static List<WorldCase> sorted(CaseBundler.Bundle bundle, Instant moment) {
        List<WorldCase> cases = new ArrayList<>(bundle.cases());
        cases.sort(byAttention(moment));
        return List.copyOf(cases);
    }

    /** The most reported first; quiet events behind the running ones. */
    public static Comparator<WorldCase> byAttention(Instant now) {
        return Comparator.comparing((WorldCase worldCase) -> worldCase.state(now) == WorldCase.State.QUIET)
                .thenComparing(Comparator.comparingDouble((WorldCase worldCase) -> worldCase.attention(now)).reversed())
                .thenComparing(WorldCase::title);
    }

    private static CaseReport report(WorldSituation.Report report) {
        return new CaseReport(report.headline().id(), report.headline().time(), report.headline().headline(), report.headline().source(),
                report.url(), report.carriedBy(), report.headline().instrumentIds(), report.countries());
    }

    private static boolean old(CaseReport report, Instant now) {
        return report.time() != null && Duration.between(report.time(), now).toDays() >= KEPT_DAYS;
    }

    private List<CaseReport> loadKept() {
        try {
            return archive.load();
        } catch (RuntimeException unreadable) {
            return List.of();
        }
    }

    private void keep(List<CaseReport> matched) {
        List<CaseReport> next = matched.stream().filter(report -> report.time() != null).limit(KEPT_REPORTS).toList();
        if (!unsaved && next.equals(kept)) return;
        kept = next;
        try {
            archive.save(next);
            unsaved = false;
        } catch (RuntimeException unwritable) {
            // The events of today are shown all the same; the next read tries to save them again.
            unsaved = true;
        }
    }

    /**
     * An event by its id or in words: "handelsstreit@CN", "Zölle auf Halbleiter", "Wahl in Frankreich". The words are
     * understood as a headline would be, so whatever sorts a headline to an event also finds it.
     */
    public Optional<WorldCase> find(String words) {
        String text = words == null ? "" : words.strip();
        if (text.isEmpty()) return Optional.empty();
        Board now = board.readAt() == null ? read() : board;
        Optional<WorldCase> exact = now.cases().stream()
                .filter(worldCase -> worldCase.id().equalsIgnoreCase(text) || worldCase.title().equalsIgnoreCase(text)).findFirst();
        if (exact.isPresent()) return exact;
        Map<String, List<WordFinder.Hit>> named = places.named(text);
        for (WorldTopics.Match match : topics.match(text, named, Set.of())) {
            Optional<WorldCase> found = now.find(match.caseId());
            if (found.isPresent()) return found;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        Set<String> places = named.keySet();
        WorldCase best = null;
        int most = 0;
        for (WorldCase worldCase : now.cases()) {
            String title = worldCase.title().toLowerCase(Locale.ROOT);
            int score = title.contains(lower) ? 5 : 0;
            for (String word : lower.split("[^\\p{L}\\p{N}]+")) if (word.length() > 3 && title.contains(word)) score += 2;
            for (String code : places) if (worldCase.countries().contains(code)) score++;
            if (score > most) {
                most = score;
                best = worldCase;
            }
        }
        return most >= 2 ? Optional.ofNullable(best) : Optional.empty();
    }
}
