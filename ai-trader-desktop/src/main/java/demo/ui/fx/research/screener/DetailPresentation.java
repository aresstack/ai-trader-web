package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import demo.ui.fx.chart.PatternLayer;
import demo.ui.fx.present.ChartPresentation;
import demo.ui.fx.present.Presentable;
import javafx.geometry.BoundingBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** What the chart of a {@link StockDetail} shows, for an advisor to name and point at. */
public final class DetailPresentation implements Presentable {
    private static final String CHART = "chart";

    private final StockDetail detail;
    private final String heading;
    private final BooleanSupplier loading;

    /** @param loading whether the window is still waiting for its market */
    public DetailPresentation(StockDetail detail, String heading, BooleanSupplier loading) {
        this.detail = detail;
        this.heading = heading;
        this.loading = loading;
    }

    @Override public String heading() {
        return heading;
    }

    @Override public List<Item> items() {
        StockFacts stock = detail.shown();
        if (stock == null || detail.getParent() == null) return List.of();
        List<Item> items = new ArrayList<>();
        String asked = String.join("; ", detail.asked());
        items.add(new Item(CHART, "Tageschart von " + stock.name() + ", " + detail.chart().range().label() + ", mit 50- und 200-Tage-Linie."
                + (asked.isEmpty() ? "" : " " + asked)));
        for (PatternMatch match : detail.patterns()) items.add(new Item(PatternLayer.id(match), ChartPresentation.describe(match, detail.chart().chart().candles())));
        return items;
    }

    @Override public Optional<Spot> show(String id) {
        if (detail.shown() == null) return Optional.empty();
        var chart = detail.chart().chart();
        if (CHART.equals(id)) return Optional.of(new Spot(chart, () -> new BoundingBox(0, 0, chart.getWidth(), chart.getHeight())));
        PatternMatch match = detail.patterns().stream().filter(one -> PatternLayer.id(one).equals(id)).findFirst().orElse(null);
        if (match == null) return Optional.empty();
        chart.presentPattern(match);
        return Optional.of(new Spot(chart, () -> chart.patternArea(match)));
    }

    @Override public void release() {
        detail.chart().chart().presentPattern(null);
    }

    @Override public boolean loading() {
        return loading.getAsBoolean();
    }
}
