package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.function.Consumer;

/** Follow the single trades of one listing within a time window. */
public final class TimeAndSales {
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
}
