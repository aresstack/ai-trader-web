package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;

/**
 * The alarm on a wish price: an ordinary one that is found again by its key, so there is never a second for the same
 * security, and a wish that moves takes it along.
 */
public final class WishAlarms {
    static final String KEY = "wish:";
    private static final String NOTE = "Dein Wunschkurs.";

    private final AlertDesk desk;
    private final Clock clock;

    public WishAlarms(AlertDesk desk, Clock clock) {
        this.desk = desk;
        this.clock = clock;
    }

    private Optional<Alert> waiting(String key) {
        return desk.find(KEY + key).filter(alert -> alert.armed(clock.instant()));
    }

    /** Whether an alarm waits for the wish price of this security; one that has gone off does so no longer. */
    boolean on(String key) {
        return waiting(key).isPresent();
    }

    /**
     * @param value where the wish is watched, on the venue the user sees it on
     * @throws IllegalArgumentException with a message for the user, when that venue has another currency than the wish
     */
    void set(WishPrice wish, Watched value) {
        String currency = value.entry().listing().currency();
        if (!wish.in(currency)) {
            throw new IllegalArgumentException("Der Wunschkurs steht in " + AlertText.unit(wish.currency()) + ", dieser Eintrag rechnet in " + AlertText.unit(currency) + ".");
        }
        BigDecimal before = value.price() == null ? null : value.price().previousClose().orElse(null);
        PriceCondition condition = new PriceCondition(wish.side(value.last().orElse(before)), wish.price(), false);
        AlertRequest request = AlertRequest.of(value.instrument(), value.entry().listing(), condition).note(NOTE).key(KEY + wish.key());
        // One that waits already goes along, so nobody is told of a new one.
        waiting(wish.key()).ifPresentOrElse(alert -> desk.change(alert.id(), request.note(alert.note()).until(alert.until()).repeating(alert.repeating())),
                () -> desk.add(request));
    }

    void lift(String key) {
        waiting(key).ifPresent(alert -> desk.remove(alert.id()));
    }

    Subscription onChange(Runnable changed) {
        return desk.onChange(changed);
    }

    /** Whether an alarm is the one on a wish price; the row says how far that is itself. */
    static boolean is(Alert alert) {
        return alert.key().startsWith(KEY);
    }
}
