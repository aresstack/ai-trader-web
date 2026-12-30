package demo.ui.fx.present;

import java.util.function.BooleanSupplier;

/**
 * What a {@link Step} waits for after its sentence before the next step begins. Whatever it is, the user can always go
 * on, back or stop.
 */
public sealed interface Until {
    /** Nothing: the next step follows when the sentence was spoken, or when there was time to read it. */
    record Said() implements Until {
    }

    /** The user goes on when they are ready. */
    record Click() implements Until {
    }

    /** Whoever plays the tour goes on with {@link WalkthroughPlayer#next}, e.g. once a question is answered. */
    record Told() implements Until {
    }

    /** The user opened a window of this kind; it was not there before. */
    record Opened(String window) implements Until {
    }

    /** The user set a setting. @param value null for any change */
    record Stands(String window, String setting, String value) implements Until {
    }

    /** The user selected a row. @param words what stands in it; empty for any other row than before */
    record Selected(String window, String words) implements Until {
        public Selected {
            words = words == null ? "" : words.strip();
        }
    }

    /** The user pressed a button; any button may be meant, also one an advisor may not press. */
    record Pressed(String window, String button) implements Until {
    }

    /** Anything else. @param hint what the user has to do, in words @param met asked several times a second, on the player's thread */
    record When(String hint, BooleanSupplier met) implements Until {
    }

    static Until said() {
        return new Said();
    }

    static Until click() {
        return new Click();
    }

    static Until told() {
        return new Told();
    }

    static Until opened(String window) {
        return new Opened(window);
    }

    static Until stands(String window, String setting, String value) {
        return new Stands(window, setting, value);
    }

    static Until selected(String window, String words) {
        return new Selected(window, words);
    }

    static Until pressed(String window, String button) {
        return new Pressed(window, button);
    }

    static Until when(String hint, BooleanSupplier met) {
        return new When(hint, met);
    }

    /** Whether the user has to do something in the windows, not only to go on. */
    default boolean task() {
        return !(this instanceof Said || this instanceof Click || this instanceof Told);
    }
}
