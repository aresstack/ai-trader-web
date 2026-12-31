package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts.Gap;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.application.finder.PriceVerdict;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductNames;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CellTip;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.TextWidths;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import javafx.scene.text.Font;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The products that fit, one line each with the answers that count: what comes out when the user is right, and what it
 * costs when he is not. Of every kind the best one stands on top and the others open below it; of a single kind it is
 * a plain list. The share itself stands last for comparison.
 */
final class ProductTable extends TreeTableView<ProductRow> {
    /** Up to so many kinds the next best ones are in view as well; of more kinds only the best one is. */
    private static final int OPEN_KINDS = 2;
    /** So many of a kind are in view before the rest is offered in one line: a choice, not a catalogue. */
    private static final int NEAR = 3;
    /** Room in which the name of every product can be read. */
    private static final double NAME_WIDTH = 300;
    private static final Font NAME_FONT = Font.font("Segoe UI", 12);
    private static final double RING_WIDTH = 24;

    private final TreeItem<ProductRow> root = new TreeItem<>();
    private final List<TreeTableColumn<ProductRow, ?>> columns = new ArrayList<>();
    private final TableColumns layout;
    private final CellTip cellTips = new CellTip();
    private final TreeTableColumn<ProductRow, BigDecimal> barrier;
    /** The lines by their product, so that what is selected, opened and scrolled to stays when new prices come in. */
    private final Map<String, TreeItem<ProductRow>> items = new HashMap<>();
    /** Kinds the user has opened or closed himself. */
    private final Set<ProductFamily> opened = new HashSet<>(), closed = new HashSet<>();
    /** What tells products apart that are called the same, by their number. */
    private final Map<String, String> apart = new HashMap<>();
    private Consumer<ProductRow> onSelected = row -> { };
    private Rings rings = row -> null;
    private Result result;
    private AnswerText words;
    private VolatilityProfile volatility;
    private LocalDate today;
    private boolean filling, barriers = true, barrierWanted;
    private String selected = "";
    private ProductRow former;

    /**
     * What the ring behind a product says: whether it is in the picture, in which colour, and what a click does.
     *
     * @param slot    number of its colour; negative while it is not in the picture
     * @param held    it stays there when another product is chosen
     * @param refusal why it cannot be taken into the picture now; empty when it can
     */
    record Ring(int slot, boolean held, String refusal, Runnable press) {
    }

    interface Rings {
        /** Null for a line without a ring. */
        Ring of(ProductRow row);
    }

