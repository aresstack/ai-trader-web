package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * The layout of one watchlist window and its way to the workspace, which stores it per window. The workspace sends every
 * change back; the echo of this window's own changes is told apart from a layout that really comes from outside.
 */
public final class WatchLayout {
    private final Consumer<WatchlistSettings> workspace;
    private final List<WatchlistSettings> echoes = new ArrayList<>();
    private final PauseTransition later = new PauseTransition(Duration.millis(500));
    private WatchlistSettings now;
    /** What the workspace knows of this window: the last settings sent to it or received from it. */
    private WatchlistSettings known;
    private boolean quiet;

    public WatchLayout(WatchlistSettings initial, Consumer<WatchlistSettings> workspace) {
        this.now = Objects.requireNonNull(initial, "initial");
        this.known = initial;
        this.workspace = Objects.requireNonNull(workspace, "workspace");
        later.setOnFinished(event -> report());
    }

    public WatchlistSettings now() {
        return now;
    }

    /** The user has changed something: keep it and tell the workspace at once. */
    public void change(UnaryOperator<WatchlistSettings> update) {
        if (quiet) return;
        WatchlistSettings next = update.apply(now);
        if (next.equals(now)) return;
        now = next;
        report();
    }

    /** As {@link #change} for something that changes many times in a row, e.g. a divider that is dragged. */
    public void changeSoon(UnaryOperator<WatchlistSettings> update) {
        now = update.apply(now);
        later.playFromStart();
    }

    /** Tell the workspace what it does not know yet. */
    public void report() {
        later.stop();
        if (now.equals(known)) return;
        known = now;
        echoes.add(now);
        if (echoes.size() > 32) echoes.remove(0);
        workspace.accept(now);
    }

    /** @return whether these settings are new to the window; false for the echo of its own */
    public boolean accept(WatchlistSettings updated) {
        if (updated == null) return false;
        int echo = echoes.indexOf(updated);
        if (echo >= 0) {
            echoes.subList(0, echo + 1).clear();
            return false;
        }
        // Nothing new for the workspace: this window may be ahead of it by a choice not yet reported.
        if (updated.equals(now) || updated.equals(known)) return false;
        now = updated;
        known = updated;
        later.stop();
        return true;
    }

    /** What the controls report while they are set from here is no choice of the user. */
    public void quietly(Runnable action) {
        boolean before = quiet;
        quiet = true;
        try {
            action.run();
        } finally {
            quiet = before;
        }
    }

    public boolean quiet() {
        return quiet;
    }
}
