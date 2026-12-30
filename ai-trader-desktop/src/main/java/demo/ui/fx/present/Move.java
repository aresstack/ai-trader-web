package demo.ui.fx.present;

import java.util.Map;
import java.util.concurrent.Callable;

/**
 * One thing a {@link Step} does with the windows while its sentence is said. Windows, settings, buttons and targets are
 * called as for {@link Stagehand}. A window meant by its kind is the one this tour opened, else the one the user sees in
 * front; it is opened when there is none.
 */
public sealed interface Move {
    /** @param instrument the security it shall show; empty for whatever the window shows by itself */
    record Open(String window, String instrument) implements Move {
        public Open {
            instrument = text(instrument);
        }
    }

    record Close(String window) implements Move {
    }

    record Set(String window, String setting, String value) implements Move {
    }

    record Press(String window, String button) implements Move {
    }

    /** @param table the table meant when there are several; empty for all */
    record Select(String window, String row, String table) implements Move {
        public Select {
            table = text(table);
        }
    }

    record Point(String window, String target, String table) implements Move {
        public Point {
            table = text(table);
        }
    }

    /** Calls one of the desk's tools, e.g. to draw into the chart. Done once, also when the user goes back. */
    record Tool(String name, Map<String, Object> arguments) implements Move {
        public Tool {
            arguments = arguments == null ? Map.of() : Map.copyOf(arguments);
        }
    }

    /**
     * Anything else, on the player's thread. Done once, also when the user goes back.
     *
     * @param what in words, for whoever reads why it failed
     */
    record Run(String what, Callable<?> does) implements Move {
    }

    static Move open(String window) {
        return new Open(window, "");
    }

    static Move open(String window, String instrument) {
        return new Open(window, instrument);
    }

    static Move close(String window) {
        return new Close(window);
    }

    static Move set(String window, String setting, String value) {
        return new Set(window, setting, value);
    }

    static Move press(String window, String button) {
        return new Press(window, button);
    }

    static Move select(String window, String row) {
        return new Select(window, row, "");
    }

    static Move select(String window, String row, String table) {
        return new Select(window, row, table);
    }

    static Move point(String window, String target) {
        return new Point(window, target, "");
    }

    static Move point(String window, String target, String table) {
        return new Point(window, target, table);
    }

    static Move tool(String name, Map<String, Object> arguments) {
        return new Tool(name, arguments);
    }

    static Move run(String what, Callable<?> does) {
        return new Run(what, does);
    }

    private static String text(String maybe) {
        return maybe == null ? "" : maybe.strip();
    }
}
