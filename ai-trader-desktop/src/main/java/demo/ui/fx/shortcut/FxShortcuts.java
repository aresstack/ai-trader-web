package demo.ui.fx.shortcut;

import com.aresstack.aitrader.application.port.ShortcutStore;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.shortcut.KeyChord;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.event.EventHandler;
import javafx.scene.Scene;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Connects the named desk commands to a scene: one accelerator per bound action, rebuilt as soon
 * as the bindings change, plus observable labels for tooltips and menu items.
 *
 * <p>Accelerators belong to the main window's scene only, so modal dialogs and other windows
 * never trigger them. Every chord carries Ctrl, Alt or is a function key (see
 * {@link KeyChord#problem()}), so typing into a text field cannot fire a command.
 */
public final class FxShortcuts implements AutoCloseable {
    private final Shortcuts shortcuts;
    private final Map<String, Runnable> handlers = new LinkedHashMap<>();
    private final Map<String, ReadOnlyStringWrapper> displays = new HashMap<>();
    private final Map<String, ObjectProperty<KeyCombination>> accelerators = new HashMap<>();
    private final Map<KeyCombination, Runnable> installed = new HashMap<>();
    /** Their keys count before whatever has the focus gets them. */
    private final Set<String> first = new HashSet<>();
    private final EventHandler<KeyEvent> before = this::before;
    private final Subscription subscription;
    private Scene scene;

    public FxShortcuts(Shortcuts shortcuts) {
        this.shortcuts = shortcuts;
        subscription = shortcuts.observe(() -> {
            if (Platform.isFxApplicationThread()) refresh();
            else Platform.runLater(this::refresh);
        });
    }

    /** Defaults only, kept in memory; for tests and previews. */
    public static Shortcuts transientDefaults() {
        return new Shortcuts(DeskShortcuts.catalog(), new ShortcutStore() {
            private Map<String, String> saved = Map.of();

            @Override public Map<String, String> load() {
                return saved;
            }

            @Override public void save(Map<String, String> overrides) {
                saved = Map.copyOf(overrides);
            }
        });
    }

    public Shortcuts shortcuts() {
        return shortcuts;
    }

    /** Register the command run for an action id. */
    public FxShortcuts on(String actionId, Runnable handler) {
        if (shortcuts.action(actionId).isEmpty()) throw new IllegalArgumentException("Unbekannte Aktion: " + actionId);
        handlers.put(actionId, handler);
        if (scene != null) refresh();
        return this;
    }

    /** The same for a key that a table or a list has a use for as well, e.g. to turn its pages: here it is the program's. */
    public FxShortcuts onFirst(String actionId, Runnable handler) {
        first.add(actionId);
        return on(actionId, handler);
    }

    public void install(Scene target) {
        scene = target;
        scene.addEventFilter(KeyEvent.KEY_PRESSED, before);
        refresh();
    }

    private void before(KeyEvent event) {
        String action = first.stream().filter(id -> matches(id, event)).findFirst().orElse(null);
        if (action == null) return;
        event.consume();
        run(action);
    }

    /** Whether a command stands behind an action in this window. */
    public boolean handles(String actionId) {
        return handlers.containsKey(actionId);
    }

    /** Whether this is the key of an action. */
    public boolean matches(String actionId, KeyEvent event) {
        KeyCombination combination = combination(actionId);
        return combination != null && combination.match(event);
    }

    /** Runs the command of an action as the key would. */
    public boolean run(String actionId) {
        Runnable handler = handlers.get(actionId);
        if (handler == null) return false;
        handler.run();
        return true;
    }

    /** German label of the current binding, empty when unbound. */
    public ReadOnlyStringProperty display(String actionId) {
        return displays.computeIfAbsent(actionId, id -> new ReadOnlyStringWrapper(text(id))).getReadOnlyProperty();
    }

    /** Tooltip "text (Strg+K)" that follows rebinding. */
    public Tooltip tooltip(String actionId, String text) {
        Tooltip tooltip = new Tooltip();
        ReadOnlyStringProperty binding = display(actionId);
        tooltip.textProperty().bind(Bindings.createStringBinding(
                () -> binding.get().isEmpty() ? text : text + " (" + binding.get() + ")", binding));
        return tooltip;
    }

    /**
     * Shows the current binding on a menu item. The hamburger is a plain context menu opened from
     * a button, which does not register item accelerators in the scene, so this is display only.
     */
    public MenuItem decorate(MenuItem item, String actionId) {
        item.acceleratorProperty().bind(accelerators.computeIfAbsent(actionId, id -> new SimpleObjectProperty<>(shown(id))));
        return item;
    }

    /** The current binding for an entry of a menu that is made anew whenever it opens; null when unbound. */
    public KeyCombination shown(String actionId) {
        return shortcuts.binding(actionId).flatMap(FxKeys::shown).orElse(null);
    }

    private void refresh() {
        displays.forEach((id, property) -> property.set(text(id)));
        accelerators.forEach((id, property) -> property.set(shown(id)));
        if (scene == null) return;
        installed.forEach((combination, handler) -> scene.getAccelerators().remove(combination, handler));
        installed.clear();
        handlers.forEach((id, handler) -> shortcuts.binding(id).flatMap(FxKeys::combination).ifPresent(combination -> {
            scene.getAccelerators().put(combination, handler);
            installed.put(combination, handler);
        }));
    }

    private String text(String actionId) {
        return shortcuts.binding(actionId).map(KeyChord::display).orElse("");
    }

    private KeyCombination combination(String actionId) {
        return shortcuts.binding(actionId).flatMap(FxKeys::combination).orElse(null);
    }

    @Override public void close() {
        subscription.close();
        if (scene != null) {
            scene.removeEventFilter(KeyEvent.KEY_PRESSED, before);
            installed.forEach((combination, handler) -> scene.getAccelerators().remove(combination, handler));
        }
        installed.clear();
    }
}
