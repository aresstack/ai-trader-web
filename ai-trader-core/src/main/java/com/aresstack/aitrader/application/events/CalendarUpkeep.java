package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventKind;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Keeps the calendar filled while the program runs, whether or not its window is open: an order can only warn of a
 * report somebody has read before. The coming weeks are looked at again and again; what a window shows beyond them
 * is read on demand, before everything else.
 *
 * <p>How often a page is really fetched is up to the sources, which know when their content can have changed. A
 * source that reads a few pages at a time says so, and the next round follows sooner. All reading is one after the
 * other, so two windows never ask the same source at once.
 */
public final class CalendarUpkeep implements AutoCloseable {
    /** Dates change rarely; results of a report appear within the hour. */
    static final Duration LOOK_AGAIN = Duration.ofMinutes(15);
    /** A source with more to read goes on after this pause. */
    static final Duration CONTINUE = Duration.ofSeconds(90);
    /** The span every reader can rely on. */
    public static final int DAYS_BACK = 7, DAYS_AHEAD = 35;
    /** Monthly figures are compared with their last release, so that one has to be known as well. */
    static final int RELEASES_BACK = 45;
    /** Somewhere in here is the next report of every company, for sources that look so far ahead. */
    static final int REPORTS_AHEAD = 120;

    /** Runs a task later; replaced in tests. */
    public interface Timer {
        void after(Duration delay, Runnable task);
    }

    private final EventCalendar calendar;
    private final Executor worker;
    private final Timer timer;
    private final List<EventQuery> wanted = new ArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private boolean started, running, closed;
    /** Counts the planned rounds: only the latest plan is carried out. */
    private long plan;
    private boolean usualDue;

    /** @param worker runs the reading, which can take minutes; may refuse once the program closes */
    public CalendarUpkeep(EventCalendar calendar, Executor worker, Timer timer) {
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.timer = Objects.requireNonNull(timer, "timer");
    }

    /** Looks at the coming weeks after this delay and from then on by itself. */
    public void start(Duration delay) {
        synchronized (this) {
            if (started || closed) return;
            started = true;
            usualDue = true;
        }
        if (delay.isZero()) go();
        else plan(delay);
    }

    /** Somebody looks at these days: they are read next. Returns at once; {@link #onChange} tells when it is through. */
    public void read(EventQuery query) {
        synchronized (this) {
            if (closed) return;
            // Whoever leafs through the weeks wants the last one first.
            wanted.remove(query);
            wanted.add(0, query);
            while (wanted.size() > 4) wanted.remove(wanted.size() - 1);
        }
        go();
    }

    /** Asks for everything once more, now. */
    public void readAgain() {
        synchronized (this) {
            usualDue = true;
        }
        go();
    }

    /** True while a source is being asked. */
    public synchronized boolean busy() {
        return running;
    }

    /** Called on any thread when reading starts and ends. */
    public AutoCloseable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void go() {
        synchronized (this) {
            if (running || closed || !calendar.hasSources()) return;
            running = true;
            plan++;
        }
        tell();
        try {
            worker.execute(this::round);
        } catch (RuntimeException rejected) {
            // The program is closing.
            synchronized (this) {
                running = false;
            }
        }
    }

    private void round() {
        boolean more = false;
        try {
            for (EventQuery query = next(); query != null; query = next()) more |= ask(query);
        } finally {
            synchronized (this) {
                running = false;
            }
            tell();
            // Something may have been asked for since the last look into the list.
            boolean waiting;
            synchronized (this) {
                waiting = !wanted.isEmpty();
            }
            if (waiting) go();
            else plan(more ? CONTINUE : LOOK_AGAIN);
        }
    }

    /** What to read next: what a window waits for, then the usual span; null when all is done. */
    private synchronized EventQuery next() {
        if (closed) return null;
        if (!wanted.isEmpty()) return wanted.remove(0);
        if (!usualDue) return null;
        usualDue = false;
        LocalDate today = LocalDate.now(calendar.clock());
        return EventQuery.between(today.minusDays(DAYS_BACK), today.plusDays(DAYS_AHEAD));
    }

    private boolean ask(EventQuery query) {
        LocalDate today = LocalDate.now(calendar.clock());
        if (query.from().equals(today.minusDays(DAYS_BACK)) && query.to().equals(today.plusDays(DAYS_AHEAD))) {
            // What not every source can answer goes first, so the state of the sources tells of the coming weeks.
            calendar.refresh(EventQuery.between(today.minusDays(RELEASES_BACK), today.minusDays(DAYS_BACK + 1)).ofKinds(Set.of(EventKind.ECONOMIC_RELEASE)));
            calendar.refresh(EventQuery.between(today.plusDays(DAYS_AHEAD + 1), today.plusDays(REPORTS_AHEAD)).ofKinds(Set.of(EventKind.EARNINGS_RELEASE)));
        }
        return calendar.refresh(query).stream().anyMatch(SourceState::more);
    }

    private void plan(Duration delay) {
        long number;
        synchronized (this) {
            if (closed || !started) return;
            number = ++plan;
        }
        timer.after(delay, () -> {
            synchronized (this) {
                if (closed || number != plan) return;
                usualDue = true;
            }
            go();
        });
    }

    private void tell() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
                // One failing window must not stop the reading.
            }
        }
    }

    @Override public synchronized void close() {
        closed = true;
        wanted.clear();
    }
}
