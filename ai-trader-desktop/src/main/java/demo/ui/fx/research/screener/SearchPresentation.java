package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import demo.ui.fx.chart.PatternLayer;
import demo.ui.fx.present.ChartPresentation;
import demo.ui.fx.present.Presentable;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** What the chart beside the hits shows, for an advisor to name and point at. */
final class SearchPresentation implements Presentable {
    private static final String CHART = "chart";

    private final SearchView view;

    SearchPresentation(SearchView view) {
        this.view = view;
    }

    private StockFacts stock() {
        HitTable.Row row = view.detail().shown();
        return row == null ? null : row.stock();
    }

    @Override public String heading() {
        return "Chart des ausgewählten Treffers";
    }

    @Override public List<Item> items() {
        StockFacts stock = stock();
        if (stock == null || view.detail().getParent() == null) return List.of();
        List<Item> items = new ArrayList<>();
        items.add(new Item(CHART, "Tageschart von " + stock.name() + ", " + view.detail().chart().range().label() + ", mit 50- und 200-Tage-Linie. "
                + String.join("; ", view.detail().asked())));
        for (PatternMatch match : view.detail().patterns()) items.add(new Item(PatternLayer.id(match), ChartPresentation.describe(match, view.detail().chart().chart().candles())));
        return items;
    }

    @Override public Optional<Spot> show(String id) {
        if (stock() == null) return Optional.empty();
        var chart = view.detail().chart().chart();
        if (CHART.equals(id)) return Optional.of(new Spot(chart, () -> new BoundingBox(0, 0, chart.getWidth(), chart.getHeight())));
        PatternMatch match = view.detail().patterns().stream().filter(one -> PatternLayer.id(one).equals(id)).findFirst().orElse(null);
        if (match == null) return Optional.empty();
        chart.presentPattern(match);
        return Optional.of(new Spot(chart, () -> area(match)));
    }

    private Bounds area(PatternMatch match) {
        return view.detail().chart().chart().patternArea(match);
    }

    @Override public void release() {
        view.detail().chart().chart().presentPattern(null);
    }

    @Override public boolean loading() {
        return view.loading();
    }
}
