package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Everything about one fall beside the list: why, what it is made of, the chart, what followed similar falls, what
 * speaks for and against an entry, where it would be, and the warrant that fits. Whatever arrives later is filled in
 * where it belongs; nothing jumps away while it does.
 */
final class PullbackDetail extends StackPane implements AutoCloseable {
    private final PullbackDesk desk;
    private final DetailHead head;
    private final CauseBox causes;
    private final FallChart chart = new FallChart();
    private final PartBars bars = new PartBars();
    private final VBox parts = new VBox(4, PullbackUi.title("Woraus der Rückgang besteht"), bars);
    private final AfterBox after = new AfterBox();
    private final PointsBox points = new PointsBox();
    private final PlanBox plan;
    private final ProductBox product;
    private final DetailColumns columns = new DetailColumns();
    private final ScrollPane scroll = new ScrollPane();
    private final EmptyState empty = new EmptyState(Icons.PULLBACK, "");
    private final BankLogin login;
    private String isin = "";
    private PullbackCase shown;
    /** What is missing as long as nobody is logged in; null when that is not the reason. */
    private String awaited;

    PullbackDetail(PullbackDesk desk, BankLogin login, ReasonWords words, CauseBox.Reader reader, DetailHead.Acts acts, ProductBox.Acts products) {
        this.desk = desk;
        this.login = login;
        setId("pullback-detail");
        getStyleClass().add("pullback-detail");
        head = new DetailHead(acts);
        causes = new CauseBox(words, reader);
        plan = new PlanBox(desk.services().find(AlertDesk.class));
        product = new ProductBox(desk, products);
        chart.setNaming(causes::naming);
        chart.setOnReport(causes::point);
        columns.getStyleClass().add("detail-parts");
        columns.left(causes).left(chart).right(parts).left(after).right(points).right(plan).right(product).grows(chart);
        VBox page = new VBox(head, columns);
        VBox.setVgrow(columns, Priority.ALWAYS);
        page.getStyleClass().add("detail-page");
        page.setFillWidth(true);
        scroll.setId("pullback-detail-scroll");
        scroll.getStyleClass().add("detail-scroll");
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setContent(page);
        scroll.setFocusTraversable(false);
        getChildren().addAll(scroll, empty);
        setMinSize(0, 0);
        empty.setVisible(false);
    }

    /** What to offer at a right click, with the price under the pointer when it was in the chart. */
    void setOnMenu(BiConsumer<BigDecimal, ContextMenuEvent> menu) {
        chart.setOnContextMenuRequested(event -> {
            menu.accept(chart.priceAt(event.getY()).orElse(null), event);
            event.consume();
        });
        scroll.setOnContextMenuRequested(event -> {
            menu.accept(null, event);
            event.consume();
        });
    }

    /** What the list knows about the fall, at once; the rest follows with {@link #show}. */
    void begin(Pullback row) {
        boolean another = !row.isin().equals(isin);
        isin = row.isin();
        shown = null;
        awaited = null;
        PullbackUi.show(empty, false);
        PullbackUi.show(scroll, true);
        if (another) {
            head.clear();
            scroll.setVvalue(0);
            chart.clear("");
            product.clear();
        }
        fill(row);
        PullbackUi.show(points, false);
        PullbackUi.show(plan, false);
    }

    /** Until something is known, only this stands here: the name of a stock nobody listed, or what is being done. */
    void wait(String name) {
        isin = "";
        shown = null;
        awaited = null;
        product.clear();
        PullbackUi.show(scroll, false);
        PullbackUi.show(empty, true);
        empty.loading(name).reason("").action(null, null);
    }

    void nothing(String reason) {
        shown = null;
        awaited = null;
        product.clear();
        PullbackUi.show(scroll, false);
        PullbackUi.show(empty, true);
        empty.show(Icons.PULLBACK, reason).reason("").action(null, null);
    }

    /** The same while nobody is logged in: the login brings what is missing. */
    void nothingYet(String reason) {
        nothing(reason);
        awaited = reason;
        login.offer(empty, reason);
    }

    /** What is said here as long as nobody is logged in; empty when the login would change nothing. */
    Optional<String> awaited() {
        return Optional.ofNullable(awaited);
    }

    void show(PullbackCase found) {
        awaited = null;
        PullbackUi.show(empty, false);
        PullbackUi.show(scroll, true);
        isin = found.pullback().isin();
        shown = found;
        fill(found.pullback());
        head.show(found.changes());
        chart.show(found, causes.numbered());
        points.show(found.pullback().noLoss() ? List.of() : found.points());
        plan.show(found.pullback(), found.plan());
        product.show(found);
    }

    /** What the row and the whole case have in common. */
    private void fill(Pullback pullback) {
        head.show(pullback);
        causes.show(pullback);
        PullbackUi.show(causes, pullback.drop().fell() && !pullback.noLoss() || !pullback.finding().causes().isEmpty());
        bars.show(pullback.parts(), pullback.adjustment());
        PullbackUi.show(parts, !bars.empty());
        after.show(pullback.noLoss() ? null : pullback.cases(), desk.product());
    }

    /** A mark the user set, before the radar has told it. */
    void remark(Pullback row) {
        if (row.isin().equals(isin)) head.show(row);
    }

    PullbackCase shown() {
        return shown;
    }

    void reword() {
        causes.reword();
    }

    FallChart chart() {
        return chart;
    }

    ProductBox product() {
        return product;
    }

    Presentable presentation() {
        return chart.presentation();
    }

    /** "NVIDIA −8,4 %", for a title. */
    static String title(Pullback pullback) {
        return pullback.stock().name() + " " + PullbackText.percent(pullback.drop().percent());
    }

    @Override public void close() {
        chart.close();
        plan.close();
        product.close();
    }
}
