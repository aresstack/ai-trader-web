package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts.Gap;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The products that fit, one line each with the answers that count: what comes out when the user is right, and what it
 * costs when he is not. Of every kind the best one stands on top, the others open below it; the share itself stands
 * last for comparison.
 */
final class ProductTable extends TreeTableView<ProductRow> {
    /** Up to so many kinds all products are in view; of more kinds only the best one is. */
    private static final int OPEN_KINDS = 2;

    private final TreeItem<ProductRow> root = new TreeItem<>();
    private final List<TreeTableColumn<ProductRow, ?>> columns = new ArrayList<>();
    private final TableColumns layout;
    private final TreeTableColumn<ProductRow, Money> target, bad;
    /** Kinds the user has opened or closed himself. */
    private final Set<ProductFamily> opened = new HashSet<>(), closed = new HashSet<>();
    private Consumer<ProductRow> onSelected = row -> { };
    private Result result;
    private AnswerText words;
    private VolatilityProfile volatility;
    private LocalDate today;
    private boolean filling;
    private String selected = "";

    ProductTable(String name) {
        setId("finder-products");
        getStyleClass().add("finder-products");
        setShowRoot(false);
        setRoot(root);
        root.setExpanded(true);
        TreeTableColumn<ProductRow, String> product = new TreeTableColumn<>("Produkt");
        product.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(name(cell.getValue().getValue())));
        product.setCellFactory(column -> new NameCell());
        target = money("Ziel erreicht", ProductAnswer::atTarget, "Gewinn oder Verlust, wenn die Aktie am Zieltag dein Kursziel erreicht hat, nach Spanne und Gebühren.",
                (words, answer) -> words.target(answer) + share(answer.atTarget()));
        bad = money("Schlechter Fall", ProductAnswer::badCase, "Gewinn oder Verlust, wenn die Aktie zu deinem Stopp läuft und du dort verkaufst. Danach richtet sich die Stückzahl. Ohne Stopp: 10 % in die falsche Richtung.",
                (words, answer) -> words.bad(answer) + share(answer.badCase()));
        TreeTableColumn<ProductRow, Money> quiet = money("Nichts passiert", ProductAnswer::unchanged, "Gewinn oder Verlust, wenn die Aktie am Zieltag noch da steht, wo sie jetzt steht.",
                (words, answer) -> words.quiet(answer) + share(answer.unchanged()));
        TreeTableColumn<ProductRow, BigDecimal> even = figure("Im Plus ab", answer -> answer.breakEven().orElse(null), price -> OpinionText.price(price, currency()),
                "Ab diesem Kurs der Aktie bist du am Zieltag im Plus.", (words, answer) -> words.breakEven(answer).orElse(""));
        TreeTableColumn<ProductRow, Money> day = figure("Je Tag", answer -> answer.lossPerDay().negate(), AnswerText::signed,
                "Was ein Tag kostet oder bringt, an dem nichts passiert: der Zeitwert.", (words, answer) -> words.perDay(answer).orElse(""));
        TreeTableColumn<ProductRow, BigDecimal> barrier = figure("Schwelle", answer -> answer.barrierDistance().orElse(null), distance -> AlertText.percent(distance.doubleValue() * 100),
                "Wie weit der Kurs von der Schwelle weg ist, an der das Produkt endet oder seinen Bonus verliert.", (words, answer) -> words.barrier(answer).orElse(""));
        TreeTableColumn<ProductRow, Money> costs = figure("Kosten", AnswerText::cost, AnswerText::amount, "Was Kaufen und wieder Verkaufen kostet: Spanne und Gebühren.", (words, answer) -> words.costs(answer));
        TreeTableColumn<ProductRow, Money> invested = figure("Einsatz", ProductAnswer::invested, AnswerText::amount, "Was der Kauf kostet. Die Stückzahl ist so gewählt, dass der schlechte Fall höchstens dein Risiko kostet.",
                (words, answer) -> words.purchase(answer));
        TreeTableColumn<ProductRow, VolatilityComparison> dear = new TreeTableColumn<>("Preisurteil");
        dear.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(judged(cell.getValue().getValue())));
        dear.setCellFactory(column -> new FigureCell<>(verdict -> verdict.level().label(), (row, verdict) -> verdict.explanation()));
        dear.setComparator(Comparator.comparing(VolatilityComparison::level));
        TreeTableColumn<ProductRow, String> issuer = text("Emittent", answer -> answer.terms().issuer());
        TreeTableColumn<ProductRow, LocalDate> last = figure("Letzter Tag", answer -> answer.terms().valuationDate() == null ? answer.terms().maturity() : answer.terms().valuationDate(), OpinionText::shortDay,
                "An diesem Tag wird abgerechnet.", (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> ask = figure("Kaufkurs", ProductAnswer::ask, price -> AlertText.price(price, "EUR"), "Was ein Stück jetzt kostet.", (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> bid = figure("Verkaufskurs", ProductAnswer::bid, price -> AlertText.price(price, "EUR"), "Was ein Stück jetzt beim Verkauf bringt.", (words, answer) -> "");
        TreeTableColumn<ProductRow, Double> spread = figure("Spanne", ProductTable::spread, AlertText::percent, "Der Unterschied zwischen Kauf- und Verkaufskurs, gemessen am Kaufkurs.", (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> pieces = figure("Stück", ProductAnswer::quantity, AlertText::number, "Wie viele Stücke zu deinem Einsatz und deinem Risiko passen.", (words, answer) -> words.purchase(answer));
        TreeTableColumn<ProductRow, BigDecimal> leverage = figure("Omega", ProductAnswer::leverage, factor -> one(factor.doubleValue()), null, (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> delta = figure("Delta", answer -> answer.delta().orElse(null), part -> two(part.doubleValue()), null, (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> implied = figure("Implizite Volatilität", answer -> answer.impliedVolatility().orElse(null), part -> AlertText.percent(part.doubleValue() * 100), null,
                (words, answer) -> answer.volatilityCalculated() ? "Aus dem Preis berechnet, die Quelle nennt keine." : "");
        TreeTableColumn<ProductRow, Money> five = money("5 % dagegen", ProductAnswer::against5, "Gewinn oder Verlust, wenn die Aktie bis zum Zieltag 5 % in die falsche Richtung läuft.", (words, answer) -> share(answer.against5()).strip());
        TreeTableColumn<ProductRow, Money> ten = money("10 % dagegen", ProductAnswer::against10, "Gewinn oder Verlust, wenn die Aktie bis zum Zieltag 10 % in die falsche Richtung läuft.", (words, answer) -> share(answer.against10()).strip());
        TreeTableColumn<ProductRow, String> wkn = text("WKN", answer -> answer.terms().product().wkn());
        columns.addAll(List.of(product, target, bad, quiet, even, day, barrier, costs, invested, dear, issuer, last, ask, bid, spread, pieces, leverage, delta, implied, five, ten, wkn));
        getColumns().setAll(columns);
        layout = TableColumns.of(this, name).fills(product, 150).always(target, bad)
                .optional(quiet, even, day, barrier, costs, invested, dear, issuer, last, ask, five, ten, pieces, spread, bid, leverage, delta, implied, wkn)
                .numbers(target, bad, quiet, even, day, barrier, costs, invested, last, ask, bid, spread, pieces, leverage, delta, implied, five, ten)
                .offAtFirst(last, ask, bid, spread, pieces, leverage, delta, implied, five, ten, wkn);
        layout.explain(target, "Gewinn oder Verlust, wenn die Aktie am Zieltag dein Kursziel erreicht hat, nach Spanne und Gebühren.");
        tips.forEach(layout::explain);
        layout.explain(product, "Das Beste jeder Art steht oben, weitere derselben Art klappen darunter auf. Der Haken heißt: passt zu deiner Erwartung und hält die Faustregeln ein.");
        layout.explain(dear, "Ob der Preis mehr oder weniger Schwankung enthält, als die Aktie in den letzten zwölf Monaten meist hatte.");
        layout.explain(issuer, "Der Herausgeber des Produkts.");
        layout.install();
        setRowFactory(table -> new Line());
        setSortPolicy(table -> {
            arrange();
            return true;
        });
        getSelectionModel().selectedItemProperty().addListener((observable, before, item) -> {
            if (filling || item == null || item.getValue() == null) return;
            selected = item.getValue().key();
            onSelected.accept(item.getValue());
        });
    }

    TableColumns layoutOfColumns() {
        return layout;
    }

    void setOnSelected(Consumer<ProductRow> listener) {
        onSelected = listener;
    }

    Optional<ProductRow> selectedRow() {
        TreeItem<ProductRow> item = getSelectionModel().getSelectedItem();
        return item == null ? Optional.empty() : Optional.ofNullable(item.getValue());
    }

    /** All lines in view, from top to bottom. */
    List<ProductRow> lines() {
        List<ProductRow> lines = new ArrayList<>();
        for (int i = 0; i < getExpandedItemCount(); i++) lines.add(getTreeItem(i).getValue());
        return lines;
    }

    // ── What it shows ───────────────────────────────────────────

    /** Takes over a result; what is selected and opened stays so. */
    void show(Result next, LocalDate day) {
        result = next;
        today = day;
        words = AnswerText.of(next, day).orElse(null);
        fill();
    }

    /** The usual fluctuation of the share, to judge what the products count on. */
    void judge(VolatilityProfile profile) {
        volatility = profile;
        refresh();
        layout.refresh();
    }

    void clear() {
        result = null;
        selected = "";
        opened.clear();
        closed.clear();
        filling = true;
        root.getChildren().clear();
        filling = false;
    }

    private void fill() {
        filling = true;
        List<TreeItem<ProductRow>> kinds = new ArrayList<>();
        boolean few = result.products().values().stream().filter(products -> !products.isEmpty()).count() <= OPEN_KINDS;
        for (Map.Entry<ProductFamily, List<FittingProduct>> entry : result.products().entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            ProductFamily family = entry.getKey();
            TreeItem<ProductRow> best = new TreeItem<>(ProductRow.of(entry.getValue().getFirst()));
            entry.getValue().stream().skip(1).forEach(other -> best.getChildren().add(new TreeItem<>(ProductRow.of(other))));
            best.setExpanded(opened.contains(family) || few && !closed.contains(family));
            best.expandedProperty().addListener((observable, before, open) -> {
                if (filling) return;
                (open ? opened : closed).add(family);
                (open ? closed : opened).remove(family);
            });
            kinds.add(best);
        }
        for (Gap gap : result.gaps()) if (result.of(gap.family()).isEmpty()) kinds.add(new TreeItem<>(ProductRow.missing(gap.family(), gap.reason())));
        if (result.share() != null) kinds.add(new TreeItem<>(ProductRow.of(result.share())));
        root.getChildren().setAll(kinds);
        arrange();
        TreeItem<ProductRow> again = find(selected).or(() -> result.best().or(() -> result.bestOfEach().stream().findFirst()).flatMap(best -> find(ProductRow.of(best).key()))).orElse(null);
        filling = false;
        if (again == null) {
            getSelectionModel().clearSelection();
            return;
        }
        // Unlike a choice of the user the one made here follows the best product.
        String chosen = selected;
        getSelectionModel().select(again);
        selected = chosen;
        onSelected.accept(again.getValue());
    }

    private Optional<TreeItem<ProductRow>> find(String key) {
        if (key.isEmpty()) return Optional.empty();
        for (TreeItem<ProductRow> kind : root.getChildren()) {
            if (kind.getValue().key().equals(key)) return Optional.of(kind);
            for (TreeItem<ProductRow> other : kind.getChildren()) if (other.getValue().key().equals(key)) return Optional.of(other);
        }
        return Optional.empty();
    }

    /** Sorts as the user wants it; gaps and the share stay at the end, and lines without a figure below those with one. */
    private void arrange() {
        if (result == null) return;
        Comparator<TreeItem<ProductRow>> order = Comparator.comparingInt(item -> item.getValue().product() == null ? 1 : item.getValue().family() == ProductFamily.SHARE ? 2 : 0);
        List<ProductFamily> families = new ArrayList<>(result.products().keySet());
        Comparator<TreeItem<ProductRow>> kinds = Comparator.comparingInt(item -> families.indexOf(item.getValue().family()));
        Comparator<TreeItem<ProductRow>> wanted = null;
        for (TreeTableColumn<ProductRow, ?> column : getSortOrder()) wanted = wanted == null ? sorting(column) : wanted.thenComparing(sorting(column));
        List<TreeItem<ProductRow>> top = new ArrayList<>(root.getChildren());
        top.sort(order.thenComparing(wanted == null ? kinds : wanted.thenComparing(kinds)));
        if (!top.equals(root.getChildren())) root.getChildren().setAll(top);
        for (TreeItem<ProductRow> kind : top) {
            List<TreeItem<ProductRow>> below = new ArrayList<>(kind.getChildren());
            List<FittingProduct> found = result.of(kind.getValue().family());
            Comparator<TreeItem<ProductRow>> best = Comparator.comparingInt(item -> found.indexOf(item.getValue().product()));
            below.sort(wanted == null ? best : wanted.thenComparing(best));
            if (!below.equals(kind.getChildren())) kind.getChildren().setAll(below);
        }
    }

    private static <T> Comparator<TreeItem<ProductRow>> sorting(TreeTableColumn<ProductRow, T> column) {
        int direction = column.getSortType() == TreeTableColumn.SortType.DESCENDING ? -1 : 1;
        return (one, other) -> {
            T first = column.getCellData(one), second = column.getCellData(other);
            if (first == null || second == null) return first == second ? 0 : first == null ? 1 : -1;
            return direction * column.getComparator().compare(first, second);
        };
    }

    // ── Columns ─────────────────────────────────────────────────

    private interface Story {
        String of(AnswerText words, ProductAnswer answer);
    }

    private final Map<TreeTableColumn<ProductRow, ?>, String> tips = new java.util.LinkedHashMap<>();

    private <T> TreeTableColumn<ProductRow, T> figure(String title, Function<ProductAnswer, T> value, Function<T, String> text, String explanation, Story story) {
        TreeTableColumn<ProductRow, T> column = new TreeTableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getValue() == null ? null : cell.getValue().getValue().answer(value).orElse(null)));
        column.setCellFactory(created -> new FigureCell<>(text, (row, figure) -> words == null ? "" : story.of(words, row.product().answer())));
        // The best figure first: that is what somebody clicks for.
        column.setSortType(TreeTableColumn.SortType.DESCENDING);
        if (explanation != null) tips.put(column, explanation);
        return column;
    }

    private TreeTableColumn<ProductRow, Money> money(String title, Function<ProductAnswer, Outcome> outcome, String explanation, Story story) {
        return figure(title, answer -> outcome.apply(answer).result(), AnswerText::signed, explanation, story);
    }

    private TreeTableColumn<ProductRow, String> text(String title, Function<ProductAnswer, String> value) {
        TreeTableColumn<ProductRow, String> column = new TreeTableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getValue() == null ? null : cell.getValue().getValue().answer(value).filter(text -> !text.isBlank()).orElse(null)));
        column.setCellFactory(created -> new FigureCell<>(Function.identity(), (row, figure) -> ""));
        return column;
    }

    private VolatilityComparison judged(ProductRow row) {
        if (volatility == null || row == null || !row.buyable()) return null;
        ProductAnswer answer = row.product().answer();
        LocalDate end = answer.terms().valuationDate();
        if (end == null || answer.impliedVolatility().isEmpty()) return null;
        return volatility.compare(answer.impliedVolatility().get().doubleValue(), (int) java.time.temporal.ChronoUnit.DAYS.between(today, end)).orElse(null);
    }

    private String currency() {
        return result == null ? "" : result.currency();
    }

    private static Double spread(ProductAnswer answer) {
        if (answer.ask() == null || answer.bid() == null || answer.ask().signum() <= 0) return null;
        return answer.ask().subtract(answer.bid()).doubleValue() / answer.ask().doubleValue() * 100;
    }

    /** ", das sind +65 % vom Einsatz". */
    private static String share(Outcome outcome) {
        return " Das sind " + AlertText.signedPercent(outcome.percent().doubleValue() * 100) + " vom Einsatz.";
    }

    private static String one(double value) {
        return String.format(java.util.Locale.GERMANY, "%.1f", value);
    }

    private static String two(double value) {
        return String.format(java.util.Locale.GERMANY, "%.2f", value);
    }

    private static String name(ProductRow row) {
        if (row == null) return "";
        if (row.product() == null) return row.family().plural();
        return row.family() == ProductFamily.SHARE ? "Die Aktie selbst" : row.product().product().label();
    }

    private String story(ProductRow row) {
        if (row.product() == null) return row.missing();
        if (words == null) return "";
        List<String> doubts = words.doubts(row.product());
        return words.story(row.product()) + (doubts.isEmpty() ? "" : "\n\nWas dagegen spricht:\n– " + String.join("\n– ", doubts));
    }

    // ── Cells ───────────────────────────────────────────────────

    private final class Line extends TreeTableRow<ProductRow> {
        @Override protected void updateItem(ProductRow row, boolean empty) {
            super.updateItem(row, empty);
            getStyleClass().removeAll("unfit", "missing", "share-itself");
            if (empty || row == null) {
                setTooltip(null);
                return;
            }
            if (row.product() == null) getStyleClass().add("missing");
            else if (row.family() == ProductFamily.SHARE) getStyleClass().add("share-itself");
            else if (!row.product().answer().suitable()) getStyleClass().add("unfit");
            setTooltip(tip(story(row)));
        }
    }

    /** What the product is; a tick when nothing speaks against it, otherwise a mark that says what does. */
    private final class NameCell extends TreeTableCell<ProductRow, String> {
        private final Node good = Icons.of(Icons.CHECK, 12), doubtful = Icons.of(Icons.ALERT, 12);

        NameCell() {
            good.getStyleClass().add("good");
            doubtful.getStyleClass().add("doubtful");
            setGraphicTextGap(5);
        }

        @Override protected void updateItem(String name, boolean empty) {
            super.updateItem(name, empty);
            ProductRow row = empty ? null : getTableRow() == null ? null : getTableRow().getItem();
            setText(empty ? null : name);
            setGraphic(row == null || !row.buyable() ? null : row.product().recommended() ? good : doubtful);
        }
    }

    private interface CellTip<T> {
        String of(ProductRow row, T figure);
    }

    private final class FigureCell<T> extends TreeTableCell<ProductRow, T> {
        private final Function<T, String> text;
        private final CellTip<T> tip;

        FigureCell(Function<T, String> text, CellTip<T> tip) {
            this.text = text;
            this.tip = tip;
        }

        @Override protected void updateItem(T figure, boolean empty) {
            super.updateItem(figure, empty);
            setText(empty || figure == null ? null : text.apply(figure));
            ProductRow row = empty || getTableRow() == null ? null : getTableRow().getItem();
            String said = figure == null || row == null || row.product() == null ? "" : tip.of(row, figure);
            setTooltip(said == null || said.isEmpty() ? null : tip(said));
        }
    }

    private static Tooltip tip(String text) {
        if (text.isEmpty()) return null;
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(420);
        return tip;
    }
}
