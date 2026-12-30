package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What an alarm would do if it were set now, for whoever is about to set it.
 *
 * @param text what it would wait for: "unter 98,00 €"
 * @param mark the price it would go off at, or null when that is no one price or not known yet
 * @param way  how far that is: "noch 3,0 %"; empty when it cannot be said
 * @param hint what the user should know before they agree, one sentence; empty when there is nothing
 */
public record AlertPreview(String text, BigDecimal mark, String way, String hint) {
    /** @param spot the price of the request's own venue now, or null while it is not known */
    public static AlertPreview of(AlertRequest request, Spot spot, Instant now) {
        Alert alert = new Alert("", request.instrument(), request.listing(), request.condition(), request.note(), request.by(), request.key(),
                request.everyTime(), request.until(), true, false, now, spot == null ? null : spot.price(), AlertMemory.EMPTY, now, null);
        // The price of a warrant says nothing about the way of its underlying to the barrier.
        boolean own = Objects.equals(request.condition().follows(alert), request.listing());
        Moment moment = new Moment(now, VenueCalendars.BERLIN, alert, Optional.ofNullable(own ? spot : null), Map.of(), List.of());
        return new AlertPreview(alert.text(), request.condition().mark(moment).orElse(null),
                request.condition().distance(moment).map(Distance::text).orElse(""), hint(alert, own ? spot : null));
    }

    private static String hint(Alert alert, Spot spot) {
        if (alert.condition() instanceof PriceCondition price && spot != null && price.already(spot.price())) {
            return price.side() == PriceCondition.Side.BELOW ? "Der Kurs steht schon darunter. Es zählt, sobald er von oben wiederkommt."
                    : "Der Kurs steht schon darüber. Es zählt, sobald er von unten wiederkommt.";
        }
        String missing = alert.condition().missing(alert);
        return missing.isEmpty() ? "" : Character.toUpperCase(missing.charAt(0)) + missing.substring(1) + ".";
    }
}
