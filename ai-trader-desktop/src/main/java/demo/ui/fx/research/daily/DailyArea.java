package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.daily.ArchiveRows;
import com.aresstack.aitrader.application.daily.ArchiveSearch;
import com.aresstack.aitrader.application.daily.DailyReportStore;
import com.aresstack.aitrader.application.daily.DailyReports;
import com.aresstack.aitrader.application.daily.ReportWish;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import com.aresstack.aitrader.domain.briefing.daily.WatchPoint;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.settings.SettingsWindow;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The daily reports in the window "Investmentanalyse": all of them in a list by day, and the one that is read. Whoever opens
 * it finds the report that fits the moment; it is written then if nobody has written it yet.
 */
public final class DailyArea extends StackPane implements AutoCloseable {
    /** The list and a report beside it need at least this much. */
    private static final double BESIDE = 700;
    private static final int MOST = 150;
    /** Longer than any report takes to be written, also by the advisors. */
    private static final long PATIENCE = TimeUnit.MINUTES.toNanos(5);
    private static final PseudoClass OVER = PseudoClass.getPseudoClass("over");

    private final Newsroom room;
    private final DesktopContext context;
    private final ReportPage page;
    private final ArchiveList archive;
    private final BorderPane beside = new BorderPane();
    private final IconButton all = AdvisorMay.press(new IconButton(Icons.LIST, "Alle Berichte"));
    /** Takes the clicks beside the list while it lies over the report. */
    private final Region curtain = new Region();
    private final Subscription written, settings;
    /** Looks whether another report fits the moment by now. */
    private final Timeline clock = new Timeline(new KeyFrame(Duration.seconds(30), event -> tick()));
    private DailyKind fitting;
    /** Whether the page goes along with the newest report; it does until the user picks another one. */
    private boolean newest = true;
    /** Somebody has pressed a key of this window for it, so it is shown whatever else is on the page. */
    private boolean asked;
    /** Until when the report of now is read aloud as soon as it is there; nobody wants a voice out of nowhere much later. */
    private long aloudUntil = System.nanoTime();
    /** What is on its way to the page; null once it is there. */
    private Coming coming;
    /** How many reports have been written while this window was open; what was looked up before the last one is out of date. */
    private int arrivals;
    private int looking;
    private boolean closed;

    /** @param open ids of the windows of the perspective it stands in; asked on the JavaFX thread */
    public DailyArea(Newsroom room, DesktopContext context, Supplier<Set<String>> open) {
        this.room = room;
        this.context = context;
        getStyleClass().add("daily");
        setMinSize(0, 0);
        page = new ReportPage(room, context, open, new ReportPage.Host() {
            @Override public void choose(DailyReport version) {
                pick(version, null);
            }

            @Override public void write(DailyReports.Words words) {
                DailyArea.this.write(room.reports().fitting(), words);
            }
        });
        archive = new ArchiveList(new ArchiveList.Host() {
            @Override public void look(String typed) {
                list();
            }

            @Override public void open(DailyReport report, DailyReport.Passage found) {
                curtain(false);
                pick(report, found);
            }

            @Override public void write(DailyKind kind) {
                curtain(false);
                DailyArea.this.write(kind, DailyReports.Words.PROGRAM);
            }
        }, this::settings);
        all.setId("daily-all");
        all.setOnAction(event -> curtain(!archive.isVisible()));
        page.leading(all);
        page.hint(AccessHint.of("comdirect", "Für einen neuen Bericht fehlt die Verbindung zu comdirect.").then(this::enter));
        curtain.getStyleClass().add("daily-curtain");
        curtain.setOnMousePressed(event -> curtain(false));
        beside.setCenter(page);
        getChildren().add(beside);
        arrange(true);
        widthProperty().addListener((observable, before, width) -> arrange(width.doubleValue() >= BESIDE));
        addEventHandler(KeyEvent.KEY_PRESSED, this::pressed);

        written = room.reports().onReport(report -> Platform.runLater(() -> arrived(report)));
        settings = room.preferences().onChange(changed -> Platform.runLater(() -> {
            page.windows(changed.windows());
            list();
        }));
        clock.setCycleCount(Animation.INDEFINITE);
        clock.play();
        enter();
    }

