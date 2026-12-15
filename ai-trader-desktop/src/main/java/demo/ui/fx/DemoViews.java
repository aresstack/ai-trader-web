package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;

public final class DemoViews {
    private final MarketOverview overview;
    private String searchQuery = "";

    public DemoViews(MarketOverview overview) {
        this.overview = overview;
    }

    public void setSearchQuery(String query) {
        searchQuery = query;
    }

    public Node create(ViewId view) {
        return switch (view) {
            case NEWS -> news();
            case CHART -> chart();
            case ORDER -> new DemoOrderView(overview);
            case SEARCH, WATCHLIST -> instruments(view == ViewId.SEARCH ? searchQuery : "");
            default -> new Label(view.getDisplayName() + " – Platzhalter für die nächste Ausbaustufe");
        };
    }

    private Node news() {
        ListView<String> list = new ListView<>();
        Runnable refresh = () -> list.getItems().setAll(overview.news().stream()
                .map(n -> n.source() + " | " + n.headline()).toList());
        Button reload = new Button("Nachrichten laden");
        reload.setOnAction(event -> refresh.run());
        refresh.run();
        BorderPane pane = new BorderPane(list);
        pane.setTop(reload);
        return pane;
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
