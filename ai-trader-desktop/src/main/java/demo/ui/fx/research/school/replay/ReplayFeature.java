package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.analysis.replay.PatternCases;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.replay.CaseFinder;
import com.aresstack.aitrader.application.replay.InventedCourses;
import com.aresstack.aitrader.application.replay.ReplayDesk;
import com.aresstack.aitrader.application.replay.ReplayTools;
import com.aresstack.aitrader.application.replay.RoundMaker;
import com.aresstack.aitrader.application.replay.StoredCourses;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.replay.ReplayCosts;
import com.aresstack.aitrader.domain.replay.ReplayHappening;
import demo.ui.fx.DemoMode;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.school.SchoolDesk;
import demo.ui.fx.research.school.SchoolReplay;
import javafx.application.Platform;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Exercises on old prices, part of the trading school: provides {@link SchoolReplay} for its window and the tools of
 * the advisors. The prices are the daily bars the program keeps on disk anyway; while there are too few of them, and
 * in the demo mode, the courses are invented ones that come with the program.
 */
public final class ReplayFeature {
    /** The markets whose whole history is worth having here: what the user trades, and enough of it. */
    private static final List<String> THOROUGHLY = List.of("sp500", "dax");

    private ReplayFeature() {
    }

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        boolean demo = DemoMode.active();
        StoredCourses stored = new StoredCourses(() -> demo ? Optional.empty() : services.find(DailyHistory.class), () -> markets(services),
                (isin, from, to) -> happenings(services, isin, from, to), setup.environment().clock());
        List<CaseFinder> finders = new ArrayList<>(CaseFinder.basic());
        finders.add(new PatternCases());

        Worker worker = new Worker();
        ReplayFiles files = new ReplayFiles(setup.folder("replay"));
        ReplayDesk desk = new ReplayDesk(new RoundMaker(stored, new InventedCourses(ReplayCast.bundled()), finders, new Random()), files,
                () -> costs(services), setup.environment().clock(), worker, Platform::runLater);
        services.provide(ReplayDesk.class, desk);
        services.provide(Worker.class, worker);

        AtomicBoolean wanted = new AtomicBoolean(demo);
        services.provide(SchoolReplay.class, new ReplayExercises(desk, files, worker, () -> {
            // Only who practises needs ten years of prices; the program then fetches them in the background, bit by bit.
            if (wanted.compareAndSet(false, true)) {
                services.find(HistoryKeeper.class).ifPresent(keeper -> THOROUGHLY.forEach(market -> keeper.want("replay", market, HistoryKeeper.ALL_SESSIONS)));
            }
        }));
        ReplayTools.register(setup.tools(), desk, Platform::runLater, exercise -> services.find(SchoolDesk.class)
                .orElseThrow(() -> new IllegalStateException("Die Trading-Schule ist gerade nicht erreichbar.")).showReplay(exercise));
    }

    /** What the user puts into one trade, as "Mein Handel" says. */
    private static ReplayCosts costs(ResearchServices services) {
        double stake = services.find(TraderProfiles.class).map(profiles -> profiles.current().stakePerTrade().amount().doubleValue()).orElse(0.0);
        return stake > 0 ? ReplayCosts.USUAL.withAmount(stake) : ReplayCosts.USUAL;
    }

    private static List<HistoryGroup> markets(ResearchServices services) {
        IndexUniverses universes = services.find(IndexUniverses.class).orElse(null);
        if (universes == null) return List.of();
        List<HistoryGroup> markets = new ArrayList<>();
        for (IndexUniverses.Definition market : universes.definitions()) {
            if (!market.code().startsWith(IndexUniverses.DEMO)) universes.group(market.code()).ifPresent(markets::add);
        }
        return markets;
    }

    /** What the calendar knows of a company; it reaches back about a year. */
    private static List<ReplayHappening> happenings(ResearchServices services, String isin, LocalDate from, LocalDate to) {
        List<ReplayHappening> happenings = new ArrayList<>();
        services.find(EventCalendar.class).ifPresent(calendar -> calendar.entries(EventQuery.between(from, to).forSubjects(Set.of(isin))).forEach(entry -> {
            if (entry.timing().dated()) happenings.add(new ReplayHappening(entry.timing().date(), entry.kind().label()));
        }));
        return happenings;
    }

    /** One thread for everything that takes a moment here; it is let finish what it is writing before the program ends. */
    private static final class Worker implements java.util.concurrent.Executor, AutoCloseable {
        private final ExecutorService thread = Executors.newSingleThreadExecutor(task -> {
            Thread created = new Thread(task, "replay");
            created.setDaemon(true);
            return created;
        });

        @Override public void execute(Runnable task) {
            if (!thread.isShutdown()) thread.execute(task);
        }

        @Override public void close() throws InterruptedException {
            thread.shutdown();
            thread.awaitTermination(3, TimeUnit.SECONDS);
        }
    }
}
