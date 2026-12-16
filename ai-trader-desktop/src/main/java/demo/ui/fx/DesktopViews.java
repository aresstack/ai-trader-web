package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;

public final class DesktopViews {
    private final MarketOverview overview;
    private final com.aresstack.aitrader.application.LiveNews liveNews;
    private final com.aresstack.aitrader.application.ReadNewsArticle articles;
    private final demo.ui.fx.connection.ConnectionController connection;
    private String searchQuery = "";

    public DesktopViews(MarketOverview overview, com.aresstack.aitrader.application.LiveNews liveNews, com.aresstack.aitrader.application.ReadNewsArticle articles, demo.ui.fx.connection.ConnectionController connection) {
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
            case CHART -> chart();
            case ORDER -> new DemoOrderView(overview);
            case SEARCH, WATCHLIST -> instruments(view == ViewId.SEARCH ? searchQuery : "");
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
    }

    private Node chart() {
        ComboBox<Instrument> selection = instrumentPicker(overview);
        CandleChart chart = new CandleChart();
        selection.valueProperty().addListener((o, previous, next) -> {
            if (next != null) chart.setCandles(overview.candles(next));
        });
        if (selection.getValue() != null) chart.setCandles(overview.candles(selection.getValue()));
        BorderPane pane = new BorderPane(chart);
        pane.setTop(selection);
        return pane;
    }

    private Node instruments(String query) {
        TextField input = new TextField(query);
        ListView<String> list = new ListView<>();
        Runnable refresh = () -> list.getItems().setAll(overview.search(input.getText()).stream()
                .map(i -> i.id() + " | " + i.name() + " | " + i.venue()).toList());
        input.textProperty().addListener((o, old, next) -> refresh.run());
        refresh.run();
        BorderPane pane = new BorderPane(list);
        pane.setTop(input);
        pane.setPadding(new Insets(8));
        return pane;
    }

    static ComboBox<Instrument> instrumentPicker(MarketOverview overview) {
        ComboBox<Instrument> box = new ComboBox<>();
        box.getItems().setAll(overview.search(""));
        box.setConverter(new StringConverter<>() {
            @Override public String toString(Instrument value) {
                return value == null ? "" : value.name() + " · " + value.venue();
            }
            @Override public Instrument fromString(String value) { return null; }
        });
        box.getSelectionModel().selectFirst();
        return box;
    }
}
