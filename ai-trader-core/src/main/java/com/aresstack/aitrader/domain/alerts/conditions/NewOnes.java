package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Picks out of what a source reported the things an alarm waits for and has not told yet. What happened before
 * the alarm was set is old; so is everything without a time that is there at the first look. A day tells as much as it
 * can: one after that of the alarm is news at any look, one from long before it at none, e.g. when a login makes a list
 * longer.
 *
 * @param found  oldest first
 * @param memory remembers them, so none is told twice
 * @param time   when the newest of them happened; of an earlier day of which no more is known its beginning, and null for now
 */
record NewOnes(List<Happening> found, AlertMemory memory, Instant time) {
    private static final String LOOKED = "looked";
    /** What is dated by the day comes in up to so many days later: over a weekend. */
    private static final int LATE = 3;
    /** Nobody calls it news after that, however long the program was off; so few are left that the memory holds them all. */
    private static final Duration NEWS = Duration.ofDays(31);

    static NewOnes of(Situation now, Predicate<Happening> wanted) {
        AlertMemory memory = now.memory();
        boolean first = memory.get(LOOKED).isEmpty();
        List<Happening> found = new ArrayList<>();
        List<String> handled = new ArrayList<>();
        for (Happening happening : now.happened()) {
            if (!wanted.test(happening) || happening.ids().stream().anyMatch(memory::handled) || past(happening, now)) continue;
            handled.add(happening.id());
            if (!first || !known(happening, now)) found.add(happening);
        }
        return new NewOnes(found, memory.handledNow(handled).with(LOOKED, "1"), found.isEmpty() ? null : time(found.getLast(), now));
    }

    private static Instant time(Happening newest, Situation now) {
        if (newest.time() != null) return newest.time();
        return newest.day().filter(day -> day.isBefore(day(now.time(), now))).map(day -> day.atStartOfDay(now.zone()).toInstant()).orElse(null);
    }

    /** It is no news at any look. */
    private static boolean past(Happening happening, Situation now) {
        Instant set = now.alert().created(), month = now.time().minus(NEWS), from = set.isAfter(month) ? set : month;
        if (happening.time() != null) return happening.time().isBefore(from);
        return happening.day().filter(day -> day.isBefore(day(from, now).minusDays(LATE))).isPresent();
    }

    /** Whether something that is there at the first look was there before the alarm, as far as anybody can tell. */
    private static boolean known(Happening happening, Situation now) {
        return happening.time() == null && happening.day().filter(day -> day.isAfter(day(now.alert().created(), now))).isEmpty();
    }

    private static LocalDate day(Instant time, Situation now) {
        return time.atZone(now.zone()).toLocalDate();
    }

    boolean none() {
        return found.isEmpty();
    }

    Happening newest() {
        return found.getLast();
    }

    /** " und 2 weitere", or nothing for a single one. */
    String more() {
        return found.size() < 2 ? "" : " (und " + (found.size() - 1) + " weitere)";
    }
}
