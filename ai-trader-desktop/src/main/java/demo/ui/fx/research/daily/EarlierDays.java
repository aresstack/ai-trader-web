package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.daily.DailyReportStore;
import com.aresstack.aitrader.application.daily.DailyReports;
import com.aresstack.aitrader.application.daily.DailySchedule;
import com.aresstack.aitrader.application.daily.DailySources;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Function;

/**
 * The reports of the days before in the demo mode, written once from its invented market as if the program had been running:
 * so the list has something to look through, and an evening has a morning to be compared with.
 */
final class EarlierDays {
    private static final int DAYS = 6;

    private EarlierDays() {
    }

    /**
     * Fills an empty archive with the reports of the last week up to now; does nothing when there is one already.
     *
     * @param sources what the invented market knew at a moment
     */
    static void write(Function<Clock, DailySources> sources, DailyReportStore archive, DailySchedule schedule, Instant now) {
        if (!archive.list(DailyReportStore.Query.newest(1)).isEmpty()) return;
        LocalDate today = now.atZone(schedule.zone()).toLocalDate();
        for (LocalDate day = today.minusDays(DAYS); !day.isAfter(today); day = day.plusDays(1)) {
            for (DailyKind kind : DailyKind.values()) {
                Instant at = schedule.at(kind, day, kind.usual());
                // The one that fits this moment is written before the user's eyes.
                boolean current = day.equals(today) && kind == DailyKind.at(today, now.atZone(schedule.zone()).toLocalTime());
                if (!schedule.belongsTo(kind, day) || at.isAfter(now) || current) continue;
                Clock then = Clock.fixed(at, schedule.zone());
                new DailyReports(then, schedule.zone(), sources.apply(then), Optional::empty, archive, HeadlinePlaces.bundled()).create(kind, DailyReports.Words.PROGRAM, step -> { });
            }
        }
    }
}
