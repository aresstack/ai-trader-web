package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.domain.ChartStyle;
import demo.ui.fx.research.screener.StockChart;
import demo.ui.fx.research.screener.StockChart.Range;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.Clock;
import java.util.List;

/**
 * The selected index or line of business: how many of its companies rise and how many fall, its course where there is room for
 * it, and the companies themselves with the winners of the day first. An index whose companies nobody lists shows its course
 * instead; of a line of business stands beside its name what it is measured by.
 */
final class IndexDetail extends VBox implements AutoCloseable {
    /** The least height for the course above the companies, and for one that stands alone. */
    private static final double BOTH = 330, ALONE = 120;
    /** What the course has beside a long list, and beside a short one; and what stands above the companies. */
    private static final double USUAL = 300, MOST = 520, HEADS = 72;
    private static final String LIST = "Mitglieder als Index-Watchlist anlegen";

    private final Label name = new Label(), note = new Label();
    private final Tooltip about = new Tooltip();
    private final Breadth breadth = new Breadth();
    private final IconButton star = new IconButton(Icons.STAR, LIST);
    /** A greyed out button tells nothing; what stands around it says why. */
    private final StackPane starred = new StackPane(star);
    private final Tooltip why = new Tooltip();
    private final StockChart chart = new StockChart("index-chart");
    private final ChoiceMenu<Range> range = new ChoiceMenu<>("Zeitraum");
    private final ShareTable table;
    private final EmptyState empty = new EmptyState(Icons.SEARCH, "");
    private Quoted shown;
    private String source = "", reason = "";

    IndexDetail(DesktopContext context, Clock clock) {
        getStyleClass().add("index-detail");
        table = ShareTable.members(context, clock);
        table.setPlaceholder(empty);
        name.getStyleClass().add("section-title");
        name.setId("index-members-caption");
        name.setMinWidth(Region.USE_PREF_SIZE);
        about.setWrapText(true);
        about.setMaxWidth(420);
        name.setTooltip(about);
        note.getStyleClass().add("caption");
        note.setMinWidth(0);
        why.setWrapText(true);
        why.setMaxWidth(300);
        Tooltip.install(starred, why);

        FitRow head = new FitRow(6);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(3, 4, 3, 8));
        head.getStyleClass().add("index-head");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        breadth.into(head);
        head.getChildren().addAll(name, note, gap, head.givesWay(breadth, 6), starred);
        head.shrinks(note);

        for (Range one : Range.values()) range.add(one, one.label());
        range.setId("index-range");
        range.setAccessibleText("Zeitraum");
        chart.tools(range);
        chart.setPadding(new Insets(0, 6, 4, 8));
        VBox.setVgrow(table, Priority.ALWAYS);
        getChildren().addAll(head, chart, table);
        setMinSize(0, 0);
        heightProperty().addListener((observable, before, height) -> share());
    }

    ShareTable table() {
        return table;
    }

    StockChart chart() {
        return chart;
    }

    ChoiceMenu<Range> range() {
        return range;
    }

    Breadth breadth() {
        return breadth;
    }

    IconButton star() {
        return star;
    }

    EmptyState empty() {
        return empty;
    }

    Label name() {
        return name;
    }

    /** Null while nothing is selected. */
    Quoted shown() {
        return shown;
    }

    /** What stands beside the name; empty for nothing. */
    String note() {
        return note.getText();
    }

    /**
     * @param index   the selected index
     * @param shares  its companies; empty while nobody knows them
     * @param members what is known about the list of its companies, in a sentence
     */
    void show(IndexRow index, List<ShareRow> shares, String members) {
        source = "";
        reason = members;
        show(index, IndexTable.about(index) + "\n" + members, shares);
    }

    /** @param shares the companies of the line of business */
    void show(BranchRow branch, List<ShareRow> shares) {
        source = branch.note();
        reason = source;
        show(branch, branch.about(), shares);
    }

    /** Nothing is selected. */
    void clear() {
        shown = null;
        setVisible(false);
        table.show(List.of());
    }

    private void show(Quoted next, String told, List<ShareRow> shares) {
        shown = next;
        setVisible(true);
        name.setText(next.name());
        about.setText(told);
        // Candles need the highest and lowest price of a day, which a computed line does not have; a mere line looks like one of the averages.
        chart.chart().setStyle(next instanceof BranchRow branch && branch.computed() ? ChartStyle.MOUNTAIN : ChartStyle.CANDLESTICK);
        chart.show(next.facts());
        table.show(shares);
        breadth.show(shares);
        // A watchlist can be made of an index, whose members comdirect lists, and of nothing else.
        starred.setVisible(next instanceof IndexRow);
        starred.setManaged(next instanceof IndexRow);
        share();
    }

    /** @param reason why no list can be made of the companies right now; empty when one can be */
    void listable(String reason) {
        star.setDisable(!reason.isEmpty());
        why.setText(reason.isEmpty() ? "" : LIST + ": " + reason);
        // Two tooltips at once would hide each other.
        if (reason.isEmpty()) Tooltip.uninstall(starred, why);
        else Tooltip.install(starred, why);
    }

    /** The course needs some height to say anything. The companies come first where there is not enough for both, and leave it what they do not need. */
    private void share() {
        double height = getHeight();
        boolean listed = !table.all().isEmpty(), drawn = shown != null && shown.facts() != null && height >= (listed ? BOTH : ALONE);
        chart.setVisible(drawn);
        chart.setManaged(drawn);
        double list = HEADS + table.all().size() * table.getFixedCellSize();
        double high = Math.max(150, Math.max(Math.min(USUAL, Math.floor(height * 0.42)), Math.min(MOST, height - list)));
        chart.setMinHeight(listed ? high : 90);
        chart.setPrefHeight(high);
        VBox.setVgrow(chart, listed ? Priority.NEVER : Priority.ALWAYS);
        boolean rows = listed || !drawn;
        table.setVisible(rows);
        table.setManaged(rows);
        String text = rows ? source : reason;
        if (text.equals(note.getText())) return;
        note.setText(text);
        note.setTooltip(text.isEmpty() ? null : new Tooltip(text));
    }

    @Override public void close() {
        chart.close();
    }
}
