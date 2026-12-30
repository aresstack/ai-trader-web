package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.briefing.daily.DailyAuthor;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The reports of the advisors: written from the data of the moment, filed as they were said, and found again.
 * A report from data alone costs nothing and is always possible; having the advisors word it costs credit and
 * happens only when somebody asks for it or has switched it on.
 */
public final class DailyReports {
    /** Who puts a report into words. */
    public enum Words {
        /** The program, from its data alone and free of charge. */
        PROGRAM,
        /** The advisors, checked against the data. */
        ADVISORS
    }

    /** What the question of an ordinary report weighs, for an estimate before the first one is written. */
    private static final long USUAL_QUESTION = 2600;
    private static final DateTimeFormatter ID = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss");

    private final Clock clock;
    private final ZoneId zone;
    private final DailySources sources;
    private final DailyModel model;
    private final DailyReportStore store;
    private final HeadlinePlaces places;
    private final WorldCountries countries;
    private final List<Consumer<DailyReport>> listeners = new CopyOnWriteArrayList<>();
    private final Map<DailyKind, Long> questions = new ConcurrentHashMap<>();
    private final Object writing = new Object();

    public DailyReports(Clock clock, ZoneId zone, DailySources sources, DailyModel model, DailyReportStore store, HeadlinePlaces places, WorldCountries countries) {
        this.clock = clock;
        this.zone = zone;
        this.sources = sources;
        this.model = model;
        this.store = store;
        this.places = places;
        this.countries = countries;
    }

    public LocalDate today() {
        return clock.instant().atZone(zone).toLocalDate();
    }

    /** The report that fits this moment. */
    public DailyKind fitting() {
        return DailyKind.at(today(), clock.instant().atZone(zone).toLocalTime());
    }

    /**
     * Reads the data, writes the report and files it. Blocks until it is there, so call it from a worker
     * thread; two callers wait for each other.
     *
     * @param progress told in a few words what is going on
     */
    public DailyReport create(DailyKind kind, Words words, Consumer<String> progress) {
        DailyReport report;
        synchronized (writing) {
            Instant now = clock.instant();
            LocalDate today = now.atZone(zone).toLocalDate();
            DailyInputs in = sources.read(kind, now, progress);
            WatchBook book = WatchBook.of(kind, today, store);
            DailyDraft draft = DailyDraft.of(in, book.due(), book.settled(), places, countries);
            questions.put(kind, DailyPrompt.tokens(DailyPrompt.role(kind, draft.sections()), DailyPrompt.material(kind, now, zone, draft.sections(), draft.shareable())));
            DailyWording.Worded worded = new DailyWording.Worded(draft.parts(), DailyAuthor.program());
            if (words == Words.ADVISORS) {
                progress.accept("Die Berater schreiben");
                worded = new DailyWording(model, this::named).word(draft, now, zone, sources.knownNames());
            }
            report = new DailyReport(id(kind, now), kind, today, now, worded.parts(), draft.facts(), draft.points(), draft.outcomes(), worded.author(), in.gaps());
            store.save(report);
        }
        listeners.forEach(listener -> listener.accept(report));
        return report;
    }

    private String id(DailyKind kind, Instant now) {
        String id = ID.format(now.atZone(zone)) + "-" + kind.id();
        String free = id;
        for (int next = 2; store.find(free).isPresent(); next++) free = id + "-" + next;
        return free;
    }

    private Set<String> named(String sentence) {
        return places.countries(sentence);
    }

    /** Who would word a report right now and what that would cost. May look up prices; call from a worker thread. */
    public DailyModel.Offer offer(DailyKind kind) {
        return model.offer(questions.getOrDefault(kind, USUAL_QUESTION), DailyPrompt.USUAL_ANSWER_TOKENS);
    }

    public Optional<DailyReport> find(String id) {
        return store.find(id);
    }

    public Optional<DailyReport> newest() {
        return store.list(DailyReportStore.Query.newest(1)).stream().findFirst();
    }

    /** The latest version of a day's report. */
    public Optional<DailyReport> of(DailyKind kind, LocalDate day) {
        return store.list(new DailyReportStore.Query("", day, day, kind, 1)).stream().findFirst();
    }

    /** The matching reports, newest first. */
    public List<DailyReport> list(DailyReportStore.Query query) {
        return store.list(query);
    }

    /** Tells about every report that has been filed, on the thread that wrote it. */
    public Subscription onReport(Consumer<DailyReport> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
