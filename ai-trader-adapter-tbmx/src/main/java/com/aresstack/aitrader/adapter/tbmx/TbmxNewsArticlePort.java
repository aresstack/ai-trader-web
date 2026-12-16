package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.NewsArticlePort;
import com.fasterxml.jackson.databind.ObjectMapper;

public final class TbmxNewsArticlePort implements NewsArticlePort {
    private final TbmxSnapshotClient client;
    private final ObjectMapper json = new ObjectMapper();

    public TbmxNewsArticlePort(TbmxSnapshotClient client) {
        this.client = client;
    }

    @Override public String loadBody(String newsId) {
        return client.snapshot(topic(newsId));
    }

    String topic(String newsId) {
        return json.createObjectNode()
                .put("type", "newsBody")
                .put("token", "-")
                .put("id", newsId)
                .toString();
    }
}
