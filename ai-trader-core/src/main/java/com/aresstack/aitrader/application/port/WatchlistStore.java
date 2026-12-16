package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Watchlist;
import java.util.List;

public interface WatchlistStore {
    List<Watchlist> load();
    void save(List<Watchlist> watchlists);
}
