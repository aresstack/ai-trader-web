package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.NewsHistoryMode;
import java.time.Instant;
import java.util.List;

public final class LiveNews {
    private final NewsPort news;

    public LiveNews(NewsPort news) {
        this.news = news;
    }

    public List<NewsHeadline> load() {
        return List.copyOf(news.loadNews());
    }

    /**
     * Load for a period starting at {@code since} (null for everything). Only a provider with server
     * history receives the bound; a snapshot provider is asked for its full snapshot, which is then
     * filtered locally, so the two cases stay distinguishable.
     */
    public List<NewsHeadline> load(Instant since) {
        if (since == null || historyMode() != NewsHistoryMode.SERVER_HISTORY) return load();
        return List.copyOf(news.loadNews(since));
    }

    /** The headlines on one security, also older ones than the general list holds; empty when the provider keeps no such list. */
    public List<NewsHeadline> about(String instrumentId) {
        return List.copyOf(news.about(instrumentId));
    }

    public NewsHistoryMode historyMode() {
        NewsHistoryMode mode = news.historyMode();
        return mode == null ? NewsHistoryMode.SNAPSHOT : mode;
    }
}
