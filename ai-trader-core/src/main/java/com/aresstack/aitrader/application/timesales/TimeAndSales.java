package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Follow the single trades of one listing within a time window. */
public final class TimeAndSales {
    /** Trading days further back for a security in which nothing has happened: the day before, two more, and four more. */
    private static final int[] FURTHER = {1, 2, 4};

    private final TickHistoryPort ticks;
    private final Clock clock;

    public TimeAndSales(TickHistoryPort ticks) {
        this(ticks, Clock.systemDefaultZone());
    }

    public TimeAndSales(TickHistoryPort ticks, Clock clock) {
        this.ticks = Objects.requireNonNull(ticks, "ticks");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Subscribe from the start of the window until now; close the subscription to stop updates. */
    public Subscription follow(Listing listing, TimeAndSalesWindow window,
                               Consumer<TickHistorySnapshot> onSnapshot, Consumer<Throwable> onError) {
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(window, "window");
        TickHistoryRequest request = TickHistoryRequest.of(window, ZonedDateTime.now(clock));
        return ticks.subscribe(listing, request, onSnapshot, onError);
    }

    /**
     * The same for a list on the screen, which should never be empty without need: "today" is the last trading day until the
     * venue opens, and where nobody has traded yet, the last trades before are found. See {@link TradeFeed}.
     *
     * @param worker asks the provider again where one question is not enough
     */
    public TradeFeed follow(Instrument instrument, Listing listing, TimeAndSalesWindow window, Executor worker,
                            Consumer<TickHistorySnapshot> onSnapshot, Consumer<Throwable> onError) {
        return follow(instrument, listing, window, null, worker, onSnapshot, onError);
    }

    /**
     * The same for whoever wants a single answer: with the time of the last trade already the first list reaches up to now.
     *
     * @param lastTrade when the last trade was by the quote of the venue, or null
     */
    public TradeFeed follow(Instrument instrument, Listing listing, TimeAndSalesWindow window, Instant lastTrade, Executor worker,
                            Consumer<TickHistorySnapshot> onSnapshot, Consumer<Throwable> onError) {
        Objects.requireNonNull(listing, "listing");
        return new TradeFeed(ticks, listing, starts(instrument, listing, window), TickHistoryRequest.DEFAULT_LIMIT, lastTrade, worker, onSnapshot, onError);
    }

    /** When the time the user has chosen begins at this venue; for "today" that is the last trading day until the venue opens. */
    public Instant start(Instrument instrument, Listing listing, TimeAndSalesWindow window) {
        return starts(instrument, listing, window).getFirst();
    }

    /** The trading day with which that time begins, on the calendar of the venue. */
    public LocalDate day(Instrument instrument, Listing listing, TimeAndSalesWindow window) {
        return VenueHours.of(instrument, listing).dateOf(start(instrument, listing, window));
    }

    /** From when on the trades of a window count, and from when on instead while there are none. */
    List<Instant> starts(Instrument instrument, Listing listing, TimeAndSalesWindow window) {
        Instant now = clock.instant();
        VenueHours hours = VenueHours.of(instrument, listing);
        LocalDate day = hours.dayAt(now);
        if (window.minutes()) {
            // After the close the last minutes are those before it.
            Instant end = hours.known() && !hours.running(now) ? hours.endOf(day) : now;
            return List.of(window.start((end.isBefore(now) ? end : now).atZone(clock.getZone())));
        }
        if (window == TimeAndSalesWindow.SINCE_YESTERDAY) day = hours.before(day);
        List<Instant> starts = new ArrayList<>(List.of(hours.startOf(day)));
        for (int step : FURTHER) {
            for (int k = 0; k < step; k++) day = hours.before(day);
            starts.add(hours.startOf(day));
        }
        return starts;
    }
}
