package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.NewsArticlePort;
import java.util.Objects;

public final class ReadNewsArticle {
    private final NewsArticlePort articles;

    public ReadNewsArticle(NewsArticlePort articles) {
        this.articles = Objects.requireNonNull(articles);
    }

    public String load(String newsId) {
        if (newsId == null || newsId.isBlank()) {
            throw new IllegalArgumentException("Nachrichten-ID fehlt.");
        }
        return Objects.requireNonNull(articles.loadBody(newsId), "Artikeltext fehlt.");
    }
}
