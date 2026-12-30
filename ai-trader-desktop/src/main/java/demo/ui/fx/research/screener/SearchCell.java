package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.SearchResult;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** A search by name with the number of its hits, and how many of them are new since the trading day before. */
final class SearchCell extends ListCell<StockSearch> {
    private final Function<StockSearch, Optional<SearchResult>> results;
    private final Predicate<StockSearch> firstOwn;
    private final Label name = new Label();
    private final Label fresh = new Label();
    private final Label count = new Label();
    private final HBox line;

    /** @param firstOwn whether the search is the user's first own one, below the line in the list; null without a line */
    SearchCell(Function<StockSearch, Optional<SearchResult>> results, Predicate<StockSearch> firstOwn) {
        this.results = results;
        this.firstOwn = firstOwn;
        name.setMinWidth(0);
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);
        fresh.getStyleClass().add("hit-new");
        fresh.setMinWidth(Region.USE_PREF_SIZE);
        count.getStyleClass().add("search-count");
        count.setMinWidth(Region.USE_PREF_SIZE);
        line = new HBox(6, name, fresh, count);
        line.setAlignment(Pos.CENTER_LEFT);
        setText(null);
        getStyleClass().add("search-cell");
        // The name gives way, never the list: without this a long name would bring a scroll bar. A drop-down can grow.
        if (firstOwn != null) setPrefWidth(0);
    }

    @Override protected void updateItem(StockSearch search, boolean empty) {
        super.updateItem(search, empty);
        getStyleClass().remove("first-own");
        if (empty || search == null) {
            setGraphic(null);
            setTooltip(null);
            return;
        }
        name.setText(search.name());
        Optional<SearchResult> result = results.apply(search);
        int hits = result.map(found -> found.hits().size()).orElse(0);
        long news = result.map(SearchResult::freshHits).orElse(0L);
        count.setText(result.isPresent() ? String.valueOf(hits) : "");
        name.setOpacity(result.isPresent() && hits == 0 ? 0.62 : 1);
        fresh.setText(news + " neu");
        fresh.setVisible(news > 0);
        fresh.setManaged(news > 0);
        if (firstOwn != null && firstOwn.test(search)) getStyleClass().add("first-own");
        setTooltip(tip(search));
        setGraphic(line);
    }

    /** What the search is for and what it asks. */
    static Tooltip tip(StockSearch search) {
        String asks = search.conditions().stream().map(condition -> "•  " + ConditionText.describe(condition)).collect(Collectors.joining("\n"));
        Tooltip tip = new Tooltip(search.purpose().isBlank() ? asks : search.purpose() + "\n\n" + asks);
        tip.setWrapText(true);
        tip.setMaxWidth(380);
        return tip;
    }

    /** As text, for the closed drop-down. */
    static String text(StockSearch search, Optional<SearchResult> result) {
        return search.name() + result.map(found -> "  (" + found.hits().size() + ")").orElse("");
    }
}
