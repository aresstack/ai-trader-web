package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.ModelPrice;
import com.aresstack.aitrader.application.background.PlainModel;
import com.aresstack.aitrader.application.daily.DailyInputs;
import com.aresstack.aitrader.application.daily.DailyPreferences;
import com.aresstack.aitrader.application.daily.DailyReportStore;
import com.aresstack.aitrader.application.daily.DailyReports;
import com.aresstack.aitrader.application.daily.DailySchedule;
import com.aresstack.aitrader.application.daily.ReportWish;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is on the page while several reports are on their way to it: the one that was asked for last, whichever takes longer. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DailyAreaTest {
    private static final LocalDate MONDAY = Samples.TUESDAY.minusDays(1);

    private volatile Instant now = MONDAY.atTime(22, 30).atZone(DailyDesks.ZONE).toInstant();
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
    /** Whoever collects the data of a report waits here. */
    private volatile CountDownLatch data = new CountDownLatch(0);
    private final DailyReports reports = new DailyReports(clock, DailyDesks.ZONE, (kind, moment, progress) -> {
        try {
            if (!data.await(20, TimeUnit.SECONDS)) throw new AssertionError("the test never let the data come");
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
        return new DailyInputs(kind, moment, DailyDesks.ZONE, List.of(new DailyInputs.Market("DE", "DAX", "", MONDAY, false, new BigDecimal("24318.2"), 0.34, -0.9, null, "Demo-Daten", moment)),
                List.of(), List.of(), null, null, List.of(), List.of(), List.of());
    }, this::model, DailyReportStore.inMemory(), HeadlinePlaces.bundled());
    /** What the service charges; null while it does not say. */
    private volatile ModelPrice charged = new ModelPrice(1, 5);
    private final BackgroundModel advisors = new BackgroundModel(new PlainModel() {
        @Override public Offer offer(boolean thorough) {
            if (charged == null) throw new IllegalStateException("the service does not answer");
            return new Offer("demo-modell", charged, "");
        }

        @Override public Reply ask(Question question, BooleanSupplier cancelled) {
            throw new AssertionError("nobody has asked for the advisors");
        }
    }, new BackgroundModel.Store() {
        @Override public BackgroundModel.State load() {
            return BackgroundModel.State.fresh();
        }

        @Override public void save(BackgroundModel.State state) {
        }
    }, BackgroundModel.Shelf.none(), BackgroundModel.Teller.silent(), clock);
    private final SilentVoice voice = new SilentVoice();
    private final Newsroom room = new Newsroom(reports, new DailyPreferences(DailyPreferences.Store.none()), new DailySchedule(DailyDesks.ZONE), new Notifications(), () -> true, () -> { }, clock);
    /** What the window has its archive looked up for; the test decides what is done when. */
    private final BlockingDeque<Runnable> lookups = new LinkedBlockingDeque<>();
    private DailyArea area;

    @BeforeAll static void startToolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of this JVM started it.
        }
    }

    @AfterEach void close() throws Exception {
        voice.said.forEach(SilentVoice.Said::over);
        onFx(() -> {
            area.close();
            return null;
        });
        room.close();
        advisors.close();
    }

    private Optional<BackgroundModel> model() {
        return Optional.of(advisors);
    }

    @Test void theAdvisorsCanBeAskedOnlyWhileTheirPriceStandsThere() throws Exception {
        onFx(() -> {
            area = new DailyArea(room, new DesktopContext(null, null, null, null, null, null, null, lookups::add), Set::of);
            return null;
        });
        MenuButton write = onFx(() -> (MenuButton) area.page().lookup("#daily-write"));
        await("a report", () -> {
            look();
            return shown() != null && onFx(() -> !write.isDisabled());
        });
        MenuItem ask = onFx(() -> write.getItems().getLast());
        assertTrue(onFx(ask::isDisable), "nobody has looked up the price yet");
        unfold(write);
        assertEquals("Von den Beratern, Preis wird ermittelt …", onFx(ask::getText));
        assertTrue(onFx(ask::isDisable), "a click now would be paid for at an unknown price");
        look();
        await("the price", () -> onFx(() -> ask.getText().matches("Von den Beratern, höchstens .+ US-Cent") && !ask.isDisable()));

        // The price may have changed since: it is asked for again, and the old one does not stand in for it.
        charged = null;
        unfold(write);
        assertTrue(onFx(ask::isDisable));
        look();
        await("that nobody knows it", () -> onFx(() -> ask.getText().equals("Von den Beratern") && MenuTips.of(ask).startsWith("Was das kostet, lässt sich gerade nicht feststellen.")));
        assertTrue(onFx(ask::isDisable));
    }

    /** Looks up what the window has asked for so far. What it asks for because of the answers is left for the next time. */
    private void look() {
        List<Runnable> waiting = new ArrayList<>();
        lookups.drainTo(waiting);
        waiting.forEach(Runnable::run);
    }

    private static void unfold(MenuButton menu) throws Exception {
        onFx(() -> {
            menu.show();
            menu.hide();
            return null;
        });
    }

    @Test void aSlowOlderReportNeitherTakesThePlaceOfTheNewOneNorItsVoice() throws Exception {
        reports.create(DailyKind.EVENING, DailyReports.Words.PROGRAM, step -> { });
        now = Samples.TUESDAY.atTime(8, 0).atZone(DailyDesks.ZONE).toInstant();
        data = new CountDownLatch(1);
        room.speakWith(() -> voice);
        onFx(() -> {
            area = new DailyArea(room, new DesktopContext(null, null, null, null, null, null, null, lookups::add), Set::of);
            area.show(ReportWish.LISTEN);
            return null;
        });
        // Yesterday's report is found and would be shown until the one of now is written, but its archive takes its time.
        look();
        onFx(() -> null);
        List<Runnable> slow = new ArrayList<>();
        lookups.drainTo(slow);
        assertTrue(slow.size() >= 2, "the list and yesterday's report are on their way");

        data.countDown();
        await("the report of now", () -> {
            look();
            return DailyKind.MORNING == shown();
        });
        await("its voice", () -> !voice.said.isEmpty() && voice.said.getFirst().complete());

        slow.forEach(Runnable::run);
        assertEquals(DailyKind.MORNING, shown());
        assertEquals(ReportReader.State.READING, onFx(() -> area.page().reader().state()));
        assertFalse(voice.said.getFirst().brokenOff);
        assertEquals(1, voice.said.size());
    }

    @Test void whoBeginsToListenWhileANewReportIsOnItsWayIsNotInterrupted() throws Exception {
        reports.create(DailyKind.EVENING, DailyReports.Words.PROGRAM, step -> { });
        room.speakWith(() -> voice);
        onFx(() -> {
            area = new DailyArea(room, new DesktopContext(null, null, null, null, null, null, null, lookups::add), Set::of);
            return null;
        });
        await("yesterday's report", () -> {
            look();
            return DailyKind.EVENING == shown() && lookups.isEmpty();
        });

        // The new one has come while nobody listened, but the window has not looked it up yet.
        now = Samples.TUESDAY.atTime(8, 0).atZone(DailyDesks.ZONE).toInstant();
        reports.create(DailyKind.MORNING, DailyReports.Words.PROGRAM, step -> { });
        await("its arrival", () -> lookups.size() >= 2);
        onFx(() -> {
            area.page().playOrPause();
            return null;
        });
        await("the voice", () -> !voice.said.isEmpty() && voice.said.getFirst().complete());
        await("everything looked up", () -> {
            look();
            onFx(() -> null);
            return lookups.isEmpty();
        });
        assertEquals(DailyKind.EVENING, shown());
        assertEquals(ReportReader.State.READING, onFx(() -> area.page().reader().state()));
        assertFalse(voice.said.getFirst().brokenOff);
    }

    private DailyKind shown() throws Exception {
        return onFx(() -> Optional.ofNullable(area.page().shown()).map(ReportPage.Shown::report).map(DailyReport::kind).orElse(null));
    }
}
