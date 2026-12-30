package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Thread-safe holder of one session's {@link WorkspaceState}.
 *
 * <p>Transitions are applied under a lock and produce events; events are delivered in state
 * order after the lock is released, so observers may call back into the workspace.
 */
public final class Workspace {
    /** Result of a transition: the next state and the events describing the change. */
    public record Transition(WorkspaceState next, List<WorkspaceEvent> events) {
        public static Transition unchanged(WorkspaceState state) {
            return new Transition(state, List.of());
        }
    }

    private final Object stateLock = new Object();
    private final Object emitLock = new Object();
    private final List<WorkspaceObserver> observers = new CopyOnWriteArrayList<>();
    private WorkspaceState state;

    public Workspace(WorkspaceState initial) {
        this.state = Objects.requireNonNull(initial, "initial");
    }

    public WorkspaceState state() {
        synchronized (stateLock) {
            return state;
        }
    }

    public Subscription observe(WorkspaceObserver observer) {
        observers.add(Objects.requireNonNull(observer, "observer"));
        return () -> observers.remove(observer);
    }

    /** Apply a transition atomically and publish its events in order. */
    public WorkspaceState update(Function<WorkspaceState, Transition> transition) {
        Transition applied;
        synchronized (emitLock) {
            synchronized (stateLock) {
                Transition given = transition.apply(state);
                applied = new Transition(stacked(given), given.events());
                state = Objects.requireNonNull(applied.next(), "next state");
            }
            for (WorkspaceEvent event : applied.events()) {
                for (WorkspaceObserver observer : observers) observer.onEvent(event);
            }
        }
        return applied.next();
    }

    /** A window that opens or gets the focus lies in front from then on; here, so that no command can forget it. */
    private static WorkspaceState stacked(Transition given) {
        WorkspaceState next = given.next();
        for (WorkspaceEvent event : given.events()) {
            if (event instanceof WorkspaceEvent.PanelOpened opened) next = next.withInFront(opened.panel().panelId());
            if (event instanceof WorkspaceEvent.PanelFocused focused) next = next.withInFront(focused.panelId());
        }
        return next;
    }
}
