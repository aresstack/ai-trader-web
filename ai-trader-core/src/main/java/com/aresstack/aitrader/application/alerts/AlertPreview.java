package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Spot;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What an alarm would do that is just being entered.
 *
 * @param text what it would wait for: "unter 98,00 €"
 * @param mark the price it would go off at, or null when that is no one price or not known yet
 * @param way  how far that is: "noch 3,0 %"; empty when it cannot be said
 * @param hint what the user should know before they agree, one sentence; empty when there is nothing
 * @param already what it waits for is the case already, so it would go off only after it has been otherwise
 */
public record AlertPreview(String text, BigDecimal mark, String way, String hint, boolean already) {
    /** @param spot the price of the request's own venue now, or null while it is not known */
    public static AlertPreview of(AlertRequest request, Spot spot, Instant now) {
        return of(request, spot, now, Map.of(), request.condition().needs().stream().anyMatch(AlertNeed.Bars.class::isInstance));
    }

    /**
     * @param bars   the candles the condition looks at, as far as they are there
     * @param coming whether some of them are still on their way, so that nothing is missing yet
     */
    static AlertPreview of(AlertRequest request, Spot spot, Instant now, Map<AggregationPeriod, Bars> bars, boolean coming) {
        Alert alert = new Alert("", request.instrument(), request.listing(), request.condition(), request.note(), request.by(), request.key(),
                request.everyTime(), request.until(), true, false, now, spot == null ? null : spot.price(), AlertMemory.EMPTY, now, null);
        // The price of a warrant says nothing about the way of its underlying to the barrier.
        boolean own = Objects.equals(request.condition().follows(alert), request.listing());
        Moment moment = new Moment(now, VenueCalendars.BERLIN, alert, Optional.ofNullable(own ? spot : null), own ? bars : Map.of(), List.of());
        String already = request.condition().already(moment);
        String missing = coming ? request.condition().missing(alert) : request.condition().missing(moment);
        return new AlertPreview(alert.text(), request.condition().mark(moment).orElse(null),
                request.condition().distance(moment).map(Distance::text).orElse(""),
                !already.isEmpty() ? already : !missing.isEmpty() ? Character.toUpperCase(missing.charAt(0)) + missing.substring(1) + "."
                        : coming ? "Kursverlauf wird geladen …" : "", !already.isEmpty());
    }
}
