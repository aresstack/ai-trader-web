package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.domain.events.EventKind;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * On which day a company reports next, for hundreds of shares at once: the calendar is gone through once and the answer
 * kept until the calendar changes or a new day begins.
 */
final class ReportDates {
    private record Known(LocalDate today, Map<String, LocalDate> days) {
    }

    /** So far ahead a day that is not in the calendar is asked for. */
    private static final int DAYS_AHEAD = 100;

    private final Supplier<Optional<EventCalendar>> calendar;
    private final BiFunction<LocalDate, LocalDate, Map<String, LocalDate>> further;
    private final AtomicBoolean listening = new AtomicBoolean();
    private volatile Known known;

    /**
     * @param calendar looked up when it is needed, because it may be installed later
     * @param further  the first report of companies by ISIN between two days, for those the calendar says nothing about
     */
    ReportDates(Supplier<Optional<EventCalendar>> calendar, BiFunction<LocalDate, LocalDate, Map<String, LocalDate>> further) {
        this.calendar = calendar;
        this.further = further;
    }

    /** The next known day on or after today; null when nobody knows one. */
    LocalDate next(StockFacts stock, LocalDate today) {
        Known current = known;
        if (current == null || !current.today().equals(today)) {
            Map<String, LocalDate> days = new HashMap<>(further.apply(today, today.plusDays(DAYS_AHEAD)));
            days.putAll(read(today));
            current = new Known(today, days);
            known = current;
        }
        LocalDate day = current.days().get(stock.isin());
        return day != null || stock.symbol().isEmpty() ? day : current.days().get(stock.symbol());
    }

    private Map<String, LocalDate> read(LocalDate today) {
        EventCalendar found;
        try {
            found = calendar.get().orElse(null);
        } catch (RuntimeException unavailable) {
            found = null;
        }
        if (found == null) return Map.of();
        if (listening.compareAndSet(false, true)) found.onChange(changes -> known = null);
        List<CalendarEntry> entries;
        try {
            entries = found.all();
        } catch (RuntimeException unavailable) {
            return Map.of();
        }
        Map<String, LocalDate> days = new HashMap<>();
        for (CalendarEntry entry : entries) {
            if (entry.kind() != EventKind.EARNINGS_RELEASE || !entry.timing().dated() || entry.timing().date().isBefore(today)) continue;
            LocalDate day = entry.timing().date();
            // Only a symbol without an ISIN may stand for a share; the same letters mean another company elsewhere.
            String key = entry.subject().isin().isEmpty() ? entry.subject().symbol() : entry.subject().isin();
            if (!key.isEmpty()) days.merge(key, day, (one, other) -> one.isBefore(other) ? one : other);
        }
        return days;
    }
}