    // ── Beside each other, or the list over the report ──────────

    private void arrange(boolean wide) {
        if (wide == (archive.getParent() == beside) && archive.getParent() != null) return;
        beside.setLeft(null);
        getChildren().removeAll(curtain, archive);
        archive.pseudoClassStateChanged(OVER, !wide);
        all.setVisible(!wide);
        if (wide) {
            archive.setVisible(true);
            beside.setLeft(archive);
        } else {
            StackPane.setAlignment(archive, Pos.CENTER_LEFT);
            getChildren().addAll(curtain, archive);
            curtain(false);
        }
    }

    private void curtain(boolean open) {
        if (archive.getParent() == beside) return;
        archive.setVisible(open);
        curtain.setVisible(open);
    }

    private void pressed(KeyEvent event) {
        if (event.getTarget() instanceof TextInputControl) return;
        if (event.getCode() == KeyCode.SPACE) page.playOrPause();
        else if (event.getCode() == KeyCode.ESCAPE && curtain.isVisible()) curtain(false);
        else return;
        event.consume();
    }

    // ── Which report is shown ───────────────────────────────────

    /** Reads the archive again and sees to it that the report of now is there. */
    public void refresh() {
        enter();
    }

    /** What the window's menu offers for this area. */
    public List<MenuItem> options() {
        MenuItem settings = new MenuItem("Berichte einstellen …");
        settings.setOnAction(event -> settings());
        return List.of(page.copying(), settings);
    }

    private void settings() {
        context.research().find(SettingsWindow.class).ifPresent(window -> window.show(getScene() == null ? null : getScene().getWindow(), "daily"));
    }

    /** Shows what somebody asked for outside this window, e.g. with a click on a line of the page "Heute". */
    public void show(ReportWish wish) {
        if (wish.report().isEmpty()) {
            newest = true;
            aloudUntil = System.nanoTime() + (wish.aloud() ? PATIENCE : 0);
            enter();
            return;
        }
        work(() -> room.reports().find(wish.report()).orElse(null), report -> {
            if (report == null) return;
            newest = true;
            show(report, report.telling(wish.fact()).orElse(null), wish.aloud());
        });
    }

    /** What there is when somebody comes to read. */
    private record Found(DailyReport report, boolean ofNow) {
    }

    /**
     * A report that is being got ready for the page.
     *
     * @param found the sentence to bring into view; null for the beginning
     */
    private record Coming(DailyReport report, DailyReport.Passage found, boolean aloud) {
    }

    /** Somebody has come to read: everything there is, and the report of now if it is missing. */
    private void enter() {
        list();
        int before = arrivals;
        work(() -> {
            boolean writing = room.prepare();
            DailyReport now = room.reports().current().orElse(null);
            // While a new one is being written the one before it can be read.
            return new Found(now != null ? now : room.reports().newest().orElse(null), now != null && !writing);
        }, found -> {
            list();
            DailyReport report = found.report();
            boolean aloud = found.ofNow() && aloud();
            if (bare() && report == null) missing();
            else if (report != null && (bare() || aloud || newest && before == arrivals && silent())) show(report, null, aloud);
        });
    }

    /** Whether there is nothing to read, and nothing on its way either. */
    private boolean bare() {
        return page.shown() == null && coming == null;
    }

    private boolean silent() {
        return page.reader().state() == ReportReader.State.SILENT;
    }

    /** Whether somebody is waiting to hear the report of now; whoever asks sees to it. */
    private boolean aloud() {
        boolean waiting = aloudUntil - System.nanoTime() > 0;
        aloudUntil = System.nanoTime();
        return waiting;
    }

    /** The user has chosen this one in the window. */
    private void pick(DailyReport report, DailyReport.Passage found) {
        newest = false;
        aloudUntil = System.nanoTime();
        coming = null;
        show(report, found, false);
    }

