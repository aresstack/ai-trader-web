package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.NewsHeadline;

import java.util.List;

/**
 * The broker's headlines as they come. Only the news desk asks for them; every other part of the program reads what the
 * desk has made of them and of all other sources, see {@code NewsDesk} and {@code SecurityNews}.
 */
public final class LiveNews {
    private final NewsPort news;

    public LiveNews(NewsPort news) {
        this.news = news;
    }

    /** The list as it is now. */
    public List<NewsHeadline> fresh() {
        return List.copyOf(news.loadNews());
    }

    /** The headlines on one security, also older ones than the general list holds; empty when the provider keeps no such list. */
    public List<NewsHeadline> about(String instrumentId) {
        return List.copyOf(news.about(instrumentId));
    }
}