    ProductTable(String name) {
        setId("finder-products");
        getStyleClass().add("finder-products");
        setShowRoot(false);
        setRoot(root);
        root.setExpanded(true);
        TreeTableColumn<ProductRow, String> product = new TreeTableColumn<>("Produkt");
        product.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(name(cell.getValue())));
        product.setCellFactory(column -> new NameCell());
        TreeTableColumn<ProductRow, Money> target = money(Question.TARGET, ProductAnswer::atTarget, (words, answer) -> words.target(answer) + share(answer.atTarget()));
        TreeTableColumn<ProductRow, Money> bad = money(Question.BAD, ProductAnswer::badCase, (words, answer) -> words.bad(answer) + share(answer.badCase()));
        TreeTableColumn<ProductRow, Money> quiet = money(Question.QUIET, ProductAnswer::unchanged, (words, answer) -> words.quiet(answer) + share(answer.unchanged()));
        TreeTableColumn<ProductRow, BigDecimal> even = figure(Question.EVEN, answer -> answer.breakEven().orElse(null), price -> OpinionText.price(price, unit()),
                (words, answer) -> words.breakEven(answer).orElse(""));
        TreeTableColumn<ProductRow, Money> day = figure(Question.DAY, answer -> answer.lossPerDay().negate(), AnswerText::signed,
                (words, answer) -> words.perDay(answer).orElse(""));
        barrier = figure(Question.BARRIER, answer -> answer.barrierDistance().orElse(null), distance -> AlertText.percent(distance.doubleValue() * 100),
                (words, answer) -> words.barrier(answer).orElse(""));
        TreeTableColumn<ProductRow, Money> costs = figure(Question.COSTS, AnswerText::cost, AnswerText::amount, (words, answer) -> words.costs(answer));
        TreeTableColumn<ProductRow, Money> invested = figure(Question.INVESTED, ProductAnswer::invested, AnswerText::amount, (words, answer) -> words.purchase(answer));
        TreeTableColumn<ProductRow, PriceVerdict> dear = new TreeTableColumn<>(Question.DEAR.label());
        dear.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(judged(cell.getValue().getValue())));
        dear.setCellFactory(column -> new FigureCell<>(PriceVerdict::label, (row, verdict) -> verdict.explanation()));
        dear.setComparator(Comparator.comparing(PriceVerdict::level));
        TreeTableColumn<ProductRow, String> issuer = text(Question.ISSUER.label(), answer -> answer.terms().issuer());
        TreeTableColumn<ProductRow, LocalDate> last = figure(Question.LAST, answer -> answer.terms().valuationDate() == null ? answer.terms().maturity() : answer.terms().valuationDate(), OpinionText::shortDay,
                (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> ask = figure("Kaufkurs", ProductAnswer::ask, price -> AlertText.price(price, "EUR"), "Was ein Stück jetzt kostet.", (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> bid = figure("Verkaufskurs", ProductAnswer::bid, price -> AlertText.price(price, "EUR"), "Was ein Stück jetzt beim Verkauf bringt.", (words, answer) -> "");
        TreeTableColumn<ProductRow, Double> spread = figure("Spanne", ProductTable::spread, AlertText::percent, "Der Unterschied zwischen Kauf- und Verkaufskurs, gemessen am Kaufkurs.", (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> pieces = figure("Stück", ProductAnswer::quantity, AlertText::number, "Wie viele Stücke zu deinem Einsatz und deinem Risiko passen.", (words, answer) -> words.purchase(answer));
        TreeTableColumn<ProductRow, BigDecimal> leverage = figure("Omega", ProductAnswer::leverage, factor -> one(factor.doubleValue()), null, (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> delta = figure("Delta", answer -> answer.delta().orElse(null), part -> two(part.doubleValue()), null, (words, answer) -> "");
        TreeTableColumn<ProductRow, BigDecimal> implied = figure("Implizite Volatilität", answer -> answer.impliedVolatility().orElse(null), part -> AlertText.percent(part.doubleValue() * 100), null,
                (words, answer) -> answer.volatilityCalculated() ? "Aus dem Preis berechnet, die Quelle nennt keine." : "");
        TreeTableColumn<ProductRow, Money> five = money(Question.AGAINST_5, ProductAnswer::against5, (words, answer) -> share(answer.against5()).strip());
        TreeTableColumn<ProductRow, Money> ten = money(Question.AGAINST_10, ProductAnswer::against10, (words, answer) -> share(answer.against10()).strip());
        TreeTableColumn<ProductRow, String> wkn = text("WKN", answer -> answer.terms().product().wkn());
        TreeTableColumn<ProductRow, String> inPicture = new TreeTableColumn<>("");
        inPicture.setId("in-picture");
        inPicture.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(""));
        inPicture.setCellFactory(column -> new RingCell());
        inPicture.setSortable(false);
        inPicture.setReorderable(false);
        inPicture.setMinWidth(RING_WIDTH);
        inPicture.setMaxWidth(RING_WIDTH);
        inPicture.setPrefWidth(RING_WIDTH);
        columns.addAll(List.of(product, target, bad, quiet, even, day, barrier, costs, invested, dear, issuer, last, ask, bid, spread, pieces, leverage, delta, implied, five, ten, wkn, inPicture));
        getColumns().setAll(columns);
        layout = TableColumns.of(this, name).fills(product, NAME_WIDTH).always(target, bad)
                .optional(inPicture, quiet, even, day, barrier, costs, invested, dear, issuer, last, ask, five, ten, pieces, spread, bid, leverage, delta, implied, wkn)
                .numbers(target, bad, quiet, even, day, barrier, costs, invested, last, ask, bid, spread, pieces, leverage, delta, implied, five, ten)
                .offAtFirst(last, ask, bid, spread, pieces, leverage, delta, implied, five, ten, wkn);
        tips.forEach(layout::explain);
        layout.explain(product, "Das Beste jeder Art steht oben, weitere derselben Art klappen darunter auf. Der Haken heißt: passt zu deiner Erwartung und hält die Faustregeln ein.");
        layout.explain(dear, Question.DEAR.explanation());
        layout.explain(issuer, Question.ISSUER.explanation());
        layout.explain(inPicture, "Hält ein Produkt im Auszahlungsbild fest. So stehen dort bis zu fünf nebeneinander.");
        layout.install();
        Confidential.stake(invested);
        Confidential.stake(pieces);
        barrierWanted = layout.isWanted(barrier);
        layout.onUserChange(() -> {
            // Only what the user says counts, not that the column was away while no product had a barrier.
            if (layout.isWanted(barrier) != (barrierWanted && barriers)) barrierWanted = layout.isWanted(barrier);
        });
        setRowFactory(table -> new Line());
        setSortPolicy(table -> {
            if (result != null) {
                arrange();
                Platform.runLater(this::reselect);
            }
            return true;
        });
        getSelectionModel().selectedItemProperty().addListener((observable, before, item) -> {
            if (filling || item == null || item.getValue() == null) return;
            ProductRow row = item.getValue();
            if (row.more() > 0) {
                int at = getSelectionModel().getSelectedIndex();
                Platform.runLater(() -> showAll(row.family(), at));
                return;
            }
            selected = row.key();
            onSelected.accept(row);
        });
    }

    /** The rest of a kind instead of the line that offers it. */
    private void showAll(ProductFamily family, int at) {
        if (result == null || !opened.add(family)) return;
        deselect();
        arrange();
        TreeItem<ProductRow> first = getTreeItem(at);
        if (first == null || first.getValue().product() == null) return;
        selected = first.getValue().key();
        reselect();
    }

    TableColumns layoutOfColumns() {
        return layout;
    }

    void setOnSelected(Consumer<ProductRow> listener) {
        onSelected = listener;
    }

    /** Who knows which products are in the picture; after a change there call {@link #ringsChanged}. */
    void setRings(Rings next) {
        rings = next;
    }

    void ringsChanged() {
        for (Node cell : lookupAll(".ring-cell")) if (cell instanceof RingCell ring) ring.look();
    }

    /** Chooses a product as a click on its line does; false when it is not in the list. */
    boolean choose(String key) {
        TreeItem<ProductRow> item = find(key).orElse(null);
        if (item == null) return false;
        if (item.getParent() != root) item.getParent().setExpanded(true);
        getSelectionModel().select(item);
        scrollTo(getRow(item));
        return true;
    }

    /** What the user has chosen himself; empty while the best product is shown. */
    String userChoice() {
        return selected;
    }

    /** The product that is chosen as soon as it is found. */
    void prefer(String key) {
        selected = key;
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
        next.products().values().forEach(this::tellApart);
        fill();
    }

    /** Several issuers offer the same warrant; then the issuer belongs to its name, or its number when even he is the same. */
    private void tellApart(List<FittingProduct> products) {
        Map<String, List<FittingProduct>> same = new HashMap<>();
        for (FittingProduct product : products) same.computeIfAbsent(ProductNames.brief(product.answer().terms()).whole(), name -> new ArrayList<>()).add(product);
        for (List<FittingProduct> twins : same.values()) {
            Set<String> issuers = new HashSet<>();
            twins.forEach(product -> issuers.add(product.answer().terms().issuer()));
            for (FittingProduct product : twins) {
                String more = twins.size() == 1 ? "" : issuers.size() == twins.size() && !issuers.contains("") ? product.answer().terms().issuer() : product.product().wkn();
                apart.put(product.product().key(), more);
            }
        }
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
        apart.clear();
        deselect();
        filling = true;
        root.getChildren().clear();
        items.clear();
        filling = false;
    }

    /** The product the others are to replace stands first, however the list is sorted; null for none. */
    void former(ProductRow row) {
        if (Objects.equals(former, row)) return;
        former = row;
        if (result != null) rearrange();
    }

    private void fill() {
        barriers = result.all().stream().anyMatch(product -> product.answer().barrierDistance().isPresent());
        layout.show(barrier, barriers && barrierWanted);
        rearrange();
    }

    /**
     * Puts the lines in order and selects again what was selected. The table stumbles over a selected line that is
     * taken out of it, so nothing is selected meanwhile.
     */
    private void rearrange() {
        deselect();
        arrange();
        reselect();
    }

    private void deselect() {
        filling = true;
        getSelectionModel().clearSelection();
        filling = false;
    }

    /** Puts the lines in order: as the user sorted them, otherwise the best first; gaps and the share stay at the end. */
    private void arrange() {
        filling = true;
        int kinds = result.request().families().size();
        List<TreeItem<ProductRow>> top = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Map.Entry<ProductFamily, List<FittingProduct>> entry : result.products().entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            ProductFamily family = entry.getKey();
            List<TreeItem<ProductRow>> found = sorted(entry.getValue().stream().map(product -> item(ProductRow.of(product), used)).toList());
            if (kinds == 1) {
                found.forEach(item -> below(item, List.of()));
                top.addAll(found);
                continue;
            }
            boolean few = kinds <= OPEN_KINDS, all = !few || opened.contains(family) || found.size() <= NEAR + 1;
            List<TreeItem<ProductRow>> others = new ArrayList<>(found.subList(1, all ? found.size() : NEAR));
            // What the user has chosen stays in view when new prices put others in front of it.
            if (!all) found.stream().skip(NEAR).filter(item -> item.getValue().key().equals(selected)).findFirst().ifPresent(others::add);
            others.forEach(item -> below(item, List.of()));
            int rest = found.size() - 1 - others.size();
            if (rest > 0) others.add(item(ProductRow.more(family, rest), used));
            TreeItem<ProductRow> best = found.getFirst();
            below(best, others);
            best.setExpanded(opened.contains(family) || few && !closed.contains(family));
            top.add(best);
        }
        if (kinds > 1) top = sorted(top);
        for (Gap gap : result.gaps()) if (result.of(gap.family()).isEmpty()) top.add(item(ProductRow.missing(gap.family(), gap.reason()), used));
        if (result.share() != null) top.add(item(ProductRow.of(result.share()), used));
        if (former != null) top.addFirst(item(former, used));
        if (!top.equals(root.getChildren())) root.getChildren().setAll(top);
        items.keySet().retainAll(used);
        filling = false;
    }

    private static void below(TreeItem<ProductRow> item, List<TreeItem<ProductRow>> others) {
        if (!others.equals(item.getChildren())) item.getChildren().setAll(others);
    }

    /** The line of a product, the same one as before when it was there already. */
    private TreeItem<ProductRow> item(ProductRow row, Set<String> used) {
        used.add(row.key());
        TreeItem<ProductRow> item = items.computeIfAbsent(row.key(), key -> {
            TreeItem<ProductRow> created = new TreeItem<>(row);
            created.expandedProperty().addListener((observable, before, open) -> {
                if (filling) return;
                ProductFamily family = created.getValue().family();
                boolean few = result != null && result.request().families().size() <= OPEN_KINDS;
                if (open) closed.remove(family);
                else closed.add(family);
                if (open && !few) opened.add(family);
                if (!open) opened.remove(family);
            });
            return created;
        });
        if (!row.equals(item.getValue())) item.setValue(row);
        return item;
    }

    /** Selects what the user chose; while he has not chosen anything, the best product. */
    private void reselect() {
        if (result == null) return;
        TreeItem<ProductRow> again = find(selected).or(() -> result.best().or(() -> result.bestOfEach().stream().findFirst()).flatMap(best -> find(ProductRow.of(best).key())))
                .or(() -> root.getChildren().stream().filter(item -> item.getValue().buyable() && item.getValue().former() == null).findFirst()).orElse(null);
        filling = true;
        if (again == null) getSelectionModel().clearSelection();
        else getSelectionModel().select(again);
        filling = false;
        // A choice made here is none of the user: it goes on following the best product.
        if (again != null) onSelected.accept(again.getValue());
    }

    /** The line of a product, whether its kind is open or not. */
    private Optional<TreeItem<ProductRow>> find(String key) {
        TreeItem<ProductRow> item = key.isEmpty() ? null : items.get(key);
        return item == null || item.getParent() == null || item.getValue().more() > 0 ? Optional.empty() : Optional.of(item);
    }

    private List<TreeItem<ProductRow>> sorted(List<TreeItem<ProductRow>> lines) {
        Comparator<TreeItem<ProductRow>> wanted = null;
        for (TreeTableColumn<ProductRow, ?> column : getSortOrder()) wanted = wanted == null ? sorting(column) : wanted.thenComparing(sorting(column));
        List<TreeItem<ProductRow>> sorted = new ArrayList<>(lines);
        if (wanted != null) sorted.sort(wanted);
        return sorted;
    }

    private <T> Comparator<TreeItem<ProductRow>> sorting(TreeTableColumn<ProductRow, T> column) {
        int direction = column.getSortType() == TreeTableColumn.SortType.DESCENDING ? -1 : 1;
        if (column == columns.getFirst()) {
            Comparator<TreeItem<ProductRow>> levels = Comparator.comparing(item -> item.getValue().answer(answer -> level(answer.terms())).orElse(BigDecimal.ZERO));
            Comparator<TreeItem<ProductRow>> days = Comparator.comparing(item -> item.getValue().answer(answer -> answer.terms().valuationDate()).orElse(LocalDate.MAX));
            return direction > 0 ? levels.thenComparing(days) : levels.thenComparing(days).reversed();
        }
        return (one, other) -> {
            T first = column.getCellData(one), second = column.getCellData(other);
            if (first == null || second == null) return first == second ? 0 : first == null ? 1 : -1;
            return direction * column.getComparator().compare(first, second);
        };
    }

    /** The first figure in the name of a product. */
    private static BigDecimal level(DerivativeTerms terms) {
        return terms.strike() != null ? terms.strike() : terms.cap() != null ? terms.cap() : terms.barrier() != null ? terms.barrier() : terms.certificate().factor();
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

    private <T> TreeTableColumn<ProductRow, T> figure(Question question, Function<ProductAnswer, T> value, Function<T, String> text, Story story) {
        return figure(question.label(), value, text, question.explanation(), story);
    }

    private TreeTableColumn<ProductRow, Money> money(Question question, Function<ProductAnswer, Outcome> outcome, Story story) {
        return figure(question, answer -> outcome.apply(answer).result(), AnswerText::signed, story);
    }

    private TreeTableColumn<ProductRow, String> text(String title, Function<ProductAnswer, String> value) {
        TreeTableColumn<ProductRow, String> column = new TreeTableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getValue() == null ? null : cell.getValue().getValue().answer(value).filter(text -> !text.isBlank()).orElse(null)));
        column.setCellFactory(created -> new FigureCell<>(Function.identity(), (row, figure) -> ""));
        return column;
    }

    private PriceVerdict judged(ProductRow row) {
        return row == null || !row.buyable() ? null : PriceVerdict.of(row.product().answer(), volatility, today).orElse(null);
    }

    private String unit() {
        return result == null ? "" : result.unit();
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

    /** The products below the best one of their kind need not say again what kind they are. */
    private String name(TreeItem<ProductRow> item) {
        ProductRow row = item.getValue();
        if (row == null) return "";
        if (row.former() != null) return "Bisher: " + ProductNames.brief(row.former()).whole();
        if (row.more() > 0) return row.more() + " weitere";
        if (row.product() == null) return row.family().plural();
        if (row.family() == ProductFamily.SHARE) return result != null && result.request().underlying().isIndex() ? "Der Index selbst" : "Die Aktie selbst";
        ProductNames.Brief name = ProductNames.brief(row.product().answer().terms());
        TreeItem<ProductRow> best = item.getParent();
        boolean said = best != null && best != root && best.getValue().buyable() && ProductNames.brief(best.getValue().product().answer().terms()).kind().equals(name.kind());
        return (said ? name.figures() : name.whole()) + twin(row);
    }

    /** " · Demo Bank" behind the name of a product that others are called like. */
    private String twin(ProductRow row) {
        String more = row == null || !row.buyable() ? "" : apart.getOrDefault(row.product().product().key(), "");
        return more.isEmpty() ? "" : " · " + more;
    }

    private String story(ProductRow row) {
        if (row.more() > 0) return "Zeigt alle " + row.family().plural() + ", die zu deiner Erwartung gefunden wurden.";
        if (row.product() == null) return row.missing();
        if (words == null) return "";
        if (row.former() != null) return "Dafür suchst du einen Nachfolger. Gerechnet ist es mit demselben Einsatz wie die anderen.\n\n" + words.story(row.product());
        List<String> doubts = words.doubts(row.product());
        return words.story(row.product()) + (doubts.isEmpty() ? "" : "\n\nWas dagegen spricht:\n– " + String.join("\n– ", doubts));
    }

    // ── Cells ───────────────────────────────────────────────────

    private final class Line extends TreeTableRow<ProductRow> {
        Line() {
            cellTips.on(this, () -> getItem() == null ? "" : story(getItem()));
        }

        @Override protected void updateItem(ProductRow row, boolean empty) {
            super.updateItem(row, empty);
            getStyleClass().removeAll("unfit", "missing", "share-itself", "rest", "former");
            if (empty || row == null) return;
            if (row.more() > 0) getStyleClass().add("rest");
            else if (row.former() != null) getStyleClass().add("former");
            else if (row.product() == null) getStyleClass().add("missing");
            else if (row.family() == ProductFamily.SHARE) getStyleClass().add("share-itself");
            else if (!row.product().answer().suitable()) getStyleClass().add("unfit");
        }
    }

    /**
     * What the product is; a tick when nothing speaks against it, otherwise a mark that says what does. In a narrow
     * window the issuer behind the name gives way first, then the name is written shorter.
     */
    private final class NameCell extends TreeTableCell<ProductRow, String> {
        private static final double GAP = 5;
        private final Node good = Icons.of(Icons.CHECK, 12), doubtful = Icons.of(Icons.ALERT, 12);
        private final StackPane mark = new StackPane(good, doubtful);
        private final Label name = new Label(), shorter = new Label(), twin = new Label();
        private final Pane line = new Pane(mark, name, shorter, twin) {
            @Override protected void layoutChildren() {
                double from = mark.isVisible() ? mark.prefWidth(-1) + GAP : 0, room = Math.max(0, getWidth() - from), whole = Math.ceil(name.prefWidth(-1));
                boolean fits = whole <= room;
                double first = fits ? whole : Math.min(room, Math.ceil(shorter.prefWidth(-1)));
                name.setVisible(fits);
                shorter.setVisible(!fits);
                place(mark, 0, mark.prefWidth(-1));
                place(name, from, whole);
                place(shorter, from, first);
                place(twin, from + first, Math.min(room - first, Math.ceil(twin.prefWidth(-1))));
            }

            private void place(Region part, double x, double width) {
                double height = part.prefHeight(-1);
                part.resizeRelocate(x, Math.round((getHeight() - height) / 2), Math.max(0, width), height);
            }

            @Override protected double computePrefWidth(double height) {
                return (mark.isVisible() ? mark.prefWidth(-1) + GAP : 0) + wide(name) + wide(twin);
            }

            /** The columns ask how wide a name is before the first line is drawn; a label does not know that yet. */
            private double wide(Label text) {
                return text.getSkin() == null ? TextWidths.of(text.getText(), NAME_FONT) : text.prefWidth(-1);
            }

            @Override protected double computePrefHeight(double width) {
                return name.prefHeight(-1);
            }
        };

        NameCell() {
            good.getStyleClass().add("good");
            doubtful.getStyleClass().add("doubtful");
            for (Label label : List.of(name, shorter)) {
                label.getStyleClass().add("product-name");
                label.setMinWidth(0);
            }
            twin.getStyleClass().add("product-twin");
            twin.setMinWidth(0);
            line.setMinWidth(0);
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override protected void updateItem(String whole, boolean empty) {
            super.updateItem(whole, empty);
            ProductRow row = empty ? null : getTableRow() == null ? null : getTableRow().getItem();
            setText(empty ? null : whole);
            setGraphic(empty || whole == null ? null : line);
            if (empty || whole == null) return;
            String more = twin(row);
            name.setText(whole.endsWith(more) ? whole.substring(0, whole.length() - more.length()) : whole);
            shorter.setText(ProductNames.shorter(name.getText()));
            twin.setText(more);
            boolean marked = row != null && row.buyable() && row.former() == null;
            mark.setVisible(marked);
            good.setVisible(marked && row.product().recommended());
            doubtful.setVisible(marked && !row.product().recommended());
            line.requestLayout();
        }
    }

    /** The ring that keeps a product in the picture, in the colour of its line there. */
    private final class RingCell extends TreeTableCell<ProductRow, String> {
        private final Circle ring = new Circle(4.5);
        private final Button button = new Button(null, ring);

        RingCell() {
            getStyleClass().add("ring-cell");
            setAlignment(Pos.CENTER);
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            button.getStyleClass().setAll("ring-button");
            button.setFocusTraversable(false);
            cellTips.on(button, () -> {
                Ring now = getTableRow() == null || getTableRow().getItem() == null ? null : rings.of(getTableRow().getItem());
                return now == null ? "" : !now.refusal().isEmpty() ? now.refusal() : now.held() ? "Aus dem Auszahlungsbild nehmen" : "Im Auszahlungsbild behalten, um es mit anderen zu vergleichen";
            });
        }

        @Override protected void updateItem(String none, boolean empty) {
            super.updateItem(none, empty);
            look();
        }

        private void look() {
            ProductRow row = isEmpty() || getTableRow() == null ? null : getTableRow().getItem();
            Ring now = row == null ? null : rings.of(row);
            setGraphic(now == null ? null : button);
            if (now == null) return;
            ring.getStyleClass().setAll("ring");
            if (now.slot() >= 0) ring.getStyleClass().addAll("shown", PayoffChart.slot(now.slot()));
            if (now.held()) ring.getStyleClass().add("held");
            button.setOpacity(now.refusal().isEmpty() ? 1 : 0.35);
            button.setOnAction(event -> {
                if (now.refusal().isEmpty()) now.press().run();
            });
        }
    }

    private interface Meaning<T> {
        String of(ProductRow row, T figure);
    }

    private final class FigureCell<T> extends TreeTableCell<ProductRow, T> {
        private final Function<T, String> text;

        FigureCell(Function<T, String> text, Meaning<T> meaning) {
            this.text = text;
            cellTips.on(this, () -> {
                ProductRow row = getTableRow() == null ? null : getTableRow().getItem();
                return getItem() == null || row == null || row.product() == null ? "" : meaning.of(row, getItem());
            });
        }

        @Override protected void updateItem(T figure, boolean empty) {
            super.updateItem(figure, empty);
            setText(empty || figure == null ? null : text.apply(figure));
        }
    }
}
