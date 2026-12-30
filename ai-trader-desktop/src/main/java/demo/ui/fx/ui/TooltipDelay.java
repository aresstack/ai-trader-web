package demo.ui.fx.ui;

import javafx.collections.ListChangeListener;
import javafx.event.Event;
import javafx.event.EventDispatchChain;
import javafx.event.EventDispatcher;
import javafx.event.EventTarget;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.prefs.Preferences;

/**
 * How long the mouse rests on something before its tooltip appears, for the whole application. JavaFX waits
 * a full second and offers no application-wide setting, so this class sets the wait on each tooltip in the
 * moment the mouse reaches it: a tooltip created with plain {@code new Tooltip(...)} anywhere in the
 * application follows the setting without knowing about it.
 *
 * <p>A tooltip that sets its own wait with {@link Tooltip#setShowDelay} keeps it; that is for the few places
 * where a quick tooltip would be in the way, such as the rows of a table the mouse keeps crossing.
 *
 * <p>Where one thing with a tooltip lies in another one, such as a cell or a button in a row that explains itself, the
 * inner one speaks. JavaFX by itself shows the outer one, so that nobody would ever read what the inner one says.
 */
public final class TooltipDelay {
    public static final int DEFAULT_MILLIS = 200;
    public static final int MAX_MILLIS = 3000;
    private static final String KEY = "tooltip.showDelayMillis";
    /** Where {@link Tooltip#install} keeps the tooltip of a node. */
    private static final String INSTALLED = "javafx.scene.control.Tooltip";
    /** On a tooltip: the wait this class gave it last, to tell it from one the tooltip chose itself. */
    private static final Object APPLIED = new Object();
    private static final Duration FX_DEFAULT = Duration.millis(1000);
    private static final TooltipDelay INSTANCE = new TooltipDelay(Preferences.userNodeForPackage(TooltipDelay.class));

    private final Preferences store;
    private volatile int millis;
    private boolean installed;

    /** @param store where the setting is remembered */
    public TooltipDelay(Preferences store) {
        this.store = store;
        int stored = DEFAULT_MILLIS;
        try {
            stored = store.getInt(KEY, DEFAULT_MILLIS);
        } catch (RuntimeException e) {
            // Without a preferences store the application starts with the default.
        }
        millis = clamp(stored);
    }

    /** The application's setting. */
    public static TooltipDelay get() {
        return INSTANCE;
    }

    public int millis() {
        return millis;
    }

    /** Changes the wait and remembers it; holds from the next tooltip on, in every open window. */
    public void set(int value) {
        millis = clamp(value);
        try {
            store.putInt(KEY, millis);
        } catch (RuntimeException e) {
            // The setting then holds until the application closes.
        }
    }

    /**
     * Makes every window of the application follow the setting, those open now and those opened later
     * (dialogs, popups, detached windows). Call once on the JavaFX thread; further calls do nothing.
     */
    public void install() {
        if (installed) return;
        installed = true;
        Window.getWindows().forEach(this::watch);
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) change.getAddedSubList().forEach(this::watch);
        });
    }

    private void watch(Window window) {
        if (window instanceof Tooltip) return;
        watch(window.getScene());
        window.sceneProperty().addListener((observable, before, scene) -> watch(scene));
    }

    /** Follows the setting in this scene; for a scene that is not in a window. Adding it twice is harmless. */
    public void watch(Scene scene) {
        if (scene == null || scene.getEventDispatcher() instanceof Watched) return;
        scene.setEventDispatcher(new Watched(scene.getEventDispatcher()));
    }

    /** Hears of every move of the mouse before and after the scene does; a handler would not, as tables consume them. */
    private final class Watched implements EventDispatcher {
        private final EventDispatcher own;

        private Watched(EventDispatcher own) {
            this.own = own;
        }

        @Override public Event dispatchEvent(Event event, EventDispatchChain tail) {
            if (event.getEventType() != MouseEvent.MOUSE_MOVED || !(event instanceof MouseEvent move)) return own.dispatchEvent(event, tail);
            prepare(move);
            Event left = own.dispatchEvent(event, tail);
            innermost(move);
            return left;
        }
    }

    /**
     * Runs before JavaFX looks at the tooltip under the mouse and starts its timer, so the wait is right
     * the very first time a tooltip is asked for.
     */
    private void prepare(MouseEvent event) {
        EventTarget target = event.getTarget();
        if (!(target instanceof Node node)) return;
        Duration wanted = null;
        for (Node at = node; at != null; at = at.getParent()) {
            if (!at.hasProperties()) continue;
            if (!(at.getProperties().get(INSTALLED) instanceof Tooltip tooltip)) continue;
            if (wanted == null) wanted = Duration.millis(millis);
            apply(tooltip, wanted);
        }
    }

    /**
     * Runs after JavaFX has asked everything under the mouse for its tooltip, from the inside out, and has stayed with the
     * last one. The innermost is asked once more then.
     */
    private void innermost(MouseEvent event) {
        Node inner = null;
        Tooltip own = null;
        boolean covered = false;
        for (Node at = event.getTarget() instanceof Node node ? node : null; at != null; at = at.getParent()) {
            if (!at.hasProperties() || !(at.getProperties().get(INSTALLED) instanceof Tooltip tooltip)) continue;
            if (inner == null) {
                inner = at;
                own = tooltip;
            } else if (tooltip != own) {
                covered = true;
                if (!tooltip.isShowing()) continue;
                // As long as one is shown JavaFX looks at no other; taking it off is the only way to end that.
                Tooltip.uninstall(at, tooltip);
                Tooltip.install(at, tooltip);
            }
        }
        if (covered) inner.getEventDispatcher().dispatchEvent(event.copyFor(inner, inner), new Alone());
    }

    /** Ends the way of an event at the one node it is given to. */
    private static final class Alone implements EventDispatchChain {
        @Override public EventDispatchChain append(EventDispatcher dispatcher) {
            return this;
        }

        @Override public EventDispatchChain prepend(EventDispatcher dispatcher) {
            return this;
        }

        @Override public Event dispatchEvent(Event event) {
            return event;
        }
    }

    private static void apply(Tooltip tooltip, Duration wanted) {
        Duration current = tooltip.getShowDelay();
        if (wanted.equals(current)) return;
        Object applied = tooltip.getProperties().get(APPLIED);
        // A wait that is neither JavaFX's own nor ours was chosen for this tooltip on purpose.
        if (!FX_DEFAULT.equals(current) && !current.equals(applied)) return;
        tooltip.getProperties().put(APPLIED, wanted);
        tooltip.setShowDelay(wanted);
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(MAX_MILLIS, value));
    }
}
