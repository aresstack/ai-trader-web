package demo.ui.fx.theme;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.Theme;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.ListChangeListener;
import javafx.scene.Scene;
import javafx.stage.Window;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

/**
 * Single place that knows the active theme. It styles every scene the application opens, main
 * window, undocked panel windows, dialogs and alerts alike, switches them at runtime without
 * recreating any view, and remembers the user's choice.
 *
 * <p>Structure (geometry, spacing, components) always comes from {@code aitrader.css}; a theme
 * only contributes colours, gradients and effects.
 */
public final class ThemeManager {
    private static final String KEY = "theme";
    private static final ThemeManager INSTANCE = new ThemeManager();

    private final ReadOnlyObjectWrapper<Theme> theme = new ReadOnlyObjectWrapper<>(this, "theme");
    private final List<Consumer<Theme>> listeners = new CopyOnWriteArrayList<>();
    private final String structure = Theme.class.getResource("aitrader.css").toExternalForm();
    /** Structure of the trading system's panels, kept apart so that work does not collide in aitrader.css. */
    private final String trading = Theme.class.getResource("trading.css").toExternalForm();
    /** One stylesheet per research feature, so parallel work on them never meets in one file. */
    private final List<String> research = java.util.stream.Stream.of("screener", "sectors", "events", "news", "etf", "quotes", "insight", "daily",
                    "today", "alerts", "pullback", "ideas", "journal", "school", "lab", "briefing", "trader", "product", "watchlist", "finder",
                    "sources", "volatility")
            .map(name -> Theme.class.getResource("research-" + name + ".css").toExternalForm()).toList();
    private boolean watchingWindows;

    private List<String> stylesheets() {
        List<String> all = new java.util.ArrayList<>(List.of(theme().stylesheet(), structure, trading));
        all.addAll(research);
        return all;
    }

    private ThemeManager() {
        theme.set(stored());
    }

    public static ThemeManager get() {
        return INSTANCE;
    }

    public Theme theme() {
        return theme.get();
    }

    public ReadOnlyObjectProperty<Theme> themeProperty() {
        return theme.getReadOnlyProperty();
    }

    public boolean dark() {
        return theme().dark();
    }

    /** Observe theme switches, e.g. to repaint canvas-based components. */
    public Subscription onChange(Consumer<Theme> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Apply the active theme to one scene, typically before its window shows. */
    public void style(Scene scene) {
        if (scene == null) return;
        scene.getStylesheets().setAll(stylesheets());
        SceneBackdrop.follow(scene);
        watchWindows();
    }

    /** Switch every open window and notify listeners; the choice is not persisted. */
    public void preview(Theme next) {
        if (next == null) return;
        boolean changed = theme() != next;
        theme.set(next);
        restyleAll();
        if (changed || listeners.size() > 0) {
            for (Consumer<Theme> listener : listeners) listener.accept(next);
        }
    }

    /** Switch at runtime and remember the choice for the next start. */
    public void select(Theme next) {
        Preferences.userNodeForPackage(Theme.class).put(KEY, next.name());
        preview(next);
    }

    private void restyleAll() {
        for (Window window : List.copyOf(Window.getWindows())) {
            if (window.getScene() != null) {
                window.getScene().getStylesheets().setAll(stylesheets());
                SceneBackdrop.follow(window.getScene());
            }
        }
        watchWindows();
    }

    /** New windows (dialogs, undocked panels, popups) pick up the active theme as they appear. */
    private void watchWindows() {
        if (watchingWindows) return;
        watchingWindows = true;
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (Window added : change.getAddedSubList()) {
                    Scene scene = added.getScene();
                    if (scene != null && !scene.getStylesheets().contains(structure)) {
                        scene.getStylesheets().setAll(stylesheets());
                    }
                    SceneBackdrop.follow(scene);
                }
            }
        });
    }

    private static Theme stored() {
        try {
            return Theme.valueOf(Preferences.userNodeForPackage(Theme.class).get(KEY, Theme.METAL.name()));
        } catch (IllegalArgumentException unknown) {
            return Theme.METAL;
        }
    }
}
