package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.adapter.finviz.news.FinvizNews;
import com.aresstack.aitrader.adapter.sec.SecHttp;
import com.aresstack.aitrader.adapter.feeds.FeedHttp;
import com.aresstack.aitrader.adapter.feeds.FeedNews;
import com.aresstack.aitrader.adapter.sec.SecReports;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.SymbolLookup;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * Additional market information next to the broker: international news and published insider
 * reports. Installed once by the composition root; panels ask {@link #get()}. While nothing is
 * installed, e.g. in tests of other features, the news window shows the broker feed only and the
 * insider window a hint, so a missing or failing module never touches the broker functions.
 */
public final class MarketIntel {
    private static final MarketIntel INSTANCE = new MarketIntel();

    private volatile CombinedNews news;
    private volatile InsiderTrades insider;
    private volatile SymbolAssignments assignments = new SymbolAssignments(null);
    private volatile Supplier<FinvizAccess> finvizAccess = FinvizAccess::none;
    private volatile FeedSettings feeds;
    private volatile SymbolLookup screenerSymbols = SymbolLookup.none();

    private MarketIntel() {
    }

    public static MarketIntel get() {
        return INSTANCE;
    }

    /** The real sources: Finviz for news (export or copied list), the SEC for insider reports. */
    public synchronized void install(Path folder) {
        JsonIntelStore store = new JsonIntelStore(folder);
        assignments = new SymbolAssignments(folder.resolve("symbols.json"));
        SecReports sec = new SecReports(new SecHttp(() -> assignments.secContact()));
        SymbolLookup symbols = lookup(sec.symbols());
        feeds = new FeedSettings(folder.resolve("feeds.json"));
        // sec.gov asks for the user's contact line; every other publisher only learns the application's name.
        FeedHttp feedHttp = new FeedHttp(address -> userAgent(address, assignments.secContact()));
        FeedSettings chosen = feeds;
        news = new CombinedNews(new FinvizNews(() -> finvizAccess.get()),
                List.of(new FeedNews(chosen::active, feedHttp), sec.filingNews()), store.news(), symbols, Clock.systemUTC(),
                Duration.ofMinutes(10));
        insider = new InsiderTrades(sec, store.insider(), symbols, Clock.systemUTC(), Duration.ofMinutes(15));
    }

    /** The contact line goes to sec.gov and its subdomains only, never to a host that merely ends in those letters. */
    static String userAgent(java.net.URI address, String secContact) {
        String host = address.getHost() == null ? "" : address.getHost().toLowerCase(java.util.Locale.ROOT);
        boolean sec = host.equals("sec.gov") || host.endsWith(".sec.gov");
        return sec && secContact != null && !secContact.isBlank() ? "AiTrader " + secContact.strip() : "AiTrader";
    }

    /** Given sources, e.g. synthetic ones for tests and the design preview; nothing is stored. */
    public synchronized void install(ExternalNewsPort newsSource, InsiderTradesPort insiderSource, SymbolLookup proposals) {
        assignments = new SymbolAssignments(null);
        feeds = null;
        SymbolLookup symbols = lookup(proposals == null ? SymbolLookup.none() : proposals);
        news = newsSource == null ? null : new CombinedNews(newsSource, null, symbols, Clock.systemUTC(), Duration.ofMinutes(5));
        insider = insiderSource == null ? null
                : new InsiderTrades(insiderSource, null, symbols, Clock.systemUTC(), Duration.ofMinutes(15));
    }

    public synchronized void uninstall() {
        news = null;
        insider = null;
        feeds = null;
        assignments = new SymbolAssignments(null);
    }

    /** Assigned by hand first, then assigned through a screener hit, then a proposal by company name. */
    private SymbolLookup lookup(SymbolLookup proposals) {
        SymbolLookup manual = instrument -> assignments.symbolOf(instrument);
        SymbolLookup screener = instrument -> screenerSymbols.symbolOf(instrument);
        return manual.or(screener).or(proposals);
    }

    /** The user's Finviz export access as the screener settings hold it. */
    public void setFinvizAccess(Supplier<FinvizAccess> access) {
        finvizAccess = access == null ? FinvizAccess::none : access;
    }

    /** Symbols the screener assigned to instruments. */
    public void setScreenerSymbols(SymbolLookup lookup) {
        screenerSymbols = lookup == null ? SymbolLookup.none() : lookup;
    }

    /** Null while no additional news source is installed. */
    public CombinedNews news() {
        return news;
    }

    /** Null while no insider source is installed. */
    public InsiderTrades insider() {
        return insider;
    }

    /** The user's choice of automatically read feeds; null while synthetic sources are installed. */
    public FeedSettings feeds() {
        return feeds;
    }

    public SymbolAssignments assignments() {
        return assignments;
    }
}
