package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.pullback.CauseCandidate;
import com.aresstack.aitrader.application.pullback.CausePrompt;
import com.aresstack.aitrader.application.pullback.CauseResearch;
import com.aresstack.aitrader.application.pullback.CauseSource;
import com.aresstack.aitrader.application.pullback.CauseSource.Effort;
import com.aresstack.aitrader.application.pullback.CauseWriter;
import com.aresstack.aitrader.application.pullback.HeadlineRules;
import com.aresstack.aitrader.application.pullback.PullbackStore;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.FallDay;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import com.aresstack.aitrader.domain.pullback.PullbackStock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Asks the sources about falls in the background and keeps what they said, one file per stock and day of
 * the fall. Its own state is only touched on the radar's thread; the sources are asked on others.
 */
final class CauseDesk {
    private static final System.Logger LOG = System.getLogger(CauseDesk.class.getName());

    /** How much is asked for one fall. */
    enum Depth {
        /** Only what is in memory. */
        MEMORY,
        /** Also the sources that can stand being asked for a dozen stocks. */
        LIGHT,
        /** Everything, for the one stock the user looks at. */
        FULL;

        boolean covers(Effort effort) {
            return effort.ordinal() <= ordinal();
        }
    }

    private record Key(String isin, LocalDate day) { }

    private static final class File {
        private final Map<String, CauseCandidate> candidates = new LinkedHashMap<>();
        private final Map<String, List<String>> silent = new LinkedHashMap<>();
        private String written = "";
        private String about = "";
        private Depth done;
        private Instant at;
        private int open;
        private int round;

        /** Where there are more reports than are kept, those that say least about a fall go. */
        private void trim(String company) {
            if (candidates.size() <= CauseResearch.MOST) return;
            candidates.values().stream()
                    .sorted(Comparator.comparingDouble((CauseCandidate one) -> one.kind() != null ? 1 : HeadlineRules.read(one.report().headline(), company).weight()).reversed())
                    .skip(CauseResearch.MOST).map(one -> one.report().id()).toList().forEach(candidates::remove);
        }

        private CauseResearch research() {
            return new CauseResearch(List.copyOf(candidates.values()), silent.values().stream().flatMap(List::stream).distinct().toList(), written, about,
                    done == Depth.FULL, at);
        }
    }

    /** News of a fall of today keeps coming in; what was written about an old one is written. */
    private static final Duration FRESH = Duration.ofMinutes(40), RECENT = Duration.ofHours(6), OLD = Duration.ofDays(30);
    private static final Duration BEFORE = Duration.ofHours(12), AFTERWARDS = Duration.ofHours(16);

    private final List<CauseSource> sources;
    private final CauseWriter writer;
    private final PullbackStore store;
    private final Clock clock;
    private final Executor own;
    private final Executor workers;
    private final Map<Key, File> files = new HashMap<>();
    /** Goes up whenever other sources can answer than before; what was asked in an earlier round is asked again. */
    private int round;

    /**
     * @param own     the radar's thread
     * @param workers where the sources are asked
     */
    CauseDesk(List<CauseSource> sources, CauseWriter writer, PullbackStore store, Clock clock, Executor own, Executor workers) {
        this.sources = List.copyOf(sources);
        this.writer = writer;
        this.store = store;
        this.clock = clock;
        this.own = own;
        this.workers = workers;
    }

    /** What is known so far; null when nobody has asked yet. */
    CauseResearch research(String isin, LocalDate day) {
        File file = file(isin, day);
        return file.at == null && file.candidates.isEmpty() ? null : file.research();
    }

    boolean searching(String isin, LocalDate day) {
        return file(isin, day).open > 0;
    }

    /** Whether this much has been asked, however long ago. */
    boolean searched(String isin, LocalDate day, Depth depth) {
        File file = file(isin, day);
        return file.open == 0 && file.done != null && file.done.compareTo(depth) >= 0;
    }

    private File file(String isin, LocalDate day) {
        return files.computeIfAbsent(new Key(isin, day), key -> {
            File file = new File();
            store.research(isin, day).ifPresent(known -> {
                for (CauseCandidate candidate : known.candidates()) file.candidates.put(candidate.report().id(), candidate);
                // Which source was silent then says nothing about now.
                file.written = known.written();
                file.about = known.about();
                file.done = known.thorough() ? Depth.FULL : Depth.LIGHT;
                file.at = known.at();
            });
            return file;
        });
    }

