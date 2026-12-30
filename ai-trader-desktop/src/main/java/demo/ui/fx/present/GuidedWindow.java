package demo.ui.fx.present;

import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;

import java.util.Optional;

/**
 * A window beside those of the desk that an advisor explains and points into while the user alone enters something, e.g.
 * the settings. {@link Stagehand#guide} makes it known; from then on it can be read, opened, pointed into and closed under
 * its name like any other window, but nothing in it is set or pressed.
 *
 * <p>What the user typed in never comes out of here: a key, a login or a folder must not reach a language model.
 * Everything is called on the JavaFX thread; what is not there is said in an {@link IllegalArgumentException} in words for
 * the reader.</p>
 */
public interface GuidedWindow {
    /**
     * Something in the window.
     *
     * @param node what is framed
     * @param said what it is and what the program explains about it
     */
    record Spot(Node node, String said) {
    }

    /** What the tools call it, in small letters, e.g. "einstellungen". */
    String name();

    /** What the user calls it. */
    String title();

    /** Whether this text means the window. */
    default boolean called(String window) {
        return window != null && (window.strip().equalsIgnoreCase(name()) || window.strip().equalsIgnoreCase(title()));
    }

    /**
     * What can be found in it, whether or not it is open.
     *
     * @param containing only what has to do with these words, then with the explanations; empty for an overview
     */
    String read(String containing);

    /**
     * Throws when the window has no such thing, whether or not it is open, or when it can never stand on the value given.
     *
     * @param value null to ask for the thing alone
     */
    void check(String target, String value);

    /** What something in it stands on; empty where that is not told, and when there is no such thing. */
    Optional<String> value(String target);

    /**
     * Opens the window beside the desk, which stays usable; one that is open already comes to the front.
     *
     * @param target what is about to be framed; empty opens it where it was left
     * @param talk   where on the screen the user talks with the advisor, to be left free where there is room; null when
     *               that is not to be seen
     */
    void open(String target, Bounds talk);

    /** The thing in the open window, brought into sight. */
    Spot spot(String target);

    /** Its scene while it is open; null while it is not. */
    Scene scene();

    default boolean showing() {
        return scene() != null;
    }

    /** Closes the window, unless the user has begun to enter something: then it stays open. @return whether it is closed */
    boolean close();

    /** Something else is shown from now on: a window only opened to show something in it closes, unless the user took it up. */
    void leave();

    /** Whether something the user presses is the window's own, and not the card of a step that lies over it. */
    static boolean own(Event press) {
        for (Node at = press.getTarget() instanceof Node node ? node : null; at != null; at = at.getParent()) {
            if (AdvisorMark.is(at)) return false;
        }
        return true;
    }
}
