package com.aresstack.aitrader.application.analysts;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.HouseRecord;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Which ratings are shown paler than the others, by the limits the user has set. It only marks them: the order of a
 * list never depends on it. One for the whole program, so every open window follows a change at once. Safe for several
 * threads.
 */
public final class RatingWeight {
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile RatingLimits limits;

    public RatingWeight(RatingLimits limits) {
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    public RatingLimits limits() {
        return limits;
    }

    public void change(RatingLimits next) {
        if (next.equals(limits)) return;
        limits = next;
        listeners.forEach(Runnable::run);
    }

    /** @param listener hears on the thread that changed the limits */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Why a rating says little, in words for the user; empty when nothing speaks against it. */
    public String doubt(AnalystRating rating, HouseRecord house, LocalDate today) {
        RatingLimits now = limits;
        List<String> reasons = new ArrayList<>();
        if (now.old(rating.date(), today)) reasons.add("Älter als " + (now.months() == 1 ? "einen Monat" : now.months() + " Monate"));
        if (now.few(house.forecasts())) {
            reasons.add(switch (house.forecasts()) {
                case 0 -> "Von diesem Haus ist noch keine Prognose gezählt";
                case 1 -> "Von diesem Haus ist erst eine Prognose gezählt";
                default -> "Von diesem Haus sind erst " + house.forecasts() + " Prognosen gezählt";
            });
        }
        return String.join("\n", reasons);
    }
}
