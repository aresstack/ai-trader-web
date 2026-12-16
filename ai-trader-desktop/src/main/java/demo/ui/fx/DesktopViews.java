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
    private String searchQuery = "";

    public DesktopViews(MarketOverview overview, LiveNews liveNews,
                        ReadNewsArticle articles, ConnectionController connection) {
        this.overview = overview;
        this.liveNews = liveNews;
        this.articles = articles;
        this.connection = connection;
    }

    public void setSearchQuery(String query) {
        searchQuery = query;
    }

    public Node create(ViewId view) {
        return switch (view) {
            case NEWS -> new LiveNewsView(liveNews, articles, connection);
            case CHART -> new HistoricalChartView(overview);
            case ORDER -> new DemoOrderView();
            case SEARCH -> new InstrumentSearchView(overview, searchQuery);
            case WATCHLIST -> new Label("Watchlist ist noch nicht verfügbar.");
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
    }
}
