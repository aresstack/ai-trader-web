package com.aresstack.aitrader.domain.trading.plan;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.UnderlyingId;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A versioned trade plan: one underlying, one thesis line, all its versions oldest first.
 *
 * @param underlying           unique underlying; empty while the opening instrument could not be resolved
 * @param underlyingInstrument the instrument the plan was opened on
 * @param openedFrom           where the plan was opened: news, watchlist, detail, chart or finder
 */
public record TradePlan(PlanId id, Optional<UnderlyingId> underlying, InstrumentRef underlyingInstrument,
                        TradingMode mode, OpenedFrom openedFrom, List<PlanVersion> versions) {
    public enum OpenedFrom { NEWS, WATCHLIST, DETAIL, CHART, FINDER, IMPORT, OTHER }

    public TradePlan {
        Objects.requireNonNull(id, "id");
        underlying = underlying == null ? Optional.empty() : underlying;
        Objects.requireNonNull(underlyingInstrument, "underlyingInstrument");
        Objects.requireNonNull(mode, "mode");
        openedFrom = openedFrom == null ? OpenedFrom.OTHER : openedFrom;
        versions = List.copyOf(versions);
        if (versions.isEmpty()) throw new IllegalArgumentException("A plan needs at least one version.");
        for (int i = 0; i < versions.size(); i++) {
            if (versions.get(i).number() != i + 1) throw new IllegalArgumentException("Versions must be numbered 1, 2, 3, ….");
        }
    }

    public PlanVersion current() {
        return versions.get(versions.size() - 1);
    }

    public Optional<PlanVersion> version(int number) {
        return number >= 1 && number <= versions.size() ? Optional.of(versions.get(number - 1)) : Optional.empty();
    }

    /** The version that was in force at a moment; empty before the plan existed. Replays read plans through this. */
    public Optional<PlanVersion> versionAt(Instant at) {
        PlanVersion match = null;
        for (PlanVersion version : versions) {
            if (!version.createdAt().isAfter(at)) match = version;
        }
        return Optional.ofNullable(match);
    }

    /** The same plan with one more version appended. */
    public TradePlan with(PlanVersion next) {
        List<PlanVersion> all = new java.util.ArrayList<>(versions);
        all.add(next);
        return new TradePlan(id, underlying, underlyingInstrument, mode, openedFrom, all);
    }
}
