package demo.ui.fx.research.screener;

import javafx.application.Platform;
import javafx.scene.control.SplitPane;
import javafx.scene.input.MouseEvent;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Puts the dividers of a window where its contents need them. Once the user has moved them himself they stay there, for
 * each way in which the window arranges its parts.
 */
public final class SplitPlaces {
    private final SplitPane split;
    private final ViewMemory memory;
    private String name = "";
    private Supplier<double[]> usual = () -> new double[0];
    private double[] placed = {};
    private boolean placing;

    public SplitPlaces(SplitPane split, ViewMemory memory) {
        this.split = split;
        this.memory = memory;
        split.addEventHandler(MouseEvent.MOUSE_RELEASED, event -> remember());
    }

    /**
     * The window shows its parts in another way now.
     *
     * @param name  of that way, e.g. "sectors-wide"
     * @param usual where the dividers belong as long as the user has not moved them; asked whenever the size changes
     */
    public void arranged(String name, Supplier<double[]> usual) {
        this.name = name;
        this.usual = usual;
        set();
        place();
    }

    /** The window has another size: dividers nobody has moved follow. */
    public void resized() {
        if (moved().length == 0) place();
    }

    private void set() {
        double[] own = moved();
        double[] next = own.length > 0 ? own : usual.get();
        if (next.length == split.getDividers().size()) split.setDividerPositions(next);
    }

    /** Sets the dividers again once the panes have their size; the first layout after a change moves them. */
    private void place() {
        if (placing) return;
        placing = true;
        Platform.runLater(() -> {
            placing = false;
            set();
            placed = split.getDividerPositions();
        });
    }

    /** Where the user has put the dividers; empty when he never did. */
    private double[] moved() {
        double[] kept = memory.get("divided-" + name).map(text -> {
            try {
                return Arrays.stream(text.split(";")).mapToDouble(Double::parseDouble).toArray();
            } catch (NumberFormatException unreadable) {
                return new double[0];
            }
        }).orElse(new double[0]);
        return kept.length == split.getDividers().size() ? kept : new double[0];
    }

    /** Only what the user has moved himself is kept. */
    private void remember() {
        double[] now = split.getDividerPositions();
        if (now.length == 0 || Arrays.equals(now, placed)) return;
        placed = now;
        memory.put("divided-" + name, Arrays.stream(now).mapToObj(place -> String.format(Locale.ROOT, "%.4f", place)).collect(Collectors.joining(";")));
    }
}
