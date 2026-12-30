package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.Instrument;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What lies ahead for a security, asked by whatever is about to buy it: the order, the trade plan, a trade
 * idea, a search. For a derivative the dates of its underlying count, and the day the product itself ends.
 * Every method answers at once from what is known and never reads from the network; {@link #onChange} tells
 * when more is known.
 */
public interface UpcomingEvents {
    /** Dates of the security between two days in Germany, both included, nearest first. */
    List<UpcomingEvent> between(Instrument instrument, LocalDate from, LocalDate to);

    /** The next report of the company behind the security, today included. */
    Optional<UpcomingEvent> nextReport(Instrument instrument);

    /**
     * Whether the calendar would know a report of this company up to that day. When it does not, "no report
     * found" is no all-clear, and whoever warns should say so. Always true for an index, a fund or a product on
     * them: nobody reports there.
     */
    boolean reportsKnown(Instrument instrument, LocalDate to);

    /** Whether a company that publishes reports is behind the security; true as long as it is not known what moves it. */
    default boolean reports(Instrument instrument) {
        return true;
    }

    /** Whether what moves the security is still being looked up, so that an empty answer is not the last word yet. */
    default boolean searching(Instrument instrument) {
        return false;
    }

    /** Dates that move the whole market: rate decisions, inflation, labour market. */
    List<UpcomingEvent> market(LocalDate from, LocalDate to);

    /**
     * Reads in the background what the sentences for one security still lack, above all the usual move after its
     * reports. For a window that shows this security, not for lists of hundreds; {@link #onChange} follows.
     */
    default void prepare(Instrument instrument) {
    }

    /**
     * What the last reports of the company behind the security did to its price, as far as that has been read;
     * {@link #prepare} reads it. For a derivative these are the reports of its underlying.
     */
    default Optional<EarningsRecord> history(Instrument instrument) {
        return Optional.empty();
    }

    /** The same, read now unless it was read lately. Blocking, for a worker thread; empty only where there is no history at all. */
    default Optional<EarningsRecord> readHistory(Instrument instrument) {
        return history(instrument);
    }

    /** Called on any thread after something may have changed. */
    AutoCloseable onChange(Runnable listener);

    /**
     * Only what deserves a warning before buying: reports, the end of the product, a split or new shares. A product on an index, on gold
     * or a currency has no reports; there the central banks and economic figures up to the next weekday count.
     */
    default List<UpcomingEvent> warnings(Instrument instrument, LocalDate from, LocalDate to) {
        return between(instrument, from, to).stream().filter(UpcomingEvent::critical).toList();
    }

    static UpcomingEvents none() {
        return new UpcomingEvents() {
            @Override public List<UpcomingEvent> between(Instrument instrument, LocalDate from, LocalDate to) { return List.of(); }
            @Override public Optional<UpcomingEvent> nextReport(Instrument instrument) { return Optional.empty(); }
            @Override public boolean reportsKnown(Instrument instrument, LocalDate to) { return false; }
            @Override public List<UpcomingEvent> market(LocalDate from, LocalDate to) { return List.of(); }
            @Override public AutoCloseable onChange(Runnable listener) { return () -> { }; }
        };
    }
}
