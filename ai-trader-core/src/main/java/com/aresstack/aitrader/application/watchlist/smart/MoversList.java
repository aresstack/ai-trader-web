package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.List;

/** What moves most today among everything on the user's own lists. */
public final class MoversList extends SharedList {
    /** Prices are asked for so many values at most; who has more looks at their first ones. */
    private static final int ASKED = 200;
    private static final int SHOWN = 20;

    private final Watchlists lists;

    public MoversList(Watchlists lists) {
        super("movers", "Größte Bewegung", "Was sich von den Werten auf deinen eigenen Listen heute am stärksten bewegt.");
        this.lists = lists;
    }

    @Override public List<WatchlistEntry> entries() {
        return Entries.own(lists.all()).stream().limit(ASKED).toList();
    }

    @Override public String nothing() {
        return "Auf deinen eigenen Listen steht noch nichts.";
    }

    @Override public String brief() {
        return "Bewegung";
    }

    @Override public Order order() {
        return Order.MOVE;
    }

    @Override public int limit() {
        return SHOWN;
    }

    @Override public boolean brings() {
        return false;
    }

    @Override List<Subscription> begin() {
        return List.of(lists.observe(all -> changed()));
    }
}
