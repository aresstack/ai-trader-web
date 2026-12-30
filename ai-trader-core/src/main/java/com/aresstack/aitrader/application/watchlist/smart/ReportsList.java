package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.watchlist.WatchDates;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Which of the user's values report within a week, day by day, and below them those that have just reported, because the
 * price answers on the day after.
 */
public final class ReportsList extends SharedList {
    static final String REPORTED = "Schon gemeldet";
    private static final int DAYS_AHEAD = 7;
    /** Far enough back for figures of a Thursday evening before a long weekend. */
    private static final int DAYS_BACK = 4;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN);

    private record Report(WatchlistEntry entry, LocalDate day, MarketPhase phase) {
    }

    private final Watchlists lists;
    private final Holdings holdings;
    private final EntryFinder finder;
    private final WatchDates dates;
    private final Supplier<LocalDate> today;

    /**
     * @param holdings what lies in the depot; null when nobody knows it
     * @param dates    of its own, for it is asked about all values of the user and not only about those on screen
     */
    public ReportsList(Watchlists lists, Holdings holdings, EntryFinder finder, WatchDates dates, Supplier<LocalDate> today) {
        super("reports", "Zahlen diese Woche", "Deine Werte, die in den nächsten sieben Tagen Quartalszahlen melden, auch die aus dem Depot.");
        this.lists = lists;
        this.holdings = holdings;
        this.finder = finder;
        this.dates = dates;
        this.today = today;
    }

    /** Everything the user watches or holds, each security once. */
    private List<WatchlistEntry> values() {
        Map<String, WatchlistEntry> all = new LinkedHashMap<>();
        Stream<WatchlistEntry> held = holdings == null ? Stream.empty() : holdings.all().stream().map(Holdings.Held::security).map(finder::of).flatMap(Optional::stream);
        Stream.concat(Entries.own(lists.all()).stream(), held).forEach(entry -> all.putIfAbsent(Watched.key(entry), entry));
        return List.copyOf(all.values());
    }

    @Override public List<WatchlistEntry> entries() {
        LocalDate now = today.get();
        List<Report> ahead = new ArrayList<>(), reported = new ArrayList<>();
        for (WatchlistEntry entry : values()) {
            List<Report> reports = dates.of(entry).stream().filter(event -> event.kind() == EventKind.EARNINGS_RELEASE && event.timing().dated())
                    .map(event -> report(entry, event)).sorted(Comparator.comparing(Report::day)).toList();
            Optional<Report> next = reports.stream().filter(report -> !report.day().isBefore(now) && !report.day().isAfter(now.plusDays(DAYS_AHEAD))).findFirst();
            if (next.isPresent()) ahead.add(next.get());
            else reports.stream().filter(report -> report.day().isBefore(now) && !report.day().isBefore(now.minusDays(DAYS_BACK))).findFirst().ifPresent(reported::add);
        }
        Comparator<Report> inOneDay = Comparator.comparingInt((Report report) -> place(report.phase()))
                .thenComparing(report -> report.entry().instrumentName(), String.CASE_INSENSITIVE_ORDER);
        ahead.sort(Comparator.comparing(Report::day).thenComparing(inOneDay));
        reported.sort(Comparator.comparing(Report::day).reversed().thenComparing(inOneDay));
        return Entries.each(Stream.concat(ahead.stream().map(report -> report.entry().withGroup(name(report.day(), now))),
                reported.stream().map(report -> report.entry().withGroup(REPORTED))));
    }

    private static Report report(WatchlistEntry entry, CalendarEntry event) {
        return new Report(entry, event.timing().date(), event.timing().phase());
    }

    /** In the order of the day; a time nobody has stated stands in the middle. */
    private static int place(MarketPhase phase) {
        return phase == MarketPhase.BEFORE_OPEN ? 0 : phase == MarketPhase.AFTER_CLOSE ? 2 : 1;
    }

    private static String name(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, day);
        return days == 0 ? "Heute" : days == 1 ? "Morgen" : DAY.format(day);
    }

    @Override public String nothing() {
        List<WatchlistEntry> values = values();
        if (values.isEmpty()) return "Auf deinen eigenen Listen steht noch nichts.";
        return values.stream().allMatch(dates::asked) ? "In den nächsten sieben Tagen meldet keiner deiner Werte Zahlen." : "Die Termine deiner Werte werden nachgesehen …";
    }

    @Override public Order order() {
        return Order.GIVEN;
    }

    @Override public String brief() {
        return "Zahlen";
    }

    @Override public Set<WatchHint.Symbol> reasons(WatchlistEntry entry) {
        return Set.of(WatchHint.Symbol.DATE);
    }

    @Override public boolean brings() {
        return false;
    }

    private void ask() {
        if (holdings != null) finder.want(holdings.all().stream().map(Holdings.Held::security).toList());
        dates.follow(values());
        changed();
    }

    @Override List<Subscription> begin() {
        List<Subscription> work = new ArrayList<>(List.of(dates.onChange(this::changed), lists.observe(all -> ask()), finder.onChange(this::ask)));
        if (holdings != null) work.add(holdings.onChange(this::ask));
        // Nobody needs the dates of all values while the list is not on screen.
        work.add(() -> dates.follow(List.of()));
        ask();
        return work;
    }
}
