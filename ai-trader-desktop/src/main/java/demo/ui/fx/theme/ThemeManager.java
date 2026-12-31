package demo.ui.fx.theme;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.Theme;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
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
 * only contributes colours, gradients and effects. How high rows are is chosen apart from it, see
 * {@link RowHeight}, and how large everything is drawn is the matter of {@link ProgramSize}.
 */
public final class ThemeManager {
    private static final String KEY = "theme";
    private static final String ROWS = "rows";
    private static final ThemeManager INSTANCE = new ThemeManager();

    private final ReadOnlyObjectWrapper<Theme> theme = new ReadOnlyObjectWrapper<>(this, "theme");
    private final ReadOnlyObjectWrapper<RowHeight> rows = new ReadOnlyObjectWrapper<>(this, "rows");
    private final List<Consumer<Theme>> listeners = new CopyOnWriteArrayList<>();
    private final String structure = Theme.class.getResource("aitrader.css").toExternalForm();
    /** Structure of the trading system's panels, kept apart so that work does not collide in aitrader.css. */
    private final String trading = Theme.class.getResource("trading.css").toExternalForm();
    /** One stylesheet per research feature, so parallel work on them never meets in one file. */
    private final List<String> research = java.util.stream.Stream.of("screener", "sectors", "events", "news", "etf", "quotes", "insight", "daily",
                    "today", "alerts", "pullback", "ideas", "journal", "school", "lab", "briefing", "company", "trader", "product", "watchlist", "finder",
                    "sources", "volatility", "evidence", "indexes")
            .map(name -> Theme.class.getResource("research-" + name + ".css").toExternalForm()).toList();
    private boolean watchingWindows;
    private final RuleIndex rules = new RuleIndex();

    private List<String> stylesheets() {
        List<String> all = new java.util.ArrayList<>(List.of(theme().stylesheet(), structure, trading));
        all.addAll(research);
        PriceMovement.get().stylesheet().ifPresent(all::add);
        return rows().after(all);
    }

    private ThemeManager() {
        theme.set(stored());
        rows.set(storedRows());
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
        rules.keep(stylesheets());
        scene.getStylesheets().setAll(stylesheets());
        SceneBackdrop.follow(scene);
        watchWindows();
    }

    /** Only the colours of the active theme, for the first moment of a start; {@link #style} brings the rest. */
    public void colour(Scene scene) {
        scene.getStylesheets().setAll(theme().stylesheet());
        SceneBackdrop.follow(scene);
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

    /** How high the rows of tables and lists are. */
    public RowHeight rows() {
        return rows.get();
    }

    /** The height of a row where code gives it instead of a style sheet; it follows the choice of the user. */
    public DoubleBinding row(double normal) {
        return row(normal, 0);
    }

    /** @param least what the content of the row needs; it never gets lower than that */
    public DoubleBinding row(double normal, double least) {
        return Bindings.createDoubleBinding(() -> Math.max(least, rows().of(normal)), rows);
    }

    /** Give the rows of every open window this height and remember it for the next start. */
    public void selectRows(RowHeight next) {
        Preferences.userNodeForPackage(Theme.class).put(ROWS, next.name());
        rows.set(next);
        restyleAll();
    }

    private void restyleAll() {
        rules.keep(stylesheets());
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

    private static RowHeight storedRows() {
        try {
            return RowHeight.valueOf(Preferences.userNodeForPackage(Theme.class).get(ROWS, RowHeight.NORMAL.name()));
        } catch (IllegalArgumentException unknown) {
            return RowHeight.NORMAL;
        }
    }
}
