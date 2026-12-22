package com.aresstack.aitrader.domain.trading;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * One value together with where it came from: time, source, delay and quality. Use it for every
 * price, volume, rate and cost that reaches a calculation, so chart, finder, risk display and
 * evaluation can show the same provenance.
 *
 * @param value  the value; {@code null} exactly when the quality is {@link DataQuality#UNAVAILABLE}
 * @param asOf   time the value refers to at the source; {@code null} when the source reports none
 * @param source short name of the source, e.g. "comdirect Web-ProTrader", "Informer", "Demo"
 * @param delay  known delay of the source; {@code null} when unknown
 * @param note   reason or remark, e.g. why the value is unavailable
 */
public record Sourced<T>(T value, Instant asOf, String source, DataQuality quality, Duration delay, String note) {
    public Sourced {
        Objects.requireNonNull(quality, "quality");
        source = source == null ? "" : source;
        note = note == null ? "" : note;
        if (quality == DataQuality.UNAVAILABLE && value != null) {
            throw new IllegalArgumentException("An unavailable value must not carry a value.");
        }
        if (quality != DataQuality.UNAVAILABLE && value == null) {
            throw new IllegalArgumentException("A value is required unless the quality is UNAVAILABLE.");
        }
    }

    public static <T> Sourced<T> of(T value, Instant asOf, String source, DataQuality quality) {
        return new Sourced<>(value, asOf, source, quality, null, "");
    }

    public static <T> Sourced<T> unavailable(String source, String reason) {
        return new Sourced<>(null, null, source, DataQuality.UNAVAILABLE, null, reason);
    }

    public boolean available() {
        return quality != DataQuality.UNAVAILABLE;
    }

    /** The value when one exists, whatever its quality. */
    public Optional<T> known() {
        return Optional.ofNullable(value);
    }

    /** The value only when it may confirm a signal or carry a new draft. */
    public Optional<T> fresh() {
        return quality.fresh() ? Optional.ofNullable(value) : Optional.empty();
    }

    /** The same provenance for a derived value; an unavailable value stays unavailable. */
    public <R> Sourced<R> map(Function<? super T, ? extends R> mapper) {
        return new Sourced<>(value == null ? null : mapper.apply(value), asOf, source, quality, delay, note);
    }

    public Sourced<T> withQuality(DataQuality other) {
        return new Sourced<>(other == DataQuality.UNAVAILABLE ? null : value, asOf, source, other, delay, note);
    }
}
