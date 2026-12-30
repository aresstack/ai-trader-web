package demo.ui.fx.theme;

import demo.ui.fx.Theme;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.paint.Color;

import java.util.Optional;
import java.util.prefs.Preferences;

/**
 * How prices that move look in the whole program: in which colours, and whether a price lights up for a moment when it comes.
 * Both are one choice for all windows, made on the page "Darstellung" and remembered.
 *
 * <p>Style sheets say {@code -at-up} and {@code -at-down} and need nothing of their own. Whoever paints a rising price in a
 * colour of his own asks {@link #rising}, and repaints when the theme changes ({@link ThemeManager#onChange}). A price that lights
 * up is a {@link demo.ui.fx.ui.PriceGlow}.
 */
public final class PriceMovement {
    /** Falling is red either way. Red and blue can be told apart by everybody, red and green cannot. */
    public enum Colours {
        RED_AND_GREEN("Rot und Grün"), RED_AND_BLUE("Rot und Blau");

        private final String label;

        Colours(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** When a price lights up. */
    public enum Glow {
        EVERY_PRICE("Bei jedem Kurs"), CHANGES("Nur bei Änderung"), NEVER("Nie");

        private final String label;

        Glow(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** @param direction of the new price against the one before: above zero for higher, below for lower, zero for the same price once more */
        public boolean lights(int direction) {
            return this == EVERY_PRICE || this == CHANGES && direction != 0;
        }
    }

    private static final String COLOURS = "price-colours", GLOW = "price-glow";
    private static final Color BLUE = Color.web("#1259b5"), BLUE_ON_DARK = Color.web("#6ea8fe");
    private static final PriceMovement INSTANCE = new PriceMovement();

    private final ReadOnlyObjectWrapper<Colours> colours = new ReadOnlyObjectWrapper<>(this, "colours", stored(COLOURS, Colours.RED_AND_GREEN));
    private final ReadOnlyObjectWrapper<Glow> glow = new ReadOnlyObjectWrapper<>(this, "glow", stored(GLOW, Glow.CHANGES));

    private PriceMovement() {
    }

    public static PriceMovement get() {
        return INSTANCE;
    }

    public Colours colours() {
        return colours.get();
    }

    public ReadOnlyObjectProperty<Colours> coloursProperty() {
        return colours.getReadOnlyProperty();
    }

    public Glow glow() {
        return glow.get();
    }

    public ReadOnlyObjectProperty<Glow> glowProperty() {
        return glow.getReadOnlyProperty();
    }

    /** Every open window changes at once, painted pictures too. */
    public void select(Colours next) {
        if (next == null || next == colours()) return;
        colours.set(next);
        preferences().put(COLOURS, next.name());
        ThemeManager.get().preview(ThemeManager.get().theme());
    }

    public void select(Glow next) {
        if (next == null) return;
        glow.set(next);
        preferences().put(GLOW, next.name());
    }

    /**
     * The colour of a rising price in a painted picture.
     *
     * @param usual the one the painter uses for it by himself, a green
     * @param dark  whether the picture has a dark ground
     */
    public Color rising(Color usual, boolean dark) {
        return colours() == Colours.RED_AND_GREEN ? usual : dark ? BLUE_ON_DARK : BLUE;
    }

    /** Goes behind all other style sheets where something is to be another colour. */
    Optional<String> stylesheet() {
        return colours() == Colours.RED_AND_GREEN ? Optional.empty() : Optional.of(Theme.class.getResource("price-blue.css").toExternalForm());
    }

    private static Preferences preferences() {
        return Preferences.userNodeForPackage(Theme.class);
    }

    private static <T extends Enum<T>> T stored(String key, T otherwise) {
        String name = preferences().get(key, otherwise.name());
        for (T value : otherwise.getDeclaringClass().getEnumConstants()) if (value.name().equals(name)) return value;
        return otherwise;
    }
}