    /**
     * Asks the sources, unless they were asked a short time ago.
     *
     * @param days    the days that carry the fall
     * @param changed told on the radar's thread after each answer
     */
    void search(PullbackStock stock, LocalDate day, List<FallDay> days, Depth depth, Runnable changed) {
        File file = file(stock.isin(), day);
        if (file.open > 0 || days.isEmpty() || fresh(file, day, depth)) return;
        Instant now = clock.instant();
        Instant from = days.stream().map(FallDay::from).min(Instant::compareTo).orElse(now).minus(BEFORE);
        Instant latest = days.stream().map(FallDay::until).max(Instant::compareTo).orElse(now).plus(AFTERWARDS);
        Instant until = latest.isAfter(now) ? now : latest;
        file.round = round;
        List<CauseSource> asked = sources.stream().filter(source -> depth.covers(source.effort())).toList();
        file.open = asked.size();
        if (asked.isEmpty()) finish(file, stock.isin(), day, depth, now);
        for (CauseSource source : asked) {
            workers.execute(() -> {
                CauseSource.Answer answer = ask(source, stock, from, until);
                own.execute(() -> {
                    for (CauseCandidate candidate : answer.candidates()) file.candidates.put(candidate.report().id(), candidate);
                    file.trim(stock.name());
                    if (answer.silent().isEmpty()) file.silent.remove(source.name());
                    else file.silent.put(source.name(), answer.silent());
                    if (--file.open == 0) finish(file, stock.isin(), day, depth, now);
                    changed.run();
                });
            });
        }
    }

    private static CauseSource.Answer ask(CauseSource source, PullbackStock stock, Instant from, Instant until) {
        try {
            return source.reports(stock, from, until);
        } catch (RuntimeException failed) {
            LOG.log(System.Logger.Level.DEBUG, source.name() + " has no answer", failed);
            String reason = failed.getMessage();
            return CauseSource.Answer.silent(source.name() + ": " + (reason == null || reason.isBlank() ? "antwortet gerade nicht" : reason));
        }
    }

    /** The sources have changed: whatever is looked at next is asked about anew, however short ago the last answer was. */
    void askAgain() {
        round++;
    }

    private void finish(File file, String isin, LocalDate day, Depth depth, Instant at) {
        if (file.done == null || file.done.compareTo(depth) < 0) file.done = depth;
        file.at = at;
        // What was only looked up in memory can be looked up again.
        if (file.done != Depth.MEMORY) store.saveResearch(isin, day, file.research());
    }

    private boolean fresh(File file, LocalDate day, Depth depth) {
        if (file.round < round || file.done == null || file.done.compareTo(depth) < 0) return false;
        long age = ChronoUnit.DAYS.between(day, LocalDate.now(clock));
        Duration kept = age <= 1 ? FRESH : age <= 4 ? RECENT : OLD;
        return Duration.between(file.at, clock.instant()).compareTo(kept) < 0;
    }

    /**
     * Lets the language model say the reason in half a sentence, once per fall.
     *
     * @return false when there is nothing to ask; then {@code changed} is not told
     */
    boolean write(PullbackStock stock, PullbackDrop drop, PullbackParts parts, CauseFinding finding, Runnable changed) {
        File file = file(stock.isin(), drop.worstDay());
        if (!file.written.isEmpty() || !writer.ready() || finding.causes().stream().allMatch(cause -> cause.reports().isEmpty()) && finding.others().isEmpty()) return false;
        workers.execute(() -> {
            CauseFinding written = CausePrompt.ask(writer, stock, drop, parts, finding);
            own.execute(() -> {
                if (!written.written().isEmpty()) {
                    file.written = written.written();
                    file.about = written.leading().flatMap(cause -> cause.report()).map(report -> report.id()).orElse("");
                    store.saveResearch(stock.isin(), drop.worstDay(), file.research());
                }
                changed.run();
            });
        });
        return true;
    }

    /** Forgets what belongs to stocks nobody looks at; it stays in the store. */
    void tidy() {
        if (files.size() > 2_000) files.values().removeIf(file -> file.open == 0);
    }
}