    private void missing() {
        if (room.workProperty().get() != null) return;
        if (room.connected()) page.nothing("Noch kein Bericht da", "Schreiben", () -> write(room.reports().fitting(), DailyReports.Words.PROGRAM));
        else page.nothing("Noch kein Bericht da", null, null);
    }

    private void write(DailyKind kind, DailyReports.Words words) {
        asked = true;
        room.write(kind, words);
    }

    private void arrived(DailyReport report) {
        if (closed) return;
        arrivals++;
        list();
        // Whoever is listening or has picked an older report is not interrupted; the new one stands in the list.
        boolean aloud = ofNow(report) && aloud();
        if (bare() || asked || aloud || newest && silent()) {
            newest = true;
            asked = false;
            show(report, null, aloud);
        } else again();
    }

    private boolean ofNow(DailyReport report) {
        return report.kind() == room.reports().fitting() && report.day().equals(room.reports().fittingDay());
    }

    private void tick() {
        DailyKind now = room.reports().fitting();
        if (now == fitting) return;
        fitting = now;
        list();
    }

    private void list() {
        if (closed) return;
        fitting = room.reports().fitting();
        int mine = ++looking;
        ArchiveSearch search = ArchiveSearch.of(archive.typed(), room.reports().today());
        work(() -> ArchiveRows.of(room.reports().list(search.query(MOST)), search, room.now(), room.preferences().current(), room.schedule()), rows -> {
            if (mine == looking) archive.show(rows, search);
        });
    }

    /**
     * Gets a report ready and shows it. The last one wins: one that takes longer than the one after it is not shown any more.
     *
     * @param found the sentence to bring into view; null for the beginning
     */
    private void show(DailyReport report, DailyReport.Passage found, boolean aloud) {
        archive.mark(report);
        boolean again = coming != null && coming.report().id().equals(report.id());
        Coming mine = coming = new Coming(report, found == null && again ? coming.found() : found, aloud || again && coming.aloud());
        work(() -> shown(report), loaded -> {
            if (coming != mine) return;
            coming = null;
            page.show(loaded);
            if (mine.found() != null) page.find(mine.found().section(), mine.found().at());
            if (mine.aloud() && page.reader().state() != ReportReader.State.READING) page.playOrPause();
        });
    }

    /** The same report again, because another version of it or a verdict on it may have come. */
    private void again() {
        if (page.shown() == null) return;
        DailyReport report = page.shown().report();
        work(() -> shown(report), loaded -> {
            if (page.shown().report().id().equals(report.id())) page.show(loaded);
        });
    }

    private ReportPage.Shown shown(DailyReport report) {
        DailyReports reports = room.reports();
        List<DailyReport> versions = reports.list(new DailyReportStore.Query("", report.day(), report.day(), report.kind(), 30));
        List<DailyReport> later = report.watch().isEmpty() ? List.of() : reports.list(DailyReportStore.Query.between(report.day(), report.day().plusDays(7)));
        // The newest report has the last word on a point.
        Map<WatchPoint, WatchOutcome> became = new HashMap<>();
        for (DailyReport each : later) if (each.createdAt().isAfter(report.createdAt())) each.outcomes().forEach(outcome -> became.putIfAbsent(outcome.point(), outcome));
        return new ReportPage.Shown(report, versions, report.watch().stream().map(became::get).filter(Objects::nonNull).toList());
    }

    private <T> void work(Supplier<T> task, Consumer<T> then) {
        context.worker().execute(() -> {
            try {
                T done = task.get();
                Platform.runLater(() -> {
                    if (!closed) then.accept(done);
                });
            } catch (RuntimeException failure) {
                Logger.getLogger(DailyArea.class.getName()).log(Level.WARNING, "Die Tagesberichte lassen sich nicht lesen.", failure);
            }
        });
    }

    public Presentable presentable() {
        return page;
    }

    ReportPage page() {
        return page;
    }

    @Override public void close() {
        closed = true;
        clock.stop();
        written.close();
        settings.close();
        page.close();
    }
}
