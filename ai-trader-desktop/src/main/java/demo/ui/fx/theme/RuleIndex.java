package demo.ui.fx.theme;

import javafx.scene.Scene;
import javafx.scene.control.Label;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps the stylesheets of the program ready and lets JavaFX find the rules for a control much faster.
 *
 * <p>For every combination of control, id and style classes it has not met before, JavaFX compares these classes with those
 * of each rule of each stylesheet. Its sets of classes are rows of bits, made to be compared in one step. The index of the
 * rules holds them in a wrapping though, and then JavaFX counts through the bits one by one, some thousand for a single
 * rule. With the stylesheets of this program that took a good second of a start, and a large part of the time whenever a
 * window opens that has not been shown yet.
 *
 * <p>JavaFX 23 has solved it (JDK-8322964). Until the program uses that version, this takes the wrapping off, which reaches
 * into the inside of JavaFX. Where that is not possible, everything stays as it is, only slower.
 */
final class RuleIndex {
    private static final Logger LOG = Logger.getLogger(RuleIndex.class.getName());

    /**
     * A scene nobody sees. JavaFX forgets a stylesheet as soon as no scene uses it, also when the main window merely gets
     * other contents, and would read it once more. A {@link Label} brings the stylesheet of the controls along.
     */
    private Scene keeper;
    private List<String> kept = List.of();

    /** Reads these stylesheets unless they are there already; to be called before the first control is styled with them. */
    void keep(List<String> stylesheets) {
        if (stylesheets.equals(kept)) return;
        kept = List.copyOf(stylesheets);
        if (keeper == null) keeper = new Scene(new Label());
        keeper.getStylesheets().setAll(kept);
        keeper.getRoot().applyCss();
        unwrap();
    }

    /**
     * Speeds up all stylesheets JavaFX has read by now.
     *
     * @return for how many sets of classes
     */
    static int unwrap() {
        try {
            Object styles = Class.forName("com.sun.javafx.css.StyleManager").getMethod("getInstance").invoke(null);
            List<Object> sheets = new ArrayList<>(((Map<?, ?>) value(styles, "stylesheetContainerMap")).values());
            sheets.addAll((Collection<?>) value(styles, "platformUserAgentStylesheetContainers"));
            sheets.addAll((Collection<?>) value(styles, "userAgentStylesheetContainers"));
            int count = 0;
            for (Object sheet : sheets) {
                Object index = value(sheet, "selectorPartitioning");
                if (index != null) count += unwrap((Map<?, ?>) value(index, "styleClassMap"));
            }
            return count;
        } catch (ReflectiveOperationException | RuntimeException changed) {
            LOG.log(Level.INFO, "The rules of the stylesheets are looked up as JavaFX does it", changed);
            return 0;
        }
    }

    /** The keys keep their value and their hash: only the way they are compared changes. */
    private static int unwrap(Map<?, ?> partitions) throws ReflectiveOperationException {
        int count = 0;
        for (Object partition : partitions.values()) {
            Object key = value(partition, "key");
            Field classes = field(key, "key");
            if (!(classes.get(key) instanceof Set<?> wrapped) || wrapped.getClass().getName().startsWith("com.sun.javafx.")) continue;
            @SuppressWarnings("unchecked")
            Set<Object> plain = (Set<Object>) Class.forName("com.sun.javafx.css.StyleClassSet").getConstructor().newInstance();
            plain.addAll(wrapped);
            classes.set(key, plain);
            count++;
        }
        return count;
    }

    private static Object value(Object owner, String name) throws ReflectiveOperationException {
        return field(owner, name).get(owner);
    }

    private static Field field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
