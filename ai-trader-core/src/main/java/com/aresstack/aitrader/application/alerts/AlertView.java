package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Spot;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * An alarm with how it stands right now.
 *
 * @param waiting  why it cannot watch at the moment, for the user; empty while it can. For a whole list that is being
 *                 watched, which of its securities are not and why
 * @param spot     the price it follows, or null
 * @param mark     where that price has to go, or null when it waits for something else
 * @param distance how far it still is, or null
 * @param beyond   the price has passed the mark already and has to come back first
 * @param follows  the venue that price comes from, or null; for a knock-out product the underlying's
 * @param parts    how it stands for each security, the nearest first, when the alarm is for a whole list; else empty
 */
public record AlertView(Alert alert, State state, String waiting, Spot spot, BigDecimal mark, Distance distance, boolean beyond, Listing follows,
                        List<AlertView> parts) {
    /** What it waits for in its first moments, when it looks at candles. */
    static final String LOADING = "Kursverlauf wird geladen";

    public AlertView {
        parts = List.copyOf(parts);
    }

    public AlertView(Alert alert, State state, String waiting, Spot spot, BigDecimal mark, Distance distance, boolean beyond, Listing follows) {
        this(alert, state, waiting, spot, mark, distance, beyond, follows, List.of());
    }

    /** Its first look has yet to come: neither the price nor the candles have. For a whole list as long as that goes for one of them. */
    public boolean beginning() {
        return alert.on() && !alert.proposed() && (follows != null && spot == null || waiting.equals(LOADING) || parts.stream().anyMatch(AlertView::beginning));
    }

    public enum State {
        /** Has gone off, and the user has not confirmed it yet. */
        FRESH("ausgelöst"),
        /** An advisor or a part of the program proposes it. */
        PROPOSED("Vorschlag"),
        /** Is watched. */
        ARMED("scharf"),
        /** Would be watched, but has no prices at the moment. */
        WAITING("wartet"),
        /** Has gone off and is done with that. */
        DONE("erledigt"),
        OFF("aus"),
        EXPIRED("abgelaufen");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Fresh ones first, the newest on top; then proposals; then what is watched, the nearest first; the rest by age. */
    public static final Comparator<AlertView> NEAREST_FIRST = Comparator.comparingInt(AlertView::rank).thenComparingDouble(AlertView::way)
            .thenComparing(AlertView::since, Comparator.reverseOrder()).thenComparing(view -> view.alert().id());

    private int rank() {
        return switch (state) {
            case FRESH -> 0;
            case PROPOSED -> 1;
            case ARMED, WAITING -> 2;
            case DONE, OFF, EXPIRED -> 3;
        };
    }

    /** The same for all that are not being watched, so that only their age puts them in order. */
    private double way() {
        return rank() != 2 ? 0 : distance == null ? Double.MAX_VALUE : distance.percent();
    }

    private Instant since() {
        return state == State.FRESH || state == State.DONE ? alert.last().time() : alert.created();
    }
}
