package demo.ui.fx.shell;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.prefs.Preferences;

/**
 * How wide the user wants the search field of the title bar: at rest, and while it is in use. Both are dragged
 * at the field's left edge and hold from one start of the application to the next. With growing switched off
 * the field keeps its resting width all the time. A window too narrow for the chosen width shows less of it
 * without changing the choice.
 */
public final class SearchFieldWidth {
    public static final double DEFAULT_RESTING = 180;
    public static final double DEFAULT_GROWN = 420;
    /** Below this a WKN no longer fits beside the magnifier. */
    public static final double LEAST = 90;
    private static final String GROWS = "search.grows";
    private static final String RESTING = "search.width.resting";
    private static final String GROWN = "search.width.grown";
    private static final SearchFieldWidth INSTANCE = new SearchFieldWidth(Preferences.userNodeForPackage(SearchFieldWidth.class));

    private final Preferences store;
    private final List<WeakReference<Runnable>> listeners = new CopyOnWriteArrayList<>();
    private boolean grows = true;
    private double resting = DEFAULT_RESTING;
    private double grown = DEFAULT_GROWN;

    /** @param store where the choice is remembered */
    public SearchFieldWidth(Preferences store) {
        this.store = store;
        try {
            grows = store.getBoolean(GROWS, true);
            resting = usable(store.getDouble(RESTING, DEFAULT_RESTING), DEFAULT_RESTING);
            grown = usable(store.getDouble(GROWN, DEFAULT_GROWN), DEFAULT_GROWN);
        } catch (RuntimeException e) {
            // Without a preferences store the application starts with the defaults.
        }
    }

    /** The application's setting. */
    public static SearchFieldWidth get() {
        return INSTANCE;
    }

    /** Whether the field grows while it is in use; otherwise it has one fixed width. */
    public boolean grows() {
        return grows;
    }

    /** Switches the growing on or off and remembers it; holds at once. */
    public void setGrows(boolean grows) {
        if (this.grows == grows) return;
        this.grows = grows;
        remember();
        changed();
    }

    /** The width while the field is not in use, and the only one with growing switched off. */
    public double resting() {
        return resting;
    }

    /** Takes a width while the user is still dragging; {@link #remember} keeps it for the next start. */
    public void setResting(double width) {
        if (!(width >= LEAST) || width == resting) return;
        resting = width;
        changed();
    }

    /** The width the field grows to while it is in use. */
    public double grown() {
        return grown;
    }

    /** Takes a width while the user is still dragging; {@link #remember} keeps it for the next start. */
    public void setGrown(double width) {
        if (!(width >= LEAST) || width == grown) return;
        grown = width;
        changed();
    }

    /** Keeps the choice as it stands for the next start of the application. */
    public void remember() {
        try {
            store.putBoolean(GROWS, grows);
            store.putDouble(RESTING, resting);
            store.putDouble(GROWN, grown);
        } catch (RuntimeException e) {
            // The choice then holds until the application closes.
        }
    }

    /**
     * Tells the listener every time the choice changes, on the thread that changed it. Whoever listens keeps the listener:
     * the choice outlives every window and would otherwise keep a closed one, and all it shows, in memory.
     */
    public void onChange(Runnable listener) {
        listeners.add(new WeakReference<>(listener));
    }

    private void changed() {
        for (WeakReference<Runnable> known : listeners) {
            Runnable listener = known.get();
            if (listener == null) listeners.remove(known);
            else listener.run();
        }
    }

    private static double usable(double width, double otherwise) {
        return width >= LEAST && width < Double.MAX_VALUE ? width : otherwise;
    }
}
