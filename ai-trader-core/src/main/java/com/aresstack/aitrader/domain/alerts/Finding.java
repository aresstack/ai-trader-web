package com.aresstack.aitrader.domain.alerts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

/**
 * What a condition found at one look.
 *
 * @param hit    set when it has just come true
 * @param memory what the alarm remembers from now on
 */
public record Finding(Optional<Hit> hit, AlertMemory memory) {
    /**
     * The condition has come true.
     *
     * @param price    the price at that moment, or null when it has nothing to do with a price
     * @param headline what the notice says behind the name of the security: "unter 200,00 €"
     * @param sentence the same as the end of a sentence that begins with the name: "ist unter 200,00 € gefallen"
     * @param detail   one more line, e.g. the headline of the news; may be empty
     * @param time     when it happened; null for now
     */
    public record Hit(BigDecimal price, String headline, String sentence, String detail, Instant time) {
        public Hit {
            headline = headline == null ? "" : headline;
            sentence = sentence == null ? "" : sentence;
            detail = detail == null ? "" : detail;
        }

        public Hit(BigDecimal price, String headline, String sentence, String detail) {
            this(price, headline, sentence, detail, null);
        }

        public Hit(BigDecimal price, String headline, String sentence) {
            this(price, headline, sentence, "");
        }

        public Hit at(Instant when) {
            return new Hit(price, headline, sentence, detail, when);
        }

        /** The same found at another price: the mark itself, when a candle went through it. */
        public Hit at(BigDecimal mark) {
            return new Hit(mark, headline, sentence, detail, time);
        }
    }

    public static Finding nothing(AlertMemory memory) {
        return new Finding(Optional.empty(), memory);
    }

    public static Finding hit(Hit hit, AlertMemory memory) {
        return new Finding(Optional.of(hit), memory);
    }
}
