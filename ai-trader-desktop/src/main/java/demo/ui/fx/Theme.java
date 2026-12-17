package demo.ui.fx;

import javafx.scene.Scene;

import java.util.prefs.Preferences;

/** Colour and chrome tokens on top of the shared structure stylesheet. "Metall" is the default. */
public enum Theme {
    METAL("Metall", "theme-metal.css"),
    LIGHT("Hell", "theme-light.css"),
    DARK("Dunkel", "theme-dark.css");

    private static final String KEY = "theme";
    private static final java.util.List<java.util.function.Consumer<Theme>> listeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private final String label;
    private final String stylesheet;

    Theme(String label, String stylesheet) {
        this.label = label;
        this.stylesheet = stylesheet;
    }

    public String label() {
        return label;
    }

    public static Theme current() {
        try {
            return valueOf(Preferences.userNodeForPackage(Theme.class).get(KEY, METAL.name()));
        } catch (IllegalArgumentException unknown) {
            return METAL;
        }
    }

    /** Observe theme switches, e.g. to repaint canvas-based components. */
    public static com.aresstack.aitrader.application.port.Subscription onChange(java.util.function.Consumer<Theme> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Apply and remember as the user's choice. */
    public void select(Scene scene) {
        Preferences.userNodeForPackage(Theme.class).put(KEY, name());
        apply(scene);
    }

    /** Apply without touching user preferences (startup, tests). */
    public void apply(Scene scene) {
        String structure = Theme.class.getResource("aitrader.css").toExternalForm();
        scene.getStylesheets().setAll(Theme.class.getResource(stylesheet).toExternalForm(), structure);
        for (java.util.function.Consumer<Theme> listener : listeners) listener.accept(this);
    }

    public boolean dark() {
        return this == DARK;
    }
}
