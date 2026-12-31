package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Horizontal price lines the charts of a security show for other parts of the program: an alarm, an order,
 * the entry, stop and target of a plan, the barrier of a knock-out. A part that has such prices registers a
 * {@link Source}; the charts ask here and draw. So neither side knows the other.
 *
 * <p>Thread-safe. Sources are asked often and answer from memory.
 */
public final class PriceLines {
    /** {@code STRIKE} and {@code BREAK_EVEN} are those of a product on the security: the price from which its purchase pays. */
    public enum Kind { ALARM, ORDER, ENTRY, STOP, TARGET, KNOCK_OUT, STRIKE, BREAK_EVEN, IDEA }

    /**
     * @param id      names the line within its source
     * @param label   what stands at the line, short, e.g. "Alarm" or "Stopp 48,20"
     * @param movable whether the user may drag it to another price
     */
    public record Line(String id, Kind kind, BigDecimal price, String label, boolean movable) {
        public Line {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(price, "price");
            label = label == null ? "" : label;
        }
    }

    public interface Source {
        /**
         * The lines for this security.
         *
         * @param listing the venue the chart shows, or null
         */
        List<Line> lines(Instrument instrument, Listing listing);

        /**
         * The same in the window of another security: that of a warrant shows the chart of its share.
         *
         * @param window whose window it is; the security itself where a window shows its own prices
         */
        default List<Line> lines(Instrument instrument, Listing listing, Instrument window) {
            return lines(instrument, listing);
        }

        /** The user dragged a movable line and let it go at this price. */
        default void moved(Line line, Instrument instrument, Listing listing, BigDecimal price) {
        }
    }

    /** A line together with the part of the program it belongs to. */
    public record Shown(Source source, Line line) {
    }

    private final List<Source> sources = new CopyOnWriteArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public Subscription register(Source source) {
        sources.add(Objects.requireNonNull(source, "source"));
        changed();
        return () -> {
            sources.remove(source);
            changed();
        };
    }

    /** A source calls this when its lines are not what they were. */
    public void changed() {
        listeners.forEach(Runnable::run);
    }

    /** Called on any thread whenever lines may have changed, until closed. */
    public Subscription listen(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Every line for this security; a source that fails is left out. */
    public List<Shown> lines(Instrument instrument, Listing listing) {
        return lines(instrument, listing, instrument);
    }

    /**
     * Every line for this security in the window of another one, e.g. for a share in the window of a warrant on it.
     *
     * @param window whose window it is; null when nobody knows, then it counts as that of the security itself
     */
    public List<Shown> lines(Instrument instrument, Listing listing, Instrument window) {
        if (instrument == null) return List.of();
        List<Shown> all = new ArrayList<>();
        for (Source source : sources) {
            try {
                for (Line line : source.lines(instrument, listing, window == null ? instrument : window)) all.add(new Shown(source, line));
            } catch (RuntimeException failure) {
                System.getLogger(PriceLines.class.getName()).log(System.Logger.Level.WARNING, "Preislinien fehlen", failure);
            }
        }
        return all;
    }
}
