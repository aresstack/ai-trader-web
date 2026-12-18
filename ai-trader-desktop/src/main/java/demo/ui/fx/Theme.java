package demo.ui.fx;

import javafx.scene.Scene;

/**
 * Colour tokens on top of the shared structure stylesheet. "Metallic" is the original visual
 * identity and the default; "Dark" is the modernised anthracite theme. Switching, persistence
 * and propagation to every window live in {@link demo.ui.fx.theme.ThemeManager}.
 */
public enum Theme {
    METAL("Metallic", "theme-metal.css", false),
    DARK("Dark", "theme-dark.css", true);

    private final String label;
    private final String stylesheet;
    private final boolean dark;

    Theme(String label, String stylesheet, boolean dark) {
        this.label = label;
        this.stylesheet = stylesheet;
        this.dark = dark;
    }

    public String label() {
        return label;
    }

    public String stylesheet() {
        return Theme.class.getResource(stylesheet).toExternalForm();
    }

    /** Canvas-based components (chart, clock) pick their palette from this flag. */
    public boolean dark() {
        return dark;
    }

    public static Theme current() {
        return demo.ui.fx.theme.ThemeManager.get().theme();
    }

    /** Make this the active theme for every window without remembering it (startup, tests). */
    public void apply(Scene scene) {
        // Switch first, then style: a scene whose window is not showing yet is not in the window list.
        demo.ui.fx.theme.ThemeManager.get().preview(this);
        demo.ui.fx.theme.ThemeManager.get().style(scene);
    }

    /** Make this the active theme and remember it as the user's choice. */
    public void select(Scene scene) {
        demo.ui.fx.theme.ThemeManager.get().select(this);
    }
}
