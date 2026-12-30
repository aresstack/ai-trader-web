package demo.ui.fx.present;

import java.util.List;

/**
 * One step of a {@link Walkthrough}: a sentence or two, and what happens in the windows meanwhile.
 *
 * @param id    whatever its author calls it; only for them
 * @param say   what is said, in words for the ear; empty for a step that only does something
 * @param moves what is done, in this order
 * @param until what the next step waits for
 */
public record Step(String id, String say, List<Move> moves, Until until) {
    public Step {
        id = id == null ? "" : id;
        say = say == null ? "" : say.strip();
        moves = moves == null ? List.of() : List.copyOf(moves);
        until = until == null ? Until.said() : until;
    }

    public static Step of(String say, Move... moves) {
        return new Step("", say, List.of(moves), Until.said());
    }

    /** The same step, but the user does something before it goes on. */
    public Step until(Until what) {
        return new Step(id, say, moves, what);
    }
}
