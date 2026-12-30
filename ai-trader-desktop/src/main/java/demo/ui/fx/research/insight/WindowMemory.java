package demo.ui.fx.research.insight;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.fasterxml.jackson.databind.node.ObjectNode;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * What the window "Investmentanalyse" is opened with again: the area looked at last, and the hypothesis read there. Any part
 * of the program may also ask it for a certain hypothesis.
 */
final class WindowMemory {
    private static final String TAB = "tab", HYPOTHESIS = "hypothesis";
    /** A window that was asked for is in front by then; later nobody waits for it any more. */
    private static final long COMING = TimeUnit.SECONDS.toNanos(20);

    /** A hypothesis somebody wants to see now. */
    private record Wish(String hypothesis, long at) {
    }

    private final VersionedJsonFile file;
    private final Executor worker;
    private final ReadOnlyObjectWrapper<Wish> wanted = new ReadOnlyObjectWrapper<>();
    private ObjectNode known;

    WindowMemory(VersionedJsonFile file, Executor worker) {
        this.file = file;
        this.worker = worker;
    }

    String tab() {
        return read(TAB);
    }

    void tab(String shown) {
        keep(TAB, shown);
    }

    /** The id of a hypothesis, or of a report that belongs to none; empty when none was read yet. */
    String hypothesis() {
        return read(HYPOTHESIS);
    }

    void hypothesis(String id) {
        keep(HYPOTHESIS, id);
    }

    /** Has the window show this hypothesis as soon as it is in sight; whoever calls this brings it there. JavaFX thread. */
    void want(String hypothesis) {
        wanted.set(new Wish(hypothesis, System.nanoTime()));
    }

    /** Changes when somebody wants something. */
    ReadOnlyObjectProperty<?> wantedProperty() {
        return wanted.getReadOnlyProperty();
    }

    boolean wanted() {
        return wanted.get() != null && System.nanoTime() - wanted.get().at() < COMING;
    }

    /** The hypothesis somebody wants to see; asking takes the wish away. */
    Optional<String> take() {
        Optional<String> taken = wanted() ? Optional.of(wanted.get().hypothesis()) : Optional.empty();
        wanted.set(null);
        return taken;
    }

    private synchronized String read(String name) {
        if (known == null) {
            known = VersionedJsonFile.mapper().createObjectNode();
            try {
                file.read().ifPresent(data -> {
                    for (String each : new String[]{TAB, HYPOTHESIS}) known.put(each, data.path(each).asText(""));
                });
            } catch (RuntimeException damaged) {
                // The window then opens as it does the first time.
            }
        }
        return known.path(name).asText("");
    }

    private synchronized void keep(String name, String value) {
        if (read(name).equals(value)) return;
        ObjectNode data = known.put(name, value).deepCopy();
        worker.execute(() -> {
            try {
                file.write(data);
            } catch (RuntimeException notNow) {
                // It stays known until the program ends.
            }
        });
    }
}
