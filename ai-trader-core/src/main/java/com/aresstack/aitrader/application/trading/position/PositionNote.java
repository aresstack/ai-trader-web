package com.aresstack.aitrader.application.trading.position;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Objects;

/**
 * One thing to say about a position, with what the user would do about it.
 *
 * @param title  a few words
 * @param text   the rest in one or two sentences; may be empty
 * @param step   what helps
 * @param price  where the stop belongs, for {@link Step#STOP}, in the currency of the {@link PositionRange}; else {@code null}
 * @param pieces how many pieces {@link Step#SELL_PART} is about; else {@code null}
 */
public record PositionNote(Topic topic, Urgency urgency, String title, String text, Step step, BigDecimal price, BigDecimal pieces) {
    /** The most pressing first. */
    public enum Urgency {
        /** Something has to be done, or decided, now. */
        ACT,
        /** Worth a look today. */
        LOOK,
        /** Nothing to do. */
        CALM,
        /** Could be better, but nothing is lost without it. */
        HINT
    }

    /** What it is about; of the same urgency the first counts most. */
    public enum Topic {
        OVER, STOP, REFUTED, PLAN_EXIT, KNOCK_OUT, TARGET, TIME_UP, EXPIRY, EXIT, PARTIAL, REPORT, NEAR_STOP, DECAY, WARNING, NO_PRICE, RUNNING, NO_STOP, TRAIL
    }

    public enum Step {
        NONE(""), SELL("Verkaufen"), SELL_PART("Teil verkaufen"),
        /** Every piece waits in a sale already; it can only be sold otherwise after that order was changed. */
        ORDERS("Order ansehen"), SUCCESSOR("Nachfolger"), STOP("Stopp setzen"), PLAN("Handelsplan"), CHART("Chart"), EVENT("Termin");

        private final String label;

        Step(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static final Comparator<PositionNote> FIRST = Comparator.comparing(PositionNote::urgency).thenComparing(PositionNote::topic);

    public PositionNote {
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(urgency, "urgency");
        Objects.requireNonNull(step, "step");
        if (title == null || title.isBlank()) throw new IllegalArgumentException("A note needs its few words.");
        text = text == null ? "" : text.strip();
    }

    PositionNote(Topic topic, Urgency urgency, String title, String text, Step step) {
        this(topic, urgency, title, text, step, null, null);
    }

    /** What the button that helps is called; empty when nothing does. */
    public String action() {
        return topic == Topic.TRAIL ? "Stopp nachziehen" : step.label();
    }
}
