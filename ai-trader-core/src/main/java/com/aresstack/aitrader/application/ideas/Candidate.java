package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.TrackRecord;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What one source has to say about one security.
 *
 * @param role      whether it can carry an idea by itself
 * @param horizon   how long the idea would be held; meaningful for a lead only
 * @param levels    entry, stop and target the source derives from its own rule; {@code null} leaves them to the planner
 * @param lapses    when the idea would be void, in words; empty leaves it to the planner
 * @param record    the measured past of exactly this rule; {@code null} when not measured
 * @param condition what still has to happen, for {@link Role#WATCH} only
 */
public record Candidate(String source, IdeaSecurity security, IdeaDirection direction, Role role, Horizon horizon, PriceLevels levels,
                        String lapses, List<IdeaReason> reasons, List<IdeaReason> objections, List<IdeaDate> dates, TrackRecord record,
                        Condition condition) {
    public enum Role {
        /** Can carry an idea. */
        LEAD,
        /** Speaks for or against an idea another source found. */
        SUPPORT,
        /** Would be an idea if the price did one more thing. */
        WATCH
    }

    /**
     * @param above   rise above the mark, or fall below it
     * @param atClose whether the close of the day decides
     */
    public record Condition(boolean above, BigDecimal mark, boolean atClose) {
        public Condition {
            Objects.requireNonNull(mark, "mark");
        }
    }

    public Candidate {
        if (source == null || source.isBlank()) throw new IllegalArgumentException("A candidate names its source.");
        Objects.requireNonNull(security, "security");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(role, "role");
        horizon = horizon == null ? Horizon.WEEKS : horizon;
        lapses = lapses == null ? "" : lapses;
        reasons = List.copyOf(reasons);
        objections = List.copyOf(objections);
        dates = List.copyOf(dates);
        if (role != Role.SUPPORT && reasons.isEmpty()) throw new IllegalArgumentException("A candidate needs a reason.");
        if ((role == Role.WATCH) != (condition != null)) throw new IllegalArgumentException("Exactly a watched candidate has a condition.");
    }

    /** Points of its reasons together. */
    public int points() {
        return reasons.stream().mapToInt(IdeaReason::points).sum();
    }

    public static Builder lead(String source, IdeaSecurity security, IdeaDirection direction, Horizon horizon) {
        return new Builder(source, security, direction, Role.LEAD).horizon(horizon);
    }

    public static Builder support(String source, IdeaSecurity security, IdeaDirection direction) {
        return new Builder(source, security, direction, Role.SUPPORT);
    }

    public static Builder watch(String source, IdeaSecurity security, IdeaDirection direction, Horizon horizon, Condition condition) {
        Builder builder = new Builder(source, security, direction, Role.WATCH).horizon(horizon);
        builder.condition = condition;
        return builder;
    }

    public static final class Builder {
        private final String source;
        private final IdeaSecurity security;
        private final IdeaDirection direction;
        private final Role role;
        private final List<IdeaReason> reasons = new ArrayList<>();
        private final List<IdeaReason> objections = new ArrayList<>();
        private final List<IdeaDate> dates = new ArrayList<>();
        private Horizon horizon;
        private PriceLevels levels;
        private String lapses;
        private TrackRecord record;
        private Condition condition;

        private Builder(String source, IdeaSecurity security, IdeaDirection direction, Role role) {
            this.source = source;
            this.security = security;
            this.direction = direction;
            this.role = role;
        }

        public Builder horizon(Horizon value) {
            horizon = value;
            return this;
        }

        public Builder levels(PriceLevels value) {
            levels = value;
            return this;
        }

        public Builder lapses(String value) {
            lapses = value;
            return this;
        }

        public Builder because(IdeaReason reason) {
            reasons.add(reason);
            return this;
        }

        public Builder but(IdeaReason objection) {
            objections.add(objection);
            return this;
        }

        public Builder on(IdeaDate date) {
            dates.add(date);
            return this;
        }

        public Builder measured(TrackRecord value) {
            record = value;
            return this;
        }

        /** Whether nothing was said yet, neither for nor against. */
        public boolean empty() {
            return reasons.isEmpty() && objections.isEmpty();
        }

        public Candidate build() {
            return new Candidate(source, security, direction, role, horizon, levels, lapses, reasons, objections, dates, record, condition);
        }
    }
}
