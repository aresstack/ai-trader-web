package demo.ui.fx.setup;

import com.aresstack.aitrader.adapter.local.backup.PreferencesCopy;
import com.aresstack.aitrader.adapter.local.backup.ZipBackupStore;
import com.aresstack.aitrader.adapter.warehouse.H2Warehouse;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.backup.BackupPart;
import com.aresstack.aitrader.application.backup.Backups;
import com.aresstack.aitrader.application.backup.LiveFiles;
import com.aresstack.aitrader.application.backup.RestoreResult;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.journal.Journal;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.fasterxml.jackson.databind.ObjectMapper;
import demo.ui.fx.DemoMode;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.research.journal.JournalDesk;
import demo.ui.fx.workspace.DesktopContext;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * The safety net under the user's data in the running program: brings back what was put ready before the last
 * end, makes the state of the day in the background and says so when that does not work. Everything that touches
 * files runs on a thread of its own, one after the other.
 */
public final class BackupDesk implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(BackupDesk.class.getName());
    /** The program has settled by then, and a first start has something worth keeping. */
    private static final Duration FIRST = Duration.ofMinutes(1);
    private static final Duration AGAIN = Duration.ofHours(1);
    /** A former run may still be writing its last files. */
    private static final Duration PATIENCE = Duration.ofSeconds(20);
    private static BackupDesk current;

    private final Path home;
    private final boolean demo;
    private final Clock clock;
    private final ZoneId zone = ZoneId.systemDefault();
    private final LiveFiles live = new LiveFiles();
    private final Backups backups;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "backup");
        thread.setDaemon(true);
        return thread;
    });
    private LocalDate told;

    private BackupDesk(Path home, boolean demo) {
        this.home = home;
        this.demo = demo;
        clock = demo ? DemoMode.clock() : Clock.systemUTC();
        // The demo shares the settings outside the data folder with the real program; it neither keeps nor changes them.
        ZipBackupStore store = new ZipBackupStore(home, demo, demo ? Optional.empty() : Optional.of(new PreferencesCopy()), live,
                ProgramVersion.text(), zone);
        store.restorePrepared(clock, PATIENCE);
        backups = new Backups(store, clock, zone);
    }

    /**
     * The backups of this data folder. The first call of a run brings back what was put ready before, so it has
     * to come before anything reads the data folder or the settings.
     */
    public static synchronized BackupDesk open(Path home, boolean demo) {
        Path folder = home.toAbsolutePath().normalize();
        if (current == null || !current.home.equals(folder) || current.demo != demo) current = new BackupDesk(folder, demo);
        return current;
    }

    public Backups backups() {
        return backups;
    }

    /** The thread for everything that reads or writes states. */
    public Executor worker() {
        return task -> {
            try {
                worker.execute(task);
            } catch (RejectedExecutionException closed) {
                // The program is ending.
            }
        };
    }

    public Clock clock() {
        return clock;
    }

    public ZoneId zone() {
        return zone;
    }

    /** To be called before the features are installed: one with a database that stays open names it to {@link LiveFiles}. */
    public void provide(ResearchServices services) {
        services.provide(Backups.class, backups);
        services.provide(LiveFiles.class, live);
    }

    /**
     * Starts the daily states once the windows are there.
     *
     * @param open brings the settings' page about the backups on screen
     */
    public void start(DesktopContext context, Runnable open) {
        context.research().find(H2Warehouse.class).ifPresent(warehouse -> live.add("research/insight/" + H2Warehouse.FILE, warehouse));
        describe(context);
        Notifications notices = context.research().findOr(Notifications.class, new Notifications());
        worker.scheduleWithFixedDelay(() -> daily(notices, open), FIRST.toMillis(), AGAIN.toMillis(), TimeUnit.MILLISECONDS);
        backups.restored().ifPresent(result -> tell(notices, result, open));
    }

    private void daily(Notifications notices, Runnable open) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        try {
            backups.daily().ifPresent(state -> LOG.info("State of the day: " + state.file().getFileName() + ", " + StateWords.size(state.size())));
            told = null;
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "No state of the day.", failure);
            // Once a day is enough to be told that a drive is missing.
            if (today.equals(told)) return;
            told = today;
            notices.tell(new Notice("backup", Notice.Kind.PROBLEM, "Heute noch nicht gesichert",
                    failure.getMessage() == null ? "" : failure.getMessage(), null, clock.instant(), open));
        }
    }

    /** What became of the state that was to be brought back. */
    private void tell(Notifications notices, RestoreResult result, Runnable open) {
        String when = StateWords.when(result.state(), clock.instant(), zone);
        notices.tell(result.worked()
                ? new Notice("backup-restored", Notice.Kind.INFO, "Stand zurückgeholt: " + when,
                "Der Stand von vorher ist auch noch da." + result.aside().map(folder ->
                        " Alte Dateien, die sich nicht lesen ließen, liegen in " + folder + ".").orElse(""), null, clock.instant(), open)
                : new Notice("backup-restored", Notice.Kind.PROBLEM, "Stand nicht zurückgeholt: " + when, result.problem(), null, clock.instant(), open));
    }

    // ── How much there is of each kind ────────────────────────

    private void describe(DesktopContext context) {
        backups.describe(BackupPart.WATCHLISTS, () -> {
            var lists = context.watchlists().all();
            return StateWords.together(StateWords.amount(lists.size(), "Liste", "Listen"),
                    StateWords.amount(lists.stream().mapToInt(list -> list.entries().size()).sum(), "Wert", "Werte"));
        });
        backups.describe(BackupPart.DRAWINGS, () -> StateWords.together(StateWords.amount(drawings(), "Zeichnung", "Zeichnungen")));
        backups.describe(BackupPart.CONVERSATIONS, () -> StateWords.together(StateWords.amount(messages(), "Nachricht", "Nachrichten")));
        backups.describe(BackupPart.COMPANIES, () -> StateWords.together(StateWords.amount(companies(), "Firma", "Firmen")));
        backups.describe(BackupPart.IDEAS, () -> context.research().find(Insights.class).map(insights ->
                StateWords.together(StateWords.amount(insights.hypotheses().size(), "These", "Thesen"),
                        StateWords.amount(insights.reports().size(), "Bericht", "Berichte"))).orElse(""));
        backups.describe(BackupPart.ALERTS, () -> context.research().find(AlertDesk.class).map(alerts ->
                StateWords.together(StateWords.amount(alerts.all().size(), "Alarm", "Alarme"))).orElse(""));
        backups.describe(BackupPart.PRACTICE, () -> context.research().find(PracticeDesk.class).map(practice -> {
            var accounts = practice.broker().ownAccounts();
            return StateWords.together(StateWords.amount(accounts.size(), "Konto", "Konten"),
                    StateWords.amount(accounts.stream().mapToInt(account -> practice.broker().bookings(account).size()).sum(), "Buchung", "Buchungen"));
        }).orElse(""));
        backups.describe(BackupPart.JOURNAL, () -> context.research().find(JournalDesk.class).map(JournalDesk::journal).filter(Journal::ready).map(journal ->
                StateWords.together(StateWords.amount(journal.pages().stream().mapToInt(page -> page.trades().trades().size()).sum(),
                        "Geschäft", "Geschäfte"))).orElse(""));
        backups.describe(BackupPart.SCHOOL, () -> StateWords.together(StateWords.amount(lessons(), "Lektion", "Lektionen")));
        backups.describe(BackupPart.TRADING, () ->
                StateWords.together(StateWords.amount(context.trading().plans().plans().size(), "Handelsplan", "Handelspläne")));
    }

    private long drawings() {
        Path file = home.resolve("drawings.json");
        if (!Files.isRegularFile(file)) return 0;
        long number = 0;
        try {
            for (var chart : new ObjectMapper().readTree(file.toFile()).path("charts")) number += chart.size();
        } catch (IOException unreadable) {
            throw new java.io.UncheckedIOException(unreadable);
        }
        return number;
    }

    /** The lessons the user has finished. */
    private long lessons() {
        Path file = home.resolve("research/school/progress.json");
        if (!Files.isRegularFile(file)) return 0;
        try {
            return new ObjectMapper().readTree(file.toFile()).path("data").path("done").size();
        } catch (IOException unreadable) {
            throw new java.io.UncheckedIOException(unreadable);
        }
    }

    private long messages() {
        long number = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(home.resolve("assistant/conversations"), "*.jsonl")) {
            for (Path file : files) {
                try (Stream<String> lines = Files.lines(file)) {
                    number += lines.filter(line -> !line.isBlank()).count();
                }
            }
        } catch (IOException none) {
            return number;
        }
        return number;
    }

    private long companies() {
        Set<String> names = new HashSet<>();
        for (String kind : List.of("fundamentals", "analysts")) {
            try (DirectoryStream<Path> folders = Files.newDirectoryStream(home.resolve("informer").resolve(kind))) {
                for (Path folder : folders) names.add(folder.getFileName().toString());
            } catch (IOException none) {
                // Nothing collected yet.
            }
        }
        return names.size();
    }

    /** To be called before the databases are closed: a state that is being written is given up and leaves nothing behind. */
    @Override public void close() {
        worker.shutdownNow();
        try {
            if (!worker.awaitTermination(5, TimeUnit.SECONDS)) LOG.warning("A state was still being written.");
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
        synchronized (BackupDesk.class) {
            if (current == this) current = null;
        }
    }
}
