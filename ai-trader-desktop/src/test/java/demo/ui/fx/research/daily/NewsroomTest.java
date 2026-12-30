package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.ModelPrice;
import com.aresstack.aitrader.application.background.PlainModel;
import com.aresstack.aitrader.application.daily.DailyInputs;
import com.aresstack.aitrader.application.daily.DailyPreferences;
import com.aresstack.aitrader.application.daily.DailyReportStore;
import com.aresstack.aitrader.application.daily.DailyReports;
import com.aresstack.aitrader.application.daily.DailySchedule;
import com.aresstack.aitrader.application.daily.DailySettings;
import com.aresstack.aitrader.application.daily.DailySources;
import com.aresstack.aitrader.application.daily.ReportWish;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reports at their time: none before the user has turned them on, none twice, and no cost beyond what is allowed. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class NewsroomTest implements DailySources, PlainModel {
    private static final LocalDate TUESDAY = Samples.TUESDAY, SATURDAY = TUESDAY.plusDays(4);

    private Instant now = at(TUESDAY, 7, 29);
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() {
            return DailyDesks.ZONE;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    };
    private boolean connected = true, broken;
    private int read, asked;
    private final AtomicInteger opened = new AtomicInteger();
    private final DailyReportStore store = DailyReportStore.inMemory();
    private final DailyPreferences preferences = new DailyPreferences(DailyPreferences.Store.none());
    private final Notifications notifications = new Notifications();
    private final List<Notice> told = new CopyOnWriteArrayList<>();
    private final BackgroundModel model = new BackgroundModel(this, new BackgroundModel.Store() {
        @Override public BackgroundModel.State load() {
            return BackgroundModel.State.fresh();
        }

        @Override public void save(BackgroundModel.State state) {
        }
    }, BackgroundModel.Shelf.none(), BackgroundModel.Teller.silent(), clock);
    private final Newsroom room = new Newsroom(new DailyReports(clock, DailyDesks.ZONE, this, () -> Optional.of(model), store, HeadlinePlaces.bundled()), preferences,
            new DailySchedule(DailyDesks.ZONE), notifications, () -> connected, opened::incrementAndGet, clock);

    {
        notifications.listen(told::add);
    }

    @BeforeAll static void startToolkit() {
        try {
            javafx.application.Platform.startup(() -> javafx.application.Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of this JVM started it.
        }
    }

    @AfterEach void close() {
        room.close();
        model.close();
    }

    @Test void nothingComesBeforeItIsTurnedOn() {
        for (now = at(TUESDAY, 7, 0); now.isBefore(at(TUESDAY.plusDays(5), 0, 0)); now = now.plus(Duration.ofMinutes(30))) room.look();
        assertEquals(0, read);
        assertEquals(List.of(), told);
    }

    @Test void everyReportComesOnceAtItsTimeAndIsAnnounced() throws Exception {
        automatic(DailySettings.Automatic.DATA);
        room.look();
        assertEquals(0, read, "a minute too early");
        for (now = at(TUESDAY, 7, 30); now.isBefore(at(TUESDAY.plusDays(1), 0, 0)); now = now.plus(Duration.ofMinutes(5))) room.look();
        assertEquals(List.of(DailyKind.EVENING, DailyKind.BEFORE_NEW_YORK, DailyKind.MORNING), written());
        assertEquals(List.of("Dein Morgenbericht ist da", "Dein Bericht vor New York ist da", "Dein Abendbericht ist da"), told.stream().map(Notice::title).toList());
        assertEquals(0, asked, "from data it costs nothing");

        // The notice leads to the report, its button reads it aloud.
        told.getFirst().open().run();
        await("the window", () -> opened.get() == 1);
        assertEquals(new ReportWish("2026-03-03-073000-morgen", false, ""), onFx(() -> room.wantedProperty().get()));
        Notice.Action aloud = told.getLast().actions().getFirst();
        assertEquals("Vorlesen", aloud.label());
        aloud.run().run();
        await("the window again", () -> opened.get() == 2);
        assertTrue(onFx(() -> room.wantedProperty().get()).aloud());
    }

    @Test void aReportThatIsTurnedOffDoesNotComeAndWithoutTheBrokerNoneDoes() {
        automatic(DailySettings.Automatic.DATA);
        preferences.change(settings -> settings.withSlot(DailyKind.MORNING, new DailySettings.Slot(false, DailyKind.MORNING.usual())));
        now = at(TUESDAY, 8, 0);
        room.look();
        assertEquals(List.of(), written());
        connected = false;
        now = at(TUESDAY, 15, 1);
        room.look();
        assertEquals(List.of(), written(), "it would lack every price");
        connected = true;
        now = at(TUESDAY, 15, 20);
        room.look();
        assertEquals(List.of(DailyKind.BEFORE_NEW_YORK), written(), "made up for as soon as there are prices");
    }

    @Test void whatFailsIsTriedAgainAfterAWhileButNotForEver() throws Exception {
        automatic(DailySettings.Automatic.DATA);
        broken = true;
        now = at(TUESDAY, 7, 30);
        room.look();
        assertEquals(1, read);
        await("the reason", () -> onFx(() -> room.troubleProperty().get()).equals("Der Morgenbericht ist nicht zustande gekommen. Versuche es gleich noch einmal."));
        assertNull(onFx(() -> room.workProperty().get()));
        now = at(TUESDAY, 7, 33);
        room.look();
        assertEquals(1, read, "not at every look");
        for (now = at(TUESDAY, 7, 36); now.isBefore(at(TUESDAY, 11, 59)); now = now.plus(Duration.ofMinutes(1))) room.look();
        assertEquals(3, read);
        assertEquals(List.of(), told, "no notice for a report that is not there");
    }

    @Test void theAdvisorsAreAskedOnceAndOnlyWithinTheLimitOfTheDay() {
        automatic(DailySettings.Automatic.ADVISORS);
        now = at(TUESDAY, 7, 30);
        room.look();
        now = at(TUESDAY, 7, 31);
        room.look();
        assertEquals(1, asked);
        assertEquals(List.of(DailyKind.MORNING), written());

        model.limit(new BackgroundModel.Limits(false, 10));
        now = at(TUESDAY, 15, 0);
        for (int look = 0; look < 3; look++, now = now.plus(Duration.ofMinutes(10))) room.look();
        assertEquals(1, asked, "turned off for the whole program, so nobody is asked");
        DailyReport free = store.list(DailyReportStore.Query.newest(1)).getFirst();
        assertEquals(DailyKind.BEFORE_NEW_YORK, free.kind(), "the report is there all the same, written from data");
        assertFalse(free.author().asked());
        assertFalse(free.author().note().isEmpty(), "and says why");
        assertEquals(2, read, "asking again would change nothing");
    }

    /** A program that only runs on Sunday has the report of the week once, not at every look. */
    @Test void theWeekIsMadeUpForOnSundayOnce() {
        automatic(DailySettings.Automatic.DATA);
        now = at(SATURDAY.plusDays(1), 11, 0);
        for (int look = 0; look < 4; look++, now = now.plus(Duration.ofMinutes(20))) room.look();
        assertEquals(List.of(DailyKind.WEEK), written());
        assertEquals(1, told.size());
    }

    @Test void whoeverOpensThePageFindsTheReportOfNowFreeOfCharge() throws Exception {
        now = at(TUESDAY, 9, 0);
        room.prepare();
        await("the report", () -> written().equals(List.of(DailyKind.MORNING)));
        assertEquals(0, asked);
        room.prepare();
        settle();
        assertEquals(1, read, "it is there already");

        connected = false;
        now = at(TUESDAY, 16, 0);
        room.prepare();
        settle();
        assertEquals(1, read);
        // The report of the week still fits on Sunday when Saturday has written it.
        connected = true;
        now = at(SATURDAY, 10, 0);
        room.prepare();
        await("the week", () -> written().contains(DailyKind.WEEK));
        now = at(SATURDAY.plusDays(1), 12, 0);
        room.prepare();
        settle();
        assertEquals(2, read);
        assertEquals(List.of(), told, "nobody needs a notice about what they are looking at");
    }

    @Test void thoseWhoWantTheAdvisorsFindTheirReportAlsoWhenTheyComeFirst() throws Exception {
        automatic(DailySettings.Automatic.ADVISORS);
        now = at(TUESDAY, 7, 30);
        room.prepare();
        await("the report", () -> written().equals(List.of(DailyKind.MORNING)));
        assertEquals(1, asked);
        room.look();
        assertEquals(1, asked, "the clock finds it there");
        // Long after its time, or on a day on which none is due, a look at the page costs nothing.
        now = at(TUESDAY, 13, 0);
        room.prepare();
        settle();
        assertEquals(1, asked);
    }

    /** At six in the evening New York has just opened: the report on the day is not worth much before it has closed. */
    @Test void aReportFromBeforeItsTimeIsWrittenAgainOnceThatTimeHasCome() throws Exception {
        now = at(TUESDAY, 18, 0);
        assertTrue(room.prepare());
        await("the first one", () -> written().equals(List.of(DailyKind.EVENING)));
        now = at(TUESDAY, 22, 14);
        assertFalse(room.prepare(), "nothing has changed yet");
        now = at(TUESDAY, 22, 15);
        assertTrue(room.prepare());
        await("the one that knows the close", () -> written().equals(List.of(DailyKind.EVENING, DailyKind.EVENING)));
        settle();
        assertFalse(room.prepare());
        assertEquals(0, asked);

        // What the advisors wrote has cost something, so it is not thrown over by itself.
        now = at(TUESDAY.plusDays(1), 18, 0);
        onFx(() -> {
            room.write(DailyKind.EVENING, DailyReports.Words.ADVISORS);
            return null;
        });
        await("the advisors' one", () -> store.list(DailyReportStore.Query.newest(1)).getFirst().worded());
        settle();
        now = at(TUESDAY.plusDays(1), 22, 30);
        assertFalse(room.prepare());
        assertEquals(1, asked);
    }

    /** While both exchanges rest nothing comes by itself, and whoever looks finds one report for the whole day. */
    @Test void aHolidayHasOneReportForThoseWhoAsk() throws Exception {
        LocalDate newYear = LocalDate.of(2027, 1, 1);
        automatic(DailySettings.Automatic.ADVISORS);
        for (now = at(newYear, 0, 0); now.isBefore(at(newYear.plusDays(1), 0, 0)); now = now.plus(Duration.ofMinutes(10))) room.look();
        assertEquals(0, read);
        now = at(newYear, 9, 0);
        assertTrue(room.prepare());
        await("the report", () -> written().equals(List.of(DailyKind.MORNING)));
        settle();
        now = at(newYear, 20, 0);
        assertFalse(room.prepare(), "nothing has traded since");
        assertEquals(0, asked);
    }

    /** Everything that was sent to the JavaFX thread and from there to the newsroom's own thread has happened. */
    private void settle() throws Exception {
        onFx(() -> null);
        await("nothing is being written", () -> onFx(() -> room.workProperty().get()) == null);
    }

    private void automatic(DailySettings.Automatic chosen) {
        preferences.change(settings -> settings.withAutomatic(chosen));
    }

    /** The newest first. */
    private List<DailyKind> written() {
        return store.list(DailyReportStore.Query.newest(20)).stream().map(DailyReport::kind).toList();
    }

    private static Instant at(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute).atZone(DailyDesks.ZONE).toInstant();
    }

    @Override public DailyInputs read(DailyKind kind, Instant moment, Consumer<String> progress) {
        read++;
        if (broken) throw new IllegalStateException("made to fail");
        LocalDate day = moment.atZone(DailyDesks.ZONE).toLocalDate().minusDays(1);
        return new DailyInputs(kind, moment, DailyDesks.ZONE, List.of(new DailyInputs.Market("DE", "DAX", "", day, false, new BigDecimal("24318.2"), 0.34, -0.9, null, "Demo-Daten", moment)),
                List.of(), List.of(), null, null, List.of(), List.of(), List.of());
    }

    @Override public Offer offer(boolean thorough) {
        return new Offer("demo/schnell", new ModelPrice(2, 8), "");
    }

    @Override public Reply ask(Question question, BooleanSupplier cancelled) {
        asked++;
        return new Reply("## MARKTLAGE\nDer DAX gewann 0,3 %. [M1]", -1, -1, 0.004);
    }
}
