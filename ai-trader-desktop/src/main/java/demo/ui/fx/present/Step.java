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

    /** The window it is about: the one the user has to do something in, else the last one something is done in; empty for none. */
    String window() {
        return switch (until) {
            case Until.Stands stands -> stands.window();
            case Until.Selected selected -> selected.window();
            case Until.Pressed pressed -> pressed.window();
            default -> moves.stream().map(Step::window).filter(window -> !window.isEmpty()).reduce("", (before, after) -> after);
        };
    }

    private static String window(Move move) {
        return switch (move) {
            case Move.Open open -> open.window();
            case Move.Set set -> set.window();
            case Move.Press press -> press.window();
            case Move.Select select -> select.window();
            case Move.Point point -> point.window();
            case Move.Close close -> "";
            case Move.Tool tool -> "";
            case Move.Run run -> "";
        };
    }

    /** The same step, but the user does something before it goes on. */
    public Step until(Until what) {
        return new Step(id, say, moves, what);
    }
}
