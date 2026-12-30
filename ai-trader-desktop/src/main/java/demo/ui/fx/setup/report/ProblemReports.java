package demo.ui.fx.setup.report;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.MainWindow;
import demo.ui.fx.setup.StateWords;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.stage.Stage;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.stream.Stream;

/**
 * "Etwas stimmt nicht": pictures of the windows, the log and the state of the program in one file, without what is
 * personal. The pictures are taken the moment the user asks, so they show what the user saw. One per program.
 */
public final class ProblemReports {
    private static final Logger LOG = Logger.getLogger(ProblemReports.class.getName());
    private static final String CRASH_TOLD = "report.crash.told";
    /** The program's own threads may be what hangs. */
    private static final Executor ASIDE = task -> Thread.ofPlatform().daemon().name("aitrader-report").start(task);

    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final DataSources sources;
    private final Stage main;
    private final Path home;
    private final boolean demo;
    private final UserSecurities securities;
    private final Preferences store = Preferences.userNodeForPackage(ProblemReports.class);
    /** What the user wrote into a report that was not saved. */
    private final StringProperty said = new SimpleStringProperty("");
    private boolean open;

    private ProblemReports(DesktopContext context, FxPerspectives perspectives, DataSources sources, Stage main, Path home, boolean demo) {
        this.context = context;
        this.perspectives = perspectives;
        this.sources = sources;
        this.main = main;
        this.home = home;
        this.demo = demo;
        securities = new UserSecurities(context, perspectives);
    }

    /**
     * Puts the report into the menu and the search and lets an unexpected error lead to it. Call once the main window is shown.
     *
     * @param home where the program keeps its data
     */
    public static void attach(MainWindow window, Stage main, DesktopContext context, FxPerspectives perspectives, DataSources sources, Path home, boolean demo) {
        ProblemReports reports = new ProblemReports(context, perspectives, sources, main, home, demo);
        window.shortcuts().on(DeskShortcuts.REPORT, reports::open);
        window.errorHandler().reportWith(reports::open);
        ASIDE.execute(reports::tellOfCrash);
    }

    /** Opens the window of the report, on the JavaFX thread. */
    public void open() {
        if (open) return;
        PersonalData data = data(context, securities);
        List<WindowPicture> pictures = WindowPictures.take(main, data);
        List<String> desk = desk(pictures);
        open = true;
        new ReportWindow(main, pictures, data, new ReportWindow.Place(ReportFile.usualFolder(), Clock.systemDefaultZone(), ASIDE), said, store)
                .open(new Texts(desk), () -> open = false);
    }

    private List<String> desk(List<WindowPicture> pictures) {
        try {
            return ProgramState.desk(main, perspectives, context.connection(), sources, pictures);
        } catch (RuntimeException broken) {
            // What does not work may be exactly this; the rest of the report says more than none.
            LOG.log(Level.WARNING, "The state of the desk cannot be told", broken);
            return List.of("Welche Fenster offen sind, lässt sich nicht lesen.");
        }
    }

    /** What is personal right now. On the JavaFX thread. */
    static PersonalData data(DesktopContext context, UserSecurities securities) {
        return new PersonalData(PersonalData.Known.here(accounts(context), securities.all(), limits(context)));
    }

    /** Practice accounts are no secret, their names are the same for everybody. */
    private static List<String> accounts(DesktopContext context) {
        return context.accountOverview().accounts().stream().filter(account -> !PracticeAccounts.isPractice(account)).map(AccountId::value).toList();
    }

    private static List<BigDecimal> limits(DesktopContext context) {
        return context.research().find(TraderProfiles.class).map(profiles -> limits(profiles.current())).orElse(List.of());
    }

    /** From "Mein Handel". What the program proposes to everybody says nothing about the user. */
    static List<BigDecimal> limits(TraderProfile own) {
        return Stream.<Function<TraderProfile, Money>>of(TraderProfile::stakePerTrade, TraderProfile::lossPerTrade)
                .filter(limit -> !limit.apply(own).sameValue(limit.apply(TraderProfile.standard()))).map(limit -> limit.apply(own).amount()).toList();
    }

    private final class Texts implements ReportWindow.Texts {
        private final List<String> desk;

        private Texts(List<String> desk) {
            this.desk = desk;
        }

        @Override public List<String> state() {
            List<String> state = new ArrayList<>(ProgramState.program(demo));
            state.add("");
            state.addAll(desk);
            return state;
        }

        @Override public List<String> log() throws IOException {
            return LogExcerpt.read(home.resolve("logs"), LocalDateTime.now());
        }

        @Override public ReportWindow.Crash crash() {
            Instant now = Instant.now();
            return CrashFile.newest(CrashFile.usualPlaces(), now.minus(CrashFile.BACK))
                    .map(file -> new ReportWindow.Crash("Absturz, " + StateWords.when(file.time(), now, ZoneId.systemDefault()), file.lines())).orElse(null);
        }
    }

    /** The program could not tell it itself: it was gone from one moment to the next. */
    private void tellOfCrash() {
        Notifications notices = context.research().find(Notifications.class).orElse(null);
        if (notices == null) return;
        Instant now = Instant.now(), told = Instant.ofEpochMilli(store.getLong(CRASH_TOLD, 0));
        CrashFile.newest(CrashFile.usualPlaces(), now.minus(CrashFile.BACK)).filter(file -> file.time().isAfter(told)).ifPresent(file -> {
            store.putLong(CRASH_TOLD, file.time().toEpochMilli());
            notices.tell(new Notice("program-crash", Notice.Kind.PROBLEM, "AiTrader ist abgestürzt",
                    "Das war " + StateWords.when(file.time(), now, ZoneId.systemDefault()) + ". Mit einem Bericht lässt sich die Ursache suchen.", now)
                    .offering(Notice.Action.of("Bericht", this::open)));
        });
    }
}
