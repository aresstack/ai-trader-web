package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import demo.ui.fx.connection.ConnectionController;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;

public final class DesktopViews {
    private final MarketOverview overview;
    private final LiveNews liveNews;
    private final ReadNewsArticle articles;
    private final ConnectionController connection;
    private final com.aresstack.aitrader.application.port.AccountDataPort accountData;
    private String searchQuery = "";
    private java.util.function.Consumer<com.aresstack.aitrader.domain.WatchlistEntry> openOrder = entry -> { };
    private java.util.function.Consumer<com.aresstack.aitrader.domain.WatchlistEntry> openChart = entry -> { };

    public DesktopViews(MarketOverview overview, LiveNews liveNews,
                        ReadNewsArticle articles, ConnectionController connection,
                        com.aresstack.aitrader.application.port.AccountDataPort accountData) {
        this.overview = overview;
        this.liveNews = liveNews;
        this.articles = articles;
        this.connection = connection;
        this.accountData = accountData;
    }

    public void setSearchQuery(String query) {
        searchQuery = query;
    }

    public void setOpenChart(java.util.function.Consumer<com.aresstack.aitrader.domain.WatchlistEntry> handler) {
        openChart = handler;
    }

    public void setOpenOrder(java.util.function.Consumer<com.aresstack.aitrader.domain.WatchlistEntry> handler) {
        openOrder = handler;
    }

    public void showOrderEntry(Node view, com.aresstack.aitrader.domain.WatchlistEntry entry) {
        if (view instanceof OrderPreparationView order) order.openEntry(entry);
    }

    public void showChartEntry(Node view, com.aresstack.aitrader.domain.WatchlistEntry entry) {
        if (view instanceof HistoricalChartView chart) chart.openEntry(entry);
    }

    public Node create(ViewId view) {
        return switch (view) {
            case NEWS -> new LiveNewsView(liveNews, articles, connection);
            case CHART -> new HistoricalChartView(overview, connection);
            case ORDER -> new OrderPreparationView(overview, connection);
            case ORDERBOOK -> new Label("Eigene Orders: Der lesende Datenvertrag ist noch nicht ausreichend bestätigt.");
            case DEPOT -> new PortfolioView(accountData, connection);
            case SEARCH -> new InstrumentSearchView(overview, searchQuery);
            case WATCHLIST -> new WatchlistView(overview,
                    new demo.ui.fx.watchlist.LocalWatchlistStore(java.nio.file.Paths.get(
                            System.getProperty("user.home"), ".ai-trader", "watchlists.xml")), connection, openChart, openOrder);
            default -> new Label(view.getDisplayName() + " – Platzhalter für die nächste Ausbaustufe");
        };
    }

    public void configureOptions(Node view, ContextMenu menu) {
        if (view instanceof LiveNewsView newsView) menu.getItems().addAll(newsView.layoutOptions());
    }

    public void refresh(Node view) {
        if (view instanceof LiveNewsView newsView) newsView.refresh();
    }

    public void release(Node view) {
        if (view instanceof LiveNewsView newsView) newsView.close();
        if (view instanceof InstrumentSearchView searchView) searchView.close();
        if (view instanceof HistoricalChartView chartView) chartView.close();
        if (view instanceof WatchlistView watchlistView) watchlistView.close();
        if (view instanceof OrderPreparationView orderView) orderView.close();
        if (view instanceof PortfolioView portfolioView) portfolioView.close();
    }
}
