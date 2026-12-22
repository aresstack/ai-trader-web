package com.aresstack.aitrader.domain.trading.data;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The underlying a product resolves to. Only a unique resolution may be added up for a
 * concentration limit; an ambiguous one names its candidates and releases nothing automatically.
 */
public record UnderlyingLink(InstrumentRef product, Resolution resolution, Optional<UnderlyingId> underlying,
                             List<Candidate> candidates, String source) {
    public enum Resolution { UNIQUE, AMBIGUOUS, UNKNOWN }

    /** A possible underlying with the instrument that represents it. */
    public record Candidate(UnderlyingId id, InstrumentRef instrument) {
    }

    public UnderlyingLink {
        Objects.requireNonNull(product, "product");
        Objects.requireNonNull(resolution, "resolution");
        underlying = underlying == null ? Optional.empty() : underlying;
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
        source = source == null ? "" : source;
        if ((resolution == Resolution.UNIQUE) != underlying.isPresent()) {
            throw new IllegalArgumentException("Exactly a unique resolution carries an underlying.");
        }
    }

    public static UnderlyingLink unique(InstrumentRef product, UnderlyingId id, InstrumentRef underlying, String source) {
        return new UnderlyingLink(product, Resolution.UNIQUE, Optional.of(id), List.of(new Candidate(id, underlying)), source);
    }

    public static UnderlyingLink unknown(InstrumentRef product, String source) {
        return new UnderlyingLink(product, Resolution.UNKNOWN, Optional.empty(), List.of(), source);
    }
}
