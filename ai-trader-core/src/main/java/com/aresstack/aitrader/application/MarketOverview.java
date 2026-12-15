package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.HistoryPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import java.util.List;

public final class MarketOverview {
    private final InstrumentSearchPort instruments;
    private final HistoryPort history;
    private final NewsPort news;

    public MarketOverview(InstrumentSearchPort instruments, HistoryPort history, NewsPort news) {
        this.instruments = instruments;
        this.history = history;
        this.news = news;
    }

    public List<Instrument> search(String query) {
        return List.copyOf(instruments.search(query));
    }

    public List<Candle> candles(Instrument instrument) {
        return List.copyOf(history.loadCandles(instrument));
    }

    public List<NewsHeadline> news() {
        return List.copyOf(news.loadNews());
    }
}
