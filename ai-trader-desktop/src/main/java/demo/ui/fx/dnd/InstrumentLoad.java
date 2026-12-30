package demo.ui.fx.dnd;

import java.util.List;

/**
 * What is carried in one drag: a single security from anywhere, or rows of a watchlist, also several together.
 *
 * @param values what is carried, in the order in which it stands
 * @param from   the watchlist the rows stand on, so that they can get another place there; null for anything else
 * @param leaves whether they may leave that list for another one; a list that follows an index keeps its members
 */
public record InstrumentLoad(List<InstrumentTransfer> values, String from, boolean leaves) {
    public InstrumentLoad {
        values = List.copyOf(values);
        if (values.isEmpty()) throw new IllegalArgumentException("Nothing is carried.");
    }

    public static InstrumentLoad of(InstrumentTransfer value) {
        return new InstrumentLoad(List.of(value), null, false);
    }

    /** What the user reads while dragging. */
    String label() {
        return values.size() == 1 ? values.getFirst().label() : values.size() + " Werte";
    }
}
