package demo.ui.fx.research.daily;

import com.aresstack.aitrader.adapter.warehouse.H2DailyReports;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.backup.LiveFiles;
import com.aresstack.aitrader.application.daily.DailyPreferences;
import com.aresstack.aitrader.application.daily.DailyReports;
import com.aresstack.aitrader.application.daily.DailySchedule;
import com.aresstack.aitrader.application.daily.DailySources;
import com.aresstack.aitrader.application.daily.DailyTools;
import com.aresstack.aitrader.application.daily.DeskDailySources;
import com.aresstack.aitrader.application.daily.ReportCard;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.today.TodayCards;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import demo.ui.fx.DemoMode;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Entry point of the daily reports: the archive, the newsroom that writes them and the tools of the advisors. They are read
 * in the window "Investmentanalyse", which finds the {@link Newsroom} among the services.
 */
public final class DailyFeature {
    private static final String FOLDER = "daily";

    private DailyFeature() {
    }

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        DesktopContext context = setup.context();
        Clock clock = setup.environment().clock();
        DailyDesks desks = new DailyDesks(setup);
        DailySources sources = new DeskDailySources(desks.at(clock));
        Newsroom[] room = new Newsroom[1];
        LateArchive archive = new LateArchive(setup.folder(FOLDER), setup.environment().worker(),
                store -> services.find(LiveFiles.class).ifPresent(live -> live.add("research/" + FOLDER + "/" + H2DailyReports.FILE, store)),
                () -> room[0].warn("Das Archiv der Berichte lässt sich nicht öffnen. Neue Berichte gehen beim Beenden verloren."));
        DailyReports reports = new DailyReports(clock, DailyDesks.ZONE, sources, () -> services.find(BackgroundModel.class), archive, HeadlinePlaces.bundled());
        DailySchedule schedule = new DailySchedule(DailyDesks.ZONE);
        room[0] = new Newsroom(reports, new DailyPreferences(new DailySettingsFile(setup.folder(FOLDER))), schedule, services.findOr(Notifications.class, new Notifications()),
                () -> DailyDesks.connected(context), () -> Stagehand.get().open(PanelKind.INSIGHT.label(), ""), clock);
        if (DemoMode.active()) room[0].before(() -> EarlierDays.write(moment -> new DeskDailySources(desks.at(moment)), archive, schedule, clock.instant()));
        services.provide(LateArchive.class, archive);
        services.provide(Newsroom.class, room[0]);
        DailyTools.register(setup.tools(), reports, DailyDesks.ZONE);
        services.find(ProgramSearch.class).ifPresent(search -> offer(search, room[0]));
        services.find(TodayCards.class).ifPresent(cards -> cards.register(card(room[0])));
        room[0].start();
    }

    /** The report of the time of day on the page "Heute". */
    private static ReportCard card(Newsroom room) {
        return new ReportCard(new ReportCard.Room() {
            @Override public DailyReports reports() {
                return room.begun();
            }

            @Override public boolean connected() {
                return room.connected();
            }

            @Override public boolean writing() {
                return room.writing();
            }

            @Override public int minutes(DailyReport report) {
                return ReportScript.of(report).minutes();
            }
        });
    }

    /**
     * The reports as a whole and each of the four in the search of the title bar, right after the windows. So whoever types
     * "Tagesberichte" gets something to read, not the page of the settings with the same name.
     */
    private static void offer(ProgramSearch search, Newsroom room) {
        ProgramEntry all = new ProgramEntry("Bericht", "Tagesberichte", "Alle Berichte, der neueste zuerst. Zum Lesen und Anhören",
                List.of("Berichte", "Bericht des Tages"), room::show);
        Stream<ProgramEntry> each = Arrays.stream(DailyKind.values()).map(kind -> new ProgramEntry("Bericht", kind.noun(), "Der neueste, zum Lesen und Anhören", switch (kind) {
            case MORNING -> List.of("Tagesbericht", "Frühbericht", "Morgenbriefing");
            case BEFORE_NEW_YORK -> List.of("Tagesbericht", "Vorbörse", "Bericht vor der Eröffnung");
            case EVENING -> List.of("Tagesbericht", "Tagesbilanz", "Tagesrückblick");
            case WEEK -> List.of("Wochenrückblick", "Wochenausblick");
        }, () -> room.show(kind)));
        List<ProgramEntry> entries = Stream.concat(Stream.of(all), each).toList();
        search.register("daily-reports", 150, () -> entries);
    }
}
