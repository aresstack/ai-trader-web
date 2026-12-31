package com.aresstack.aitrader.domain.school;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * One thing an advisor does in the running program while explaining: open a window, set something in it, point
 * at a place. The names are the ones on screen, as an advisor reads them in the window; nothing here knows how a
 * window is built.
 *
 * <p>There is deliberately no way to press a button that trades: what a lesson can do ends at the order form, filled in
 * at most.</p>
 */
public sealed interface Act {
    /** The window the act belongs to, as the program identifies its kind, e.g. {@code warrants}; {@link #MAIN} for the main window. */
    String window();

    /** The main window itself: search field, menu, tabs. */
    String MAIN = "main";

    /** Which security a window shall show, never by name: lessons have to work for everyone and in the demo. */
    enum Example {
        SHARE("aktie"), US_SHARE("us-aktie"), INDEX("index");

        private final String word;

        Example(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }

        public static Optional<Example> of(String word) {
            for (Example example : values()) if (example.word.equals(normal(word))) return Optional.of(example);
            return Optional.empty();
        }
    }

    /** What of a security is typed into a search. */
    enum By {
        /** The first letters of its name. */
        NAME("name"), SYMBOL("symbol"), WKN("wkn"), ISIN("isin");

        private final String word;

        By(String word) {
            this.word = word;
        }

        public static Optional<By> of(String word) {
            for (By by : values()) if (by.word.equals(normal(word))) return Optional.of(by);
            return Optional.empty();
        }
    }

    /** What can be drawn into a chart. The program finds the place, because prices differ from day to day. */
    enum Figure {
        SUPPORT("unterstuetzung"), RESISTANCE("widerstand"), TREND_LINE("trendlinie"), LAST_PRICE("letzter-kurs"),
        LAST_CANDLE("letzte-kerze"), WIDEST_CANDLE("groesste-kerze"), MOST_VOLUME("hoechster-umsatz");

        private final String word;

        Figure(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }

        public static Optional<Figure> of(String word) {
            for (Figure figure : values()) if (figure.word.equals(normal(word))) return Optional.of(figure);
            return Optional.empty();
        }
    }

    /**
     * Opens a window or brings it to the front.
     *
     * @param example the security it shall show; null for the one the user works with
     */
    record Open(String window, Example example) implements Act {
        public Open {
            window = required(window, "window");
        }
    }

    record Close(String window) implements Act {
        public Close {
            window = required(window, "window");
        }
    }

    /**
     * Types something into the search at the top of the main window, letter by letter, so that its hits appear. They are
     * there for this step only.
     *
     * @param example the security looked for; null when it is something of the program itself
     * @param by      what of the security is typed
     * @param text    what is typed for something of the program itself, e.g. the name of a window; otherwise empty
     */
    record Search(Example example, By by, String text) implements Act {
        public Search {
            text = text == null ? "" : text.strip();
            Objects.requireNonNull(by, "by");
            if ((example == null) == text.isEmpty()) throw new IllegalArgumentException("search braucht entweder „instrument“ oder „text“");
        }

        @Override public String window() {
            return MAIN;
        }
    }

    /** Sets a setting of the window: a choice, a text, a switch ({@code an}/{@code aus}) or a tab. */
    record Put(String window, String setting, String value) implements Act {
        public Put {
            window = required(window, "window");
            setting = required(setting, "setting");
            value = Objects.requireNonNullElse(value, "");
        }
    }

    /**
     * Frames something in the window.
     *
     * @param target a setting, a button, a column, words of a row or a word in the window
     * @param table  the table meant when there are several, otherwise empty
     */
    record Point(String window, String target, String table) implements Act {
        public Point {
            window = required(window, "window");
            target = required(target, "target");
            table = Objects.requireNonNullElse(table, "");
        }
    }

    /**
     * Chooses a row, as a click on it does.
     *
     * @param row the row's number counted from 1, or words that stand in it
     */
    record Select(String window, String row, String table) implements Act {
        public Select {
            window = required(window, "window");
            row = required(row, "row");
            table = Objects.requireNonNullElse(table, "");
        }
    }

    /** Presses a button a window lets an advisor press, never one of the order form. */
    record Press(String window, String button) implements Act {
        public Press {
            window = required(window, "window");
            button = required(button, "button");
        }
    }

    /** @param text a short word beside the figure, or empty */
    record Draw(String window, Figure figure, String text) implements Act {
        public Draw {
            window = required(window, "window");
            Objects.requireNonNull(figure, "figure");
            text = Objects.requireNonNullElse(text, "");
        }
    }

    /** Shows or hides an indicator in a chart. */
    record Indicator(String window, String name, boolean show) implements Act {
        public Indicator {
            window = required(window, "window");
            name = required(name, "name");
        }
    }

    private static String normal(String word) {
        return word == null ? "" : word.strip().toLowerCase(Locale.ROOT);
    }

    private static String required(String text, String name) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException(name + " fehlt");
        return text.strip();
    }
}
