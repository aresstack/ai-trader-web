package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import demo.ui.fx.connection.ConnectionController;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import com.aresstack.aitrader.domain.Instrument;
import java.util.function.Consumer;

public final class DesktopViews {
    private final MarketOverview overview;
    private final LiveNews liveNews;
    private final ReadNewsArticle articles;
    private final ConnectionController connection;
    private final demo.ui.fx.account.AccountOverviewController accountOverview;
    private String searchQuery = "";
    private InstrumentSearchView.Actions searchActions = InstrumentSearchView.Actions.none();

    /** Route search hits to the chart, order and watchlist windows. */
    public void setInstrumentActions(Consumer<Instrument> openChart, Consumer<Instrument> openOrder,
                                     Consumer<Instrument> addToWatchlist) {
        searchActions = new InstrumentSearchView.Actions(openChart, openOrder, addToWatchlist);
    }

    public void showChartInstrument(Node view, Instrument instrument) {
        if (view instanceof HistoricalChartView chart) chart.openInstrument(instrument);
    }

    public void showOrderInstrument(Node view, Instrument instrument) {
        if (view instanceof OrderPreparationView order) order.openInstrument(instrument);
    }

    public void addWatchlistInstrument(Node view, Instrument instrument) {
        if (view instanceof WatchlistView watchlist) watchlist.addInstrument(instrument);
    }
    private java.util.function.Consumer<com.aresstack.aitrader.domain.WatchlistEntry> openOrder = entry -> { };
    private java.util.function.Consumer<com.aresstack.aitrader.domain.WatchlistEntry> openChart = entry -> { };

    public DesktopViews(MarketOverview overview, LiveNews liveNews,
                        ReadNewsArticle articles, ConnectionController connection,
                        demo.ui.fx.account.AccountOverviewController accountOverview) {
        this.overview = overview;
        this.liveNews = liveNews;
        this.articles = articles;
        this.connection = connection;
        this.accountOverview = accountOverview;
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
            case ORDER -> new OrderPreparationView(overview, connection,
                    accountOverview == null ? null : accountOverview.cash());
            case ORDERBOOK -> new Label("Eigene Orders: Der lesende Datenvertrag ist noch nicht ausreichend bestätigt.");
            case DEPOT -> new PortfolioView(accountOverview);
            case SEARCH -> new InstrumentSearchView(overview, searchQuery, searchActions);
            case WATCHLIST -> new WatchlistView(overview,
                    new demo.ui.fx.watchlist.LocalWatchlistStore(dataDirectory().resolve("watchlists.xml")), connection, openChart, openOrder);
            default -> new Label(view.getDisplayName() + " – Platzhalter für die nächste Ausbaustufe");
        };
    }

    /** Resolve the local data directory; the system property supports isolated test runs. */
    static java.nio.file.Path dataDirectory() {
        String configured = System.getProperty("aitrader.home");
        return configured != null && !configured.isBlank() ? java.nio.file.Paths.get(configured)
                : java.nio.file.Paths.get(System.getProperty("user.home"), ".ai-trader");
    }

    public void configureActions(Node view, HBox actions) {
        if (view instanceof InstrumentSearchView searchView) actions.getChildren().addAll(searchView.toolbarActions());
    }

    public void configureOptions(Node view, ContextMenu menu) {
        if (view instanceof LiveNewsView newsView) menu.getItems().addAll(newsView.layoutOptions());
        if (view instanceof HistoricalChartView chartView) menu.getItems().addAll(chartView.optionsMenu());
    }

    public void refresh(Node view) {
        if (view instanceof LiveNewsView newsView) newsView.refresh();
        if (view instanceof InstrumentSearchView searchView) searchView.search();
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
