package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.NewsHeadline;

import java.util.List;

/** The broker's headlines. */
public interface NewsPort {
    /** Everything it has right now; how far that goes back is the provider's affair. */
    List<NewsHeadline> loadNews();

    /**
     * The headlines on one security, which may reach further back than the general list. Empty when the provider
     * cannot be asked for one security.
     */
    default List<NewsHeadline> about(String instrumentId) {
        return List.of();
    }
}
