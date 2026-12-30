package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Works as long as at least one window shows the list, however many do. */
abstract class SharedList implements SmartList {
    /** The windows that show the list, each with what it wants to be told. */
    private final Map<Object, Runnable> watching = new ConcurrentHashMap<>();
    private final List<Subscription> work = new ArrayList<>();
    private final String id;
    private final String name;
    private final String about;

    SharedList(String id, String name, String about) {
        this.id = PREFIX + id;
        this.name = name;
        this.about = about;
    }

    @Override public final String id() {
        return id;
    }

    @Override public final String name() {
        return name;
    }

    @Override public final String about() {
        return about;
    }

    /** The first window shows the list: listen to whatever fills it, and ask for what is missing. */
    abstract List<Subscription> begin();

    /** Tell the windows that the entries may have changed. */
    final void changed() {
        watching.values().forEach(Runnable::run);
    }

    @Override public final Subscription follow(Runnable changed) {
        Object window = new Object();
        synchronized (work) {
            watching.put(window, changed);
            if (watching.size() == 1) work.addAll(begin());
        }
        return () -> {
            synchronized (work) {
                if (watching.remove(window) == null || !watching.isEmpty()) return;
                work.forEach(Subscription::close);
                work.clear();
            }
        };
    }
}
