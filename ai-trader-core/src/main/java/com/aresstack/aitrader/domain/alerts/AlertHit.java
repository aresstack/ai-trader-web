package com.aresstack.aitrader.domain.alerts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * The last time an alarm went off.
 *
 * @param price    the price then, or null
 * @param headline what the notice says behind the name: "unter 200,00 €"
 * @param sentence the same as the end of a sentence that begins with the name
 * @param detail   one more line, may be empty
 * @param missed   it happened while nobody was watching and was found out later
 * @param seen     the user has confirmed it
 */
public record AlertHit(Instant time, BigDecimal price, String headline, String sentence, String detail, boolean missed, boolean seen) {
    private static final String FROM_THEN = "(heute|morgen|in \\d+ Tagen) ";

    public AlertHit {
        Objects.requireNonNull(time, "time");
        headline = headline == null ? "" : headline;
        sentence = sentence == null ? "" : sentence;
        detail = detail == null ? "" : detail;
    }

    /** @param now the moment of the look; it counts when the condition names no time of its own */
    public static AlertHit of(Finding.Hit hit, Instant now, boolean missed) {
        return new AlertHit(hit.time() == null ? now : hit.time(), hit.price(), hit.headline(), hit.sentence(), hit.detail(), missed, false);
    }

    /** The same told on another day: "heute" and "morgen" counted from the day it happened. */
    public AlertHit later() {
        return new AlertHit(time, price, headline.replaceFirst("^" + FROM_THEN, ""), sentence.replaceFirst("^: " + FROM_THEN, ": ")
                .replace("wird heute ", "wurde ").replace(" heute ", " "), detail, missed, seen);
    }

    public AlertHit confirmed() {
        return seen ? this : new AlertHit(time, price, headline, sentence, detail, missed, true);
    }
}
