package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.NewsHeadline;
import java.util.List;

public final class LiveNews {
    private final NewsPort news;

    public LiveNews(NewsPort news) {
        this.news = news;
    }

    public List<NewsHeadline> load() {
        return List.copyOf(news.loadNews());
    }
}
