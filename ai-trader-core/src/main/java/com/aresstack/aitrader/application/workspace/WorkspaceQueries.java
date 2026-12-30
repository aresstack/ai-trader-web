package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.chart.ChartSpan;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.Watchlist;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Read-only access for clients and assistants; blocking, to be called off the UI thread.
 *
 * <p>Account and cash queries stay with {@code AccountDataPort}; whether they may reach a
 * cloud model is decided by the assistant configuration, not here.
 */
public final class WorkspaceQueries {
    private final Workspace workspace;
    private final MarketOverview overview;
    private final LiveNews news;
    private final ReadNewsArticle articles;
    private final Watchlists watchlists;

    public WorkspaceQueries(Workspace workspace, MarketOverview overview, LiveNews news,
                            ReadNewsArticle articles, Watchlists watchlists) {
        this.workspace = Objects.requireNonNull(workspace, "workspace");
        this.overview = Objects.requireNonNull(overview, "overview");
        this.news = news;
        this.articles = articles;
        this.watchlists = watchlists;
    }

    public WorkspaceState state() {
        return workspace.state();
    }

    public InstrumentSearchResult searchInstruments(String text) {
        return overview.findInstruments(text);
    }

    public List<Listing> listings(Instrument instrument) {
        return overview.listings(instrument);
    }

    public MarketDataSnapshot marketData(Listing listing) {
        return overview.marketData(listing);
    }

    /** The candles a chart of this range shows: counted from the last trading day back. */
    public HistoricalDataSnapshot history(Listing listing, ChartRange range, AggregationPeriod period) {
        return ChartSpan.load(range, period, VenueHours.of(null, listing), Instant.now(), request -> overview.history(listing, request));
    }

    public List<NewsHeadline> news() {
        if (news == null) throw new IllegalStateException("Nachrichten nicht verfügbar.");
        return news.load();
    }

    /** Headlines tagged with the instrument; empty when the provider does not tag headlines. */
    public List<NewsHeadline> newsFor(String instrumentId) {
        return news().stream().filter(headline -> headline.mentions(instrumentId)).toList();
    }

    public String newsArticle(String articleId) {
        if (articles == null) throw new IllegalStateException("Nachrichtenartikel nicht verfügbar.");
        return articles.load(articleId);
    }

    public List<Watchlist> watchlists() {
        if (watchlists == null) throw new IllegalStateException("Watchlists nicht verfügbar.");
        return watchlists.all();
    }
}
