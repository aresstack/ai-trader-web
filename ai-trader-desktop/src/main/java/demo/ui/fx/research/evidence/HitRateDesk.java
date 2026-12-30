package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.workspace.FxWorkspace;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Leads to the window "Trefferquoten", in which all measured signals stand side by side. Any feature finds it with
 * {@code research().find(HitRateDesk.class)}:
 *
 * <pre>{@code
 * desk.show(workspace, new HitRateDesk.Wish(EvidenceIds.pattern("hammer"), evidence.situation(isin), 10));
 * }</pre>
 */
public final class HitRateDesk {
    /**
     * What the window is asked to show.
     *
     * @param signal    id of the signal
     * @param situation the one the figures are about
     * @param days      trading days after the signal
     */
    public record Wish(String signal, Situation situation, int days) {
        public Wish {
            Objects.requireNonNull(signal, "signal");
            situation = Objects.requireNonNullElse(situation, Situation.ANY);
        }
    }

    private final List<Consumer<Wish>> windows = new CopyOnWriteArrayList<>();
    private Wish waiting;

    /** Opens the window with this signal; one that is open already turns to it. JavaFX thread. */
    public void show(FxWorkspace workspace, Wish wish) {
        ask(wish);
        workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.HIT_RATES));
    }

    /** An open window shows it now, one that opens next shows it then. JavaFX thread. */
    synchronized void ask(Wish wish) {
        if (windows.isEmpty()) waiting = wish;
        else windows.getLast().accept(wish);
    }

    /** A window that can show single signals; it hears at once what was asked before it was open. */
    synchronized Subscription window(Consumer<Wish> window) {
        windows.add(window);
        if (waiting != null) window.accept(waiting);
        waiting = null;
        return () -> windows.remove(window);
    }
}
