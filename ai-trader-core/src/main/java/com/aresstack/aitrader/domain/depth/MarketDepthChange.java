package com.aresstack.aitrader.domain.depth;

import java.util.Objects;

/** One incremental change of an aggregated book line, addressed by {@link BookEntry#key()}. */
public sealed interface MarketDepthChange {
    /** Insert the line or replace the line with the same key. */
    record Upsert(BookEntry entry) implements MarketDepthChange {
        public Upsert {
            Objects.requireNonNull(entry, "entry");
        }
    }

    /** Delete every line with this key; unknown keys are ignored. */
    record Remove(BookEntry.Key key) implements MarketDepthChange {
        public Remove {
            Objects.requireNonNull(key, "key");
        }
    }

    /** Delete all lines of one side. */
    record Clear(BookSide side) implements MarketDepthChange {
        public Clear {
            Objects.requireNonNull(side, "side");
        }
    }
}
