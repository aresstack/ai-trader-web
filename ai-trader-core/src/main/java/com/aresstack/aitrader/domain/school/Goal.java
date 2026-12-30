package com.aresstack.aitrader.domain.school;

import java.util.Objects;
import java.util.Optional;

/**
 * What the user shall have done at the end of a task, so that the program notices it by itself. Everything here is
 * a state that can be looked at; how the user got there does not matter.
 */
public sealed interface Goal {

    /** The window is on screen. */
    record Opened(String window) implements Goal {
        public Opened {
            window = required(window, "window");
        }
    }

    /** @param value what the setting shall say; empty when any change by the user counts */
    record Setting(String window, String setting, String value) implements Goal {
        public Setting {
            window = required(window, "window");
            setting = required(setting, "setting");
            value = Objects.requireNonNullElse(value, "").strip();
        }

        public boolean anyChange() {
            return value.isEmpty();
        }
    }

    /** @param row the row's number or words in it; empty when any row counts */
    record Selected(String window, String row, String table) implements Goal {
        public Selected {
            window = required(window, "window");
            row = Objects.requireNonNullElse(row, "").strip();
            table = Objects.requireNonNullElse(table, "").strip();
        }
    }

    /** The indicator is to be seen in a chart. */
    record IndicatorShown(String name) implements Goal {
        public IndicatorShown {
            name = required(name, "name");
        }
    }

    /** @param tool the drawing tool the user shall have used; empty when any drawing counts */
    record Drawn(String tool) implements Goal {
        public Drawn {
            tool = Objects.requireNonNullElse(tool, "").strip();
        }
    }

    /** A security has come onto a watchlist. */
    record Watched() implements Goal {
    }

    /** The user has set an alarm. */
    record AlarmSet() implements Goal {
    }

    /** An order lies in the practice account; {@code null} for a side or type means any. */
    record PracticeOrder(Side side, Type type) implements Goal {
        public enum Side {
            BUY("kauf"), SELL("verkauf");

            private final String word;

            Side(String word) {
                this.word = word;
            }

            public String word() {
                return word;
            }

            public static Optional<Side> of(String word) {
                for (Side side : values()) if (side.word.equalsIgnoreCase(word == null ? "" : word.strip())) return Optional.of(side);
                return Optional.empty();
            }
        }

        public enum Type {
            MARKET("market"), LIMIT("limit"), STOP("stop"), STOP_LIMIT("stop-limit"), TRAILING("trailing");

            private final String word;

            Type(String word) {
                this.word = word;
            }

            public String word() {
                return word;
            }

            public static Optional<Type> of(String word) {
                for (Type type : values()) if (type.word.equalsIgnoreCase(word == null ? "" : word.strip())) return Optional.of(type);
                return Optional.empty();
            }
        }
    }

    private static String required(String text, String name) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException(name + " fehlt");
        return text.strip();
    }
}
