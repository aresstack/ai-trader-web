package com.aresstack.aitrader.application.notify;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The one place where any part of the program tells the user something. Whoever has news calls
 * {@link #tell}; how it is shown (in the window, by the operating system, with a sound, read aloud) is
 * decided by whoever listens. Without a listener the notices are only kept.
 *
 * <p>Thread-safe. Listeners are called on the telling thread and must hand over quickly.
 */
public final class Notifications {
    /** So many notices are kept for looking them up later. */
    public static final int KEPT = 200;

    private final Deque<Notice> recent = new ArrayDeque<>();
    private final List<Consumer<Notice>> listeners = new CopyOnWriteArrayList<>();

    public void tell(Notice notice) {
        synchronized (recent) {
            recent.removeIf(earlier -> earlier.id().equals(notice.id()));
            recent.addFirst(notice);
            while (recent.size() > KEPT) recent.removeLast();
        }
        for (Consumer<Notice> listener : listeners) {
            try {
                listener.accept(notice);
            } catch (RuntimeException failure) {
                // One way of showing a notice that fails must not keep it from the others.
                System.getLogger(Notifications.class.getName()).log(System.Logger.Level.WARNING, "Meldung nicht angezeigt", failure);
            }
        }
    }

    /** Called with every notice from now on, until closed. */
    public Subscription listen(Consumer<Notice> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** What was told, the newest first. */
    public List<Notice> recent() {
        synchronized (recent) {
            return new ArrayList<>(recent);
        }
    }
}
