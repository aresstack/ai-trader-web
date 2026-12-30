package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.daily.DailyPreferences;
import com.aresstack.aitrader.application.daily.DailyReportStore;
import com.aresstack.aitrader.application.daily.DailyReports;
import com.aresstack.aitrader.application.daily.DailySchedule;
import com.aresstack.aitrader.application.daily.DailySettings;
import com.aresstack.aitrader.application.daily.DailyText;
import com.aresstack.aitrader.application.daily.ReportWish;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import demo.ui.fx.assistant.Staff;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleObjectProperty;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Where the reports are made in the running program, found with {@code research().find(Newsroom.class)}: when the page is
 * opened, when somebody asks for one, and at their time once the user has turned that on. One report at a time, and every
 * window sees the same progress.
 */
public final class Newsroom implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(Newsroom.class.getName());
    /** The start of the program belongs to the windows and the connection. */
    private static final Duration FIRST_LOOK = Duration.ofSeconds(45), LOOK = Duration.ofSeconds(30);
    /** A report that could not be written is tried again this often, each time after a longer while. */
    private static final int TRIES = 3;
    /** A window that is not there by then does not come any more, and a later one must not begin to speak. */
    private static final javafx.util.Duration COMING = javafx.util.Duration.seconds(20);

    /**
     * What is being written right now.
     *
     * @param step what is going on, in a few words
     */
    public record Work(DailyKind kind, DailyReports.Words words, String step) {
    }

    private record Failed(int times, Instant last) {
    }

    private final DailyReports reports;
    private final DailyPreferences preferences;
    private final DailySchedule schedule;
    private final Notifications notifications;
    private final BooleanSupplier connected;
    private final Runnable window;
    private final Clock clock;
    private volatile Supplier<AdvisorVoice> voice = Staff::voice;
    private Runnable before = () -> { };
    private final ReadOnlyObjectWrapper<Work> work = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyStringWrapper trouble = new ReadOnlyStringWrapper("");
    private final ObjectProperty<ReportWish> wanted = new SimpleObjectProperty<>();
    private volatile boolean writing;
    private final Map<DailySchedule.Due, Failed> failures = new ConcurrentHashMap<>();
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Tagesberichte");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * @param connected whether the broker answers; nothing is written by itself without it, because the report would lack
     *                  every price
     * @param window    brings the page with the reports on screen; called on a thread of its own
     */
    Newsroom(DailyReports reports, DailyPreferences preferences, DailySchedule schedule, Notifications notifications, BooleanSupplier connected, Runnable window, Clock clock) {
        this.reports = reports;
        this.preferences = preferences;
        this.schedule = schedule;
        this.notifications = notifications;
        this.connected = connected;
        this.window = window;
        this.clock = clock;
    }

    /** Something to do once before the first report is looked for, on the thread of whoever looks. */
    void before(Runnable first) {
        before = first;
    }

    /** The reports with everything the archive begins with. Waits for that, so not on the JavaFX thread. */
    synchronized DailyReports begun() {
        before.run();
        before = () -> { };
        return reports;
    }

    /** Says something about the reports as a whole. Any thread. */
    void warn(String problem) {
        tell(null, problem);
    }

    /** Begins to look at the clock. */
    void start() {
        worker.scheduleWithFixedDelay(this::look, FIRST_LOOK.toMillis(), LOOK.toMillis(), TimeUnit.MILLISECONDS);
    }

    public DailyReports reports() {
        return reports;
    }

    public DailyPreferences preferences() {
        return preferences;
    }

    DailySchedule schedule() {
        return schedule;
    }

    boolean connected() {
        return connected.getAsBoolean();
    }

    /** Whether the report of now could be written: the exchanges trade that day, and the broker answers. Any thread. */
    boolean possible() {
        return schedule.belongsTo(reports.fitting(), reports.fittingDay()) && connected();
    }

    /** Whether a report is being written right now. Any thread. */
    boolean writing() {
        return writing;
    }

    Instant now() {
        return clock.instant();
    }

    AdvisorVoice voice() {
        return voice.get();
    }

    /** Another voice than the one of the program, for tests. */
    void speakWith(Supplier<AdvisorVoice> other) {
        voice = other;
    }

    /** What is being written; null while nothing is. JavaFX thread. */
    public ReadOnlyObjectProperty<Work> workProperty() {
        return work.getReadOnlyProperty();
    }

    /** Why the last report did not come about, for the user; empty otherwise. JavaFX thread. */
    public ReadOnlyStringProperty troubleProperty() {
        return trouble.getReadOnlyProperty();
    }

    /** The report somebody asked for from outside the page; the window that shows it sets this back to null. JavaFX thread. */
    public ObjectProperty<ReportWish> wantedProperty() {
        return wanted;
    }

    /** Says what the window shows as soon as it is in front; whoever calls this brings it there. JavaFX thread. */
    public void expect(ReportWish wish) {
        // The same wish once more is a new one.
        wanted.set(null);
        wanted.set(wish);
        PauseTransition over = new PauseTransition(COMING);
        over.setOnFinished(event -> {
            if (wanted.get() == wish) wanted.set(null);
        });
        over.play();
    }

    /** Writes a report in the background; a second wish for the same one while it is being written changes nothing. JavaFX thread. */
    public void write(DailyKind kind, DailyReports.Words words) {
        Work now = work.get();
        if (now != null && now.kind() == kind && now.words() == words) return;
        trouble.set("");
        writing = true;
        work.set(new Work(kind, words, "Daten sammeln"));
        try {
            worker.execute(() -> make(kind, words));
        } catch (RejectedExecutionException closing) {
            writing = false;
            work.set(null);
        }
    }

    /** @return the report; null when it did not come about */
    private DailyReport make(DailyKind kind, DailyReports.Words words) {
        try {
            tell(new Work(kind, words, "Daten sammeln"), "");
            DailyReport report = reports.create(kind, words, step -> tell(new Work(kind, words, step), ""));
            tell(null, "");
            return report;
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "Ein Tagesbericht ist nicht zustande gekommen.", failure);
            tell(null, "Der " + kind.noun() + " ist nicht zustande gekommen. Versuche es gleich noch einmal.");
            return null;
        }
    }

    private void tell(Work now, String problem) {
        writing = now != null;
        Platform.runLater(() -> {
            work.set(now);
            trouble.set(problem);
        });
    }

    /**
     * Sees to it that somebody who opens the page finds the report that fits the moment: it is written now, from data and free
     * of charge, when nobody has written it yet. Reads the archive, so not on the JavaFX thread.
     *
     * @return whether a new report is on its way
     */
    synchronized boolean prepare() {
        DailyReport there = begun().current().orElse(null);
        if (there != null && !early(there) || !possible()) return false;
        DailyKind kind = reports.fitting();
        // Whoever has switched the advisors on and comes before the clock has looked gets theirs right away.
        boolean due = schedule.due(clock.instant(), preferences.current(), each -> settled(each, preferences.current())).filter(each -> each.kind() == kind).isPresent();
        DailyReports.Words words = due && preferences.current().automatic() == DailySettings.Automatic.ADVISORS ? DailyReports.Words.ADVISORS_WITHIN_LIMIT : DailyReports.Words.PROGRAM;
        Platform.runLater(() -> {
            if (work.get() == null) write(kind, words);
        });
        return true;
    }

    /** One from before its time lacks what it is there for, e.g. the close in New York, once that time has come. What the advisors wrote stays. */
    private boolean early(DailyReport report) {
        Instant due = schedule.at(report.kind(), reports.fittingDay(), preferences.current().slot(report.kind()).time());
        return !report.worded() && report.createdAt().isBefore(due) && !clock.instant().isBefore(due);
    }

    // ── By itself ───────────────────────────────────────────────

    /** Writes the report that is due, if one is; the clock calls it again and again. */
    void look() {
        try {
            DailySettings settings = preferences.current();
            DailySchedule.Due due = schedule.due(clock.instant(), settings, each -> settled(each, settings)).orElse(null);
            if (due == null || !connected.getAsBoolean() || tooSoon(due)) return;
            boolean advisors = settings.automatic() == DailySettings.Automatic.ADVISORS;
            DailyReport report = make(due.kind(), advisors ? DailyReports.Words.ADVISORS_WITHIN_LIMIT : DailyReports.Words.PROGRAM);
            if (report == null) failures.merge(due, new Failed(1, clock.instant()), (before, now) -> new Failed(before.times() + 1, now.last()));
            else announce(report);
        } catch (RuntimeException failure) {
            // A timer that throws would never look again.
            LOG.log(Level.WARNING, "Nach fälligen Tagesberichten konnte nicht gesehen werden.", failure);
        }
    }

    /** Whether nothing is left to do for a report that was due: it is there as the user wants it, or it failed too often. */
    private boolean settled(DailySchedule.Due due, DailySettings settings) {
        Failed failed = failures.get(due);
        if (failed != null && failed.times() >= TRIES) return true;
        // One the advisors were asked for and could not write says why; asking again would change nothing.
        // A report of the week that is made up for on Sunday carries that day.
        return reports.list(new DailyReportStore.Query("", due.day(), null, due.kind(), 30)).stream().filter(report -> !report.createdAt().isBefore(due.at()))
                .anyMatch(report -> settings.automatic() != DailySettings.Automatic.ADVISORS || report.author().asked() || !report.author().note().isEmpty());
    }

    private boolean tooSoon(DailySchedule.Due due) {
        Failed failed = failures.get(due);
        return failed != null && clock.instant().isBefore(failed.last().plus(Duration.ofMinutes(5L * failed.times())));
    }

    private void announce(DailyReport report) {
        String first = report.parts().isEmpty() ? "" : DailyText.plain(report.parts().getFirst().sentences().getFirst().text());
        String title = "Dein " + report.kind().noun() + " ist da";
        notifications.tell(new Notice("daily-report", Notice.Kind.REPORT, title, first, null, report.createdAt(), () -> show(report.id(), false))
                .offering(Notice.Action.of("Vorlesen", () -> show(report.id(), true))).saying(title + "."));
    }

    /** Brings the page on screen with this report. Any thread. */
    public void show(String report, boolean aloud) {
        Platform.runLater(() -> expect(new ReportWish(report, aloud, "")));
        Thread.ofVirtual().name("Tagesbericht zeigen").start(window);
    }

    /** Brings the page on screen with the newest report. Any thread. */
    public void show() {
        show(DailyReportStore.Query.newest(1));
    }

    /** Brings the page on screen with the newest report of this kind, or with the one that fits when there is none. Any thread. */
    public void show(DailyKind kind) {
        show(DailyReportStore.Query.newest(1).with(kind));
    }

    private void show(DailyReportStore.Query newest) {
        Thread.ofVirtual().name("Tagesbericht zeigen").start(() -> {
            reports.list(newest).stream().findFirst().ifPresent(report -> Platform.runLater(() -> expect(new ReportWish(report.id(), false, ""))));
            window.run();
        });
    }

    @Override public void close() {
        worker.shutdownNow();
    }
}
