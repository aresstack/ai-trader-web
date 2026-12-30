package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Picks out of what a source reported the things an alarm waits for and has not told yet. What happened before
 * the alarm was set is old; so is everything without a time that is there at the first look.
 *
 * @param found  oldest first
 * @param memory remembers them, so none is told twice
 */
record NewOnes(List<Happening> found, AlertMemory memory) {
    private static final String LOOKED = "looked";

    static NewOnes of(Situation now, Predicate<Happening> wanted) {
        AlertMemory memory = now.memory();
        boolean first = memory.get(LOOKED).isEmpty();
        List<Happening> found = new ArrayList<>();
        List<String> handled = new ArrayList<>();
        for (Happening happening : now.happened()) {
            if (!wanted.test(happening) || memory.handled(happening.id())) continue;
            handled.add(happening.id());
            boolean old = happening.time() == null ? first : happening.time().isBefore(now.alert().created());
            if (!old) found.add(happening);
        }
        return new NewOnes(found, memory.handledNow(handled).with(LOOKED, "1"));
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
