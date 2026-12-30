package demo.ui.fx.research.daily;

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
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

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
    }, Optional::empty, DailyReportStore.inMemory(), HeadlinePlaces.bundled());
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
        while (!lookups.isEmpty()) lookups.pollFirst().run();
        await("yesterday's report on its way", () -> lookups.size() >= 2);
        List<Runnable> slow = List.copyOf(lookups);
        lookups.clear();

        data.countDown();
        await("the report of now", () -> {
            for (Runnable next = lookups.pollFirst(); next != null; next = lookups.pollFirst()) next.run();
            return DailyKind.MORNING == shown();
        });
        await("its voice", () -> !voice.said.isEmpty() && voice.said.getFirst().complete());

        slow.forEach(Runnable::run);
        assertEquals(DailyKind.MORNING, shown());
        assertEquals(ReportReader.State.READING, onFx(() -> area.page().reader().state()));
        assertFalse(voice.said.getFirst().brokenOff);
        assertEquals(1, voice.said.size());
    }

    private DailyKind shown() throws Exception {
        return onFx(() -> Optional.ofNullable(area.page().shown()).map(ReportPage.Shown::report).map(DailyReport::kind).orElse(null));
    }
}
