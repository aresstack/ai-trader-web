package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap;
import com.aresstack.aitrader.application.briefing.BriefingText;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.research.screener.StockChart;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Screen;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a tile of the map stands for, beside the mouse: the chart of the last three months, what the share did compared with
 * its sector and the market, and the few figures that belong to it.
 */
final class MapPreview implements AutoCloseable {
    private static final double WIDTH = 360, CHART = 150, OFFSET = 18, EDGE = 6;

    private final Popup popup = new Popup();
    private final Label name = new Label(), about = new Label(), price = new Label(), change = new Label(), more = new Label();
    private final StockChart chart = new StockChart("map-preview-chart");
    private final PeriodTable periods = new PeriodTable();
    private final VBox card;
    private String shown;

    MapPreview() {
        name.getStyleClass().add("preview-name");
        name.setMinWidth(0);
        about.getStyleClass().add("caption");
        about.setMinWidth(0);
        price.getStyleClass().add("preview-price");
        for (Label number : List.of(price, change)) number.setMinWidth(Region.USE_PREF_SIZE);
        VBox title = new VBox(0, name, about), numbers = new VBox(0, price, change);
        title.setMinWidth(0);
        numbers.setAlignment(Pos.TOP_RIGHT);
        HBox.setHgrow(title, Priority.ALWAYS);
        chart.range(StockChart.Range.QUARTER);
        chart.setPrefSize(WIDTH, CHART);
        chart.setMinHeight(CHART);
        more.getStyleClass().add("caption");
        more.setWrapText(true);
        more.setMinHeight(Region.USE_PREF_SIZE);
        card = new VBox(6, new HBox(10, title, numbers), chart, periods, more);
        card.getStyleClass().add("map-preview");
        card.setPadding(new Insets(8, 10, 8, 10));
        card.setPrefWidth(WIDTH);
        card.setMaxWidth(WIDTH);
        card.setMouseTransparent(true);
        popup.getContent().add(card);
        popup.setAutoFix(false);
        popup.setHideOnEscape(false);
    }

    boolean showing() {
        return popup.isShowing();
    }

    Node content() {
        return card;
    }

    /** Shows the tile beside this point of the screen; the card never lies under the mouse and never leaves the screen. */
    void show(Node owner, HeatMap map, HeatMap.Cell cell, double screenX, double screenY) {
        SectorTree tree = map.tree();
        MarketFacts facts = tree.facts();
        StockFacts stock = cell.row().stock().orElseThrow();
        if (!(map.hashCode() + cell.key()).equals(shown) || !popup.isShowing()) {
            shown = map.hashCode() + cell.key();
            name.setText(stock.name());
            about.setText(Stream.of(cell.stocks().stream().map(StockFacts::symbol).filter(symbol -> symbol != null && !symbol.isBlank()).collect(Collectors.joining(", ")),
                    stock.industry()).filter(part -> !part.isBlank()).collect(Collectors.joining(" · ")));
            price.setText(ConditionText.value(Measure.PRICE, stock.close(0), stock.currency()));
            double today = cell.row().change(Period.DAY);
            change.setText(Change.percent(today, 2));
            Change.colour(change, today, 2);
            chart.show(stock);
            List<SectorTree.Row> rows = new ArrayList<>(List.of(cell.row()));
            cell.row().sector().flatMap(sector -> tree.find(sector.name())).ifPresent(rows::add);
            rows.add(tree.market());
            periods.show(rows, cell.row(), "Aktie");
            more.setText(more(map, cell, facts, stock));
            more.setManaged(!more.getText().isEmpty());
            more.setVisible(more.isManaged());
        }
        if (!popup.isShowing()) popup.show(owner, screenX + OFFSET, screenY + OFFSET);
        popup.sizeToScene();
        Rectangle2D screen = Screen.getScreensForRectangle(screenX, screenY, 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        boolean right = screenX + OFFSET + popup.getWidth() <= screen.getMaxX() - EDGE;
        popup.setX(right ? screenX + OFFSET : Math.max(screen.getMinX() + EDGE, screenX - OFFSET - popup.getWidth()));
        popup.setY(Math.max(screen.getMinY() + EDGE, Math.min(screenY + OFFSET, screen.getMaxY() - EDGE - popup.getHeight())));
    }

    private static String more(HeatMap map, HeatMap.Cell cell, MarketFacts facts, StockFacts stock) {
        List<String> parts = new ArrayList<>();
        double worth = facts.value(stock, Measure.MARKET_CAP, 0);
        if (!Double.isNaN(worth)) parts.add("Börsenwert " + ConditionText.value(Measure.MARKET_CAP, worth, stock.currency()));
        facts.reports(stock).ifPresent(day -> parts.add("Quartalszahlen " + BriefingText.until(day, facts.today())));
        if (cell.estimated()) parts.add("Größe der Kachel nach dem Handelsumsatz geschätzt");
        return String.join(" · ", parts);
    }

    void hide() {
        popup.hide();
    }

    @Override public void close() {
        popup.hide();
        chart.close();
    }
}
