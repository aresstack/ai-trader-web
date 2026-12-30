package com.aresstack.aitrader.application.notify;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.ArrayList;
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

    private final List<Notice> recent = new ArrayList<>();
    private final List<Consumer<Notice>> listeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<Notice>> amended = new CopyOnWriteArrayList<>();
    private final List<Consumer<String>> settled = new CopyOnWriteArrayList<>();

    public void tell(Notice notice) {
        synchronized (recent) {
            recent.removeIf(earlier -> earlier.id().equals(notice.id()));
            recent.addFirst(notice);
            while (recent.size() > KEPT) recent.removeLast();
        }
        hand(listeners, notice);
    }

    /**
     * More is known about something that was told already: the notice of this id reads differently from now on, where it
     * stands, without a sound and without being news again. Nothing happens when none of this id was told.
     */
    public void amend(Notice notice) {
        synchronized (recent) {
            int at = 0;
            while (at < recent.size() && !recent.get(at).id().equals(notice.id())) at++;
            if (at == recent.size()) return;
            recent.set(at, notice);
        }
        hand(amended, notice);
    }

    /**
     * What this notice was about has been dealt with somewhere else, e.g. the alarm was confirmed in its window:
     * it need not stand on the screen or ring any longer. It stays among the recent ones.
     */
    public void settle(String id) {
        hand(settled, id);
    }

    /** Called with every notice from now on, until closed. */
    public Subscription listen(Consumer<Notice> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Called with every notice about which more is known now ({@link #amend}), until closed. */
    public Subscription onAmended(Consumer<Notice> listener) {
        amended.add(listener);
        return () -> amended.remove(listener);
    }

    /** Called with the id of every notice that was dealt with ({@link #settle}), until closed. */
    public Subscription onSettled(Consumer<String> listener) {
        settled.add(listener);
        return () -> settled.remove(listener);
    }

    /** What was told, the newest first. */
    public List<Notice> recent() {
        synchronized (recent) {
            return new ArrayList<>(recent);
        }
    }

    private static <T> void hand(List<Consumer<T>> listeners, T value) {
        for (Consumer<T> listener : listeners) {
            try {
                listener.accept(value);
            } catch (RuntimeException failure) {
                // One way of showing a notice that fails must not keep it from the others.
                System.getLogger(Notifications.class.getName()).log(System.Logger.Level.WARNING, "Meldung nicht angezeigt", failure);
            }
        }
    }
}
