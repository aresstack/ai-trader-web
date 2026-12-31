package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundTask;
import com.aresstack.aitrader.application.background.ModelPrice;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.briefing.daily.DailyAuthor;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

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
        /** The advisors, because the user has just asked for it: counted, but the daily limit does not stop it. */
        ADVISORS,
        /** The advisors without a click of the user, at the time set or on an advisor's own account: within the daily limit. */
        ADVISORS_WITHIN_LIMIT
    }

    private static final DateTimeFormatter ID = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss");

    private final Clock clock;
    private final ZoneId zone;
    private final DailySchedule schedule;
    private final DailySources sources;
    private final Supplier<Optional<BackgroundModel>> model;
    private final DailyReportStore store;
    private final HeadlinePlaces places;
    private final List<Consumer<DailyReport>> listeners = new CopyOnWriteArrayList<>();
    private final Map<DailyKind, BackgroundTask> tasks = new ConcurrentHashMap<>();
    private final Object writing = new Object();

    /**
     * @param model  asked each time, because it may come later; every question goes through it, so that all of the
     *               program's own questions share one daily limit
     * @param places finds countries in a sentence, so that one no statement names is noticed
     */
    public DailyReports(Clock clock, ZoneId zone, DailySources sources, Supplier<Optional<BackgroundModel>> model, DailyReportStore store, HeadlinePlaces places) {
        this.clock = clock;
        this.zone = zone;
        schedule = new DailySchedule(zone);
        this.sources = sources;
        this.model = model;
        this.store = store;
        this.places = places;
    }

    public LocalDate today() {
        return clock.instant().atZone(zone).toLocalDate();
    }

    /** The report that fits this moment. */
    public DailyKind fitting() {
        return schedule.fitting(clock.instant());
    }

    /** The day that report belongs to: the week is told on Saturday, and on Sunday that report still fits. */
    public LocalDate fittingDay() {
        LocalDate today = today();
        return fitting() == DailyKind.WEEK ? today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY)) : today;
    }

    /** The latest version of the report that fits this moment; empty as long as nobody has written it. */
    public Optional<DailyReport> current() {
        return store.list(new DailyReportStore.Query("", fittingDay(), today(), fitting(), 1)).stream().findFirst();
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
            DailyDraft draft = DailyDraft.of(in, book.due(), book.settled());
            BackgroundTask task = DailyPrompt.task(draft, now, zone);
            tasks.put(kind, task);
            DailyWording.Worded worded = new DailyWording.Worded(draft.parts(), DailyAuthor.program());
            if (words != Words.PROGRAM) {
                progress.accept("Die Berater schreiben");
                worded = new DailyWording(model.get().orElse(null), places::countries).word(draft, words == Words.ADVISORS ? task.wishedByUser() : task, today, sources.knownNames());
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

    /**
     * What it would cost at the most to have the advisors word such a report on the user's click, or why nobody can
     * be asked. May look up prices; call from a worker thread.
     */
    public BackgroundModel.Quote quote(DailyKind kind) {
        BackgroundTask task = tasks.computeIfAbsent(kind, DailyPrompt::usual).wishedByUser();
        return model.get().map(asked -> asked.quote(task)).orElseGet(() -> new BackgroundModel.Quote("", ModelPrice.UNKNOWN, 0, DailyWording.NOBODY));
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
