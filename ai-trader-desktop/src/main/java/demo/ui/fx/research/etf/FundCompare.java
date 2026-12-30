package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.FundCourse;
import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.analysis.research.etf.IndexGap;
import com.aresstack.aitrader.analysis.research.etf.SharedPositions;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.research.etf.EtfDesk.Compared;
import demo.ui.fx.research.etf.EtfDesk.Comparison;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.css.PseudoClass;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The compared funds side by side: under each name what it costs, what it earned, how close it stays to its index, and which
 * companies are inside. The best figure of a line is bold. The names stand still while the figures below them are scrolled.
 */
final class FundCompare extends VBox {
    /** The least and the usual width of the names of the lines, and of what stands under a fund. */
    private static final double NAMES = 124, FUND = 78;
    /** Kept free for the scroll bar at the right, whether there is one or not: nothing moves when it comes. */
    private static final double BAR = 12;
    /** As many companies are shown before somebody wants to see more. */
    private static final int FEW = 10;
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
    private static final Span[] SPANS = {Span.YEAR, Span.THREE_YEARS, Span.FIVE_YEARS};

    private final GridPane heads = grid(), figures = grid(), companies = grid();
    private final Label inside = new Label("Größte Positionen"), shared = new Label();
    private final Hyperlink more = new Hyperlink();
    private final HBox insideTitle = new HBox(8, inside, shared);
    private final VBox positions = new VBox(4, insideTitle, companies, more);
    private final VBox text = new VBox(12, figures, positions);
    private final ScrollPane below = new ScrollPane(text);
    private Comparison shown = Comparison.NONE;
    private Lineup lineup = new Lineup();
    private boolean all;
    private double arranged;
    private Consumer<String> onChosen = isin -> { };
    private Consumer<String> onRemoved = isin -> { };
    private Consumer<String> onCompany = isin -> { };
    private BiConsumer<String, Node> onMenu = (isin, node) -> { };

    FundCompare() {
        getStyleClass().add("fund-compare");
        heads.getStyleClass().add("fund-heads");
        // The figures are scrolled; the names above them never lose a line.
        heads.setMinHeight(Region.USE_PREF_SIZE);
        inside.getStyleClass().add("section-title");
        shared.getStyleClass().add("caption");
        shared.setMinWidth(0);
        insideTitle.setAlignment(Pos.BASELINE_LEFT);
        more.setOnAction(event -> {
            all = !all;
            companies();
        });
        text.setPadding(new Insets(2, 0, 8, 0));
        below.setFitToWidth(true);
        below.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        below.getStyleClass().add("hit-text");
        below.setMinHeight(0);
        VBox.setVgrow(below, Priority.ALWAYS);
        getChildren().addAll(heads, below);
        setMinSize(0, 0);
    }

    private static GridPane grid() {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        return grid;
    }

    /** Puts something below the figures. */
    void append(Node section) {
        text.getChildren().add(section);
    }

    /** The user has clicked on the name of a fund. */
    void onChosen(Consumer<String> listener) {
        onChosen = listener;
    }

    /** The user does not want to compare a fund any more. */
    void onRemoved(Consumer<String> listener) {
        onRemoved = listener;
    }

    /** The user has clicked on a company; gets its ISIN. */
    void onCompany(Consumer<String> listener) {
        onCompany = listener;
    }

    /** The user wants to know what is possible with a fund. */
    void onMenu(BiConsumer<String, Node> listener) {
        onMenu = listener;
    }

    Comparison shown() {
        return shown;
    }

    void show(Comparison next, Lineup lineup) {
        if (!next.funds().stream().map(one -> one.fund().isin()).toList().equals(shown.funds().stream().map(one -> one.fund().isin()).toList())) all = false;
        shown = next;
        this.lineup = lineup;
        setVisible(!next.funds().isEmpty());
        names();
        figures();
        companies();
        arranged = 0;
        requestLayout();
    }

    // ── The room for each fund ──────────────────────────────────

    /** The columns come before the heights: a narrower one makes a name longer. */
    @Override protected void layoutChildren() {
        arrange();
        super.layoutChildren();
    }

    /** All parts have the same columns, so that everything about a fund stands below its name. */
    private void arrange() {
        double width = getWidth() - snappedLeftInset() - snappedRightInset() - BAR;
        int count = shown.funds().size();
        if (width <= 0 || count == 0 || width == arranged) return;
        arranged = width;
        double gaps = heads.getHgap() * count, names = Math.max(96, Math.min(NAMES, width - gaps - count * FUND));
        double each = Math.floor((width - gaps - names) / count);
        for (GridPane grid : List.of(heads, figures, companies)) {
            List<ColumnConstraints> columns = new ArrayList<>();
            columns.add(new ColumnConstraints(names, names, names));
            for (int i = 0; i < count; i++) {
                ColumnConstraints column = new ColumnConstraints(each, each, each);
                column.setHalignment(HPos.LEFT);
                columns.add(column);
            }
            grid.getColumnConstraints().setAll(columns);
        }
    }

    // ── The names ───────────────────────────────────────────────

    private void names() {
        heads.getChildren().clear();
        for (int i = 0; i < shown.funds().size(); i++) {
            EtfFund about = shown.funds().get(i).fund().about();
            Label name = new Label(about.shortName());
            name.setWrapText(true);
            name.setMinWidth(0);
            name.setCursor(Cursor.HAND);
            name.pseudoClassStateChanged(SELECTED, about.isin().equals(lineup.selected()));
            name.getStyleClass().add("fund-name");
            Tooltip whole = tip(about.name() + "\nISIN " + about.isin() + (about.index().isEmpty() ? "" : "\nIndex: " + about.index()));
            name.setTooltip(whole);
            HBox top = new HBox(4, FundChart.mark("fund-" + Math.max(0, lineup.colour(about.isin()))));
            top.setAlignment(Pos.CENTER_LEFT);
            top.setMinHeight(14);
            if (lineup.ticked(about.isin())) {
                Region gap = new Region();
                HBox.setHgrow(gap, Priority.ALWAYS);
                IconButton remove = new IconButton(Icons.CLOSE, "„" + about.shortName() + "“ nicht mehr vergleichen");
                remove.getStyleClass().add("fund-remove");
                remove.setOnAction(event -> onRemoved.accept(about.isin()));
                top.getChildren().addAll(gap, remove);
            }
            VBox head = new VBox(1, top, name);
            head.setMinWidth(0);
            head.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY) onChosen.accept(about.isin());
            });
            head.setOnContextMenuRequested(event -> {
                onMenu.accept(about.isin(), name);
                event.consume();
            });
            GridPane.setValignment(head, VPos.TOP);
            heads.add(head, i + 1, 0);
        }
    }

    // ── The figures ─────────────────────────────────────────────

    /**
     * One figure of one fund.
     *
     * @param rank  the higher the better; NaN where there is nothing to compare
     * @param style a further style class; empty for none
     */
    record Figure(String text, String tip, double rank, String style) {
        static Figure plain(String text, String tip) {
            return new Figure(text, tip, Double.NaN, "");
        }
    }

    private void figures() {
        figures.getChildren().clear();
        if (shown.funds().isEmpty()) return;
        List<EtfFund> about = shown.funds().stream().map(one -> one.fund().about()).toList();
        line("Kosten im Jahr", "Laufende Kosten. Sie stecken schon im Kurs und werden nicht extra abgebucht.", FundCompare::charges);
        line("Größe", "Wie viel Geld im ETF steckt. Kleine ETFs werden eher geschlossen.", one -> new Figure(EtfText.size(one.fund().about().size()),
                one.fund().about().asOf() == null ? "" : "Stand " + EtfText.day(one.fund().about().asOf()), one.fund().size(), ""));
        for (Span span : SPANS) line(span.label(), "Kursveränderung in dieser Zeit. Ausschüttungen sind nicht enthalten.", one -> change(one, span));
        line("Zum Index", "Wie weit der ETF im letzten Jahr hinter seinem Index zurückblieb oder ihm voraus war. Je näher an null oder darüber, desto besser.", FundCompare::gap);
        Span longest = Stream.of(Span.FIVE_YEARS, Span.THREE_YEARS, Span.YEAR)
                .filter(span -> shown.funds().stream().noneMatch(one -> Double.isNaN(one.course().deepestFall(span)))).findFirst().orElse(null);
        if (longest != null) {
            String time = longest == Span.YEAR ? "im letzten Jahr" : "in den letzten " + longest.label().replace("Jahre", "Jahren");
            line("Größter Rückgang", "Vom höchsten bis zum tiefsten Kurs danach, " + time + ".", one -> {
                double fall = one.course().deepestFall(longest);
                return new Figure(Change.percent(fall, 0), "", Math.rint(fall), "");
            });
        }
        line("Ausschüttung", "Ob Dividenden ausgezahlt werden.", one -> Figure.plain(EtfText.payout(one.fund().about().distribution()),
                EtfText.payoutMeaning(one.fund().about().distribution())));
        if (about.stream().allMatch(fund -> fund.area() == EtfArea.GOLD)) {
            line("Hinterlegt mit", "Was hinter dem Wertpapier steht.", one -> Figure.plain("Goldbarren", ""));
        } else {
            line("Abbildung", "Wie der ETF seinem Index folgt.", one -> Figure.plain(EtfText.replication(one.fund().about().replication()),
                    EtfText.replicationMeaning(one.fund().about().replication())));
            line("Index", "Welchem Index der ETF folgt.", one -> new Figure(one.fund().about().index().isEmpty() ? EtfText.NONE : one.fund().about().index(),
                    "", Double.NaN, "fund-long"));
        }
    }

    private void line(String name, String meaning, Function<Compared, Figure> figure) {
        int row = figures.getRowCount();
        Region rule = new Region();
        rule.getStyleClass().add("fund-rule");
        figures.add(rule, 0, row, shown.funds().size() + 1, 1);
        Label label = new Label(name);
        label.getStyleClass().addAll("caption", "fund-figure");
        label.setTooltip(tip(meaning));
        figures.add(label, 0, row);
        List<Figure> values = shown.funds().stream().map(figure).toList();
        List<Double> ranks = values.stream().map(Figure::rank).filter(rank -> !Double.isNaN(rank)).toList();
        double best = ranks.stream().mapToDouble(rank -> rank).max().orElse(Double.NaN);
        // Where all are the same there is no best one.
        boolean differ = ranks.size() > 1 && ranks.stream().anyMatch(rank -> rank != best);
        for (int i = 0; i < values.size(); i++) {
            Figure value = values.get(i);
            Label shownValue = new Label(value.text());
            shownValue.getStyleClass().add("fund-figure");
            if (!value.style().isEmpty()) shownValue.getStyleClass().add(value.style());
            if (differ && value.rank() == best) shownValue.getStyleClass().add("fund-best");
            if (value.style().equals("fund-long")) shownValue.setWrapText(true);
            if (!value.tip().isEmpty()) shownValue.setTooltip(tip(value.tip()));
            figures.add(shownValue, i + 1, row);
        }
    }

    private static Figure charges(Compared one) {
        EtfFund about = one.fund().about();
        String tip = about.chargesFor(Money.eur("10000"))
                .map(money -> "Bei 10.000 € sind das " + EtfText.quantity(money.amount().setScale(0, RoundingMode.HALF_UP)) + " € im Jahr.").orElse("");
        return new Figure(EtfText.charges(about.charges()), tip, -one.fund().charges(), "");
    }

    private static Figure change(Compared one, Span span) {
        double change = one.course().change(span);
        if (!Double.isNaN(change)) {
            String shown = Change.signed(change, 1);
            return new Figure(shown + " %", "", Math.rint(change * 10) / 10, shown.startsWith("+") ? "price-up" : shown.startsWith("−") ? "price-down" : "");
        }
        return one.complete() ? Figure.plain(Change.NONE, "So lange gibt es den ETF noch nicht." + since(one.course())) : Figure.plain("…", "Die Kurse werden noch gelesen.");
    }

    private static String since(FundCourse course) {
        return course.isEmpty() ? "" : " Kurse gibt es seit dem " + EtfText.day(course.first()) + ".";
    }

    /** Its hint says the same in a sentence. */
    static Figure gap(Compared one) {
        IndexGap gap = one.gap();
        if (gap == null) return Figure.plain(Change.NONE, one.noGap());
        String points = BigDecimal.valueOf(Math.abs(gap.points())).setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
        String index = one.fund().about().index().isEmpty() ? "seinem Index" : "seinem Index „" + one.fund().about().index() + "“";
        String meaning = points.equals("0,00") ? "Der ETF lag im letzten Jahr gleichauf mit " + index + "."
                : gap.points() < 0 ? "Der ETF blieb im letzten Jahr " + points + " Prozentpunkte hinter " + index + " zurück."
                : "Der ETF war " + index + " im letzten Jahr " + points + " Prozentpunkte voraus.";
        if (gap.estimated()) meaning += "\nDer Index ist aus " + gap.funds() + " ETFs geschätzt, die ihm folgen. Seinen Verlauf mit Dividenden gibt es nicht frei.";
        return new Figure((gap.estimated() ? "≈ " : "") + Change.percent(gap.points(), 2), meaning, Math.rint(gap.points() * 100), "");
    }

    // ── What is inside ──────────────────────────────────────────

    private void companies() {
        SharedPositions all = shown.positions();
        List<Compared> funds = shown.funds();
        boolean known = all.known() > 0;
        positions.setVisible(known);
        positions.setManaged(known);
        companies.getChildren().clear();
        if (!known) return;
        inside.setTooltip(tip(source(funds)));
        shared.setText(all.known() < 2 ? "" : switch (all.shared()) {
            case 0 -> "keine gemeinsam";
            case 1 -> all.known() == 2 ? "eine in beiden" : "eine in allen " + all.known();
            default -> all.shared() + (all.known() == 2 ? " in beiden" : " in allen " + all.known());
        });
        shared.setTooltip(all.known() < 2 ? null : tip("So viele Unternehmen gehören bei " + (all.known() == 2 ? "beiden ETFs" : "allen " + all.known() + " ETFs")
                + " zu den zehn größten Positionen. Je mehr, desto weniger bringt es, sie zusammen zu kaufen."));
        Label sum = new Label("Zusammen");
        sum.getStyleClass().addAll("caption", "fund-figure");
        sum.setTooltip(tip("Der Anteil der zehn größten Positionen am ganzen ETF. Je höher, desto mehr hängt er an wenigen Unternehmen."));
        companies.add(sum, 0, 0);
        for (int i = 0; i < funds.size(); i++) {
            Label value;
            if (funds.get(i).inside() == null) {
                value = new Label("nicht bekannt");
                value.getStyleClass().addAll("caption", "fund-figure");
            } else {
                value = new Label(EtfText.share(funds.get(i).inside().share()));
                value.getStyleClass().add("fund-figure");
            }
            companies.add(value, i + 1, 0);
        }
        List<SharedPositions.Line> lines = all.lines();
        double heaviest = lines.isEmpty() ? 1 : lines.getFirst().heaviest();
        int count = this.all ? lines.size() : Math.min(FEW, lines.size());
        for (int row = 0; row < count; row++) company(lines.get(row), row + 1, heaviest);
        more.setVisible(lines.size() > FEW);
        more.setManaged(more.isVisible());
        more.setText(this.all ? "Weniger" : "Alle " + lines.size());
        more.setVisited(false);
    }

    private void company(SharedPositions.Line line, int row, double heaviest) {
        Hyperlink name = new Hyperlink(line.name());
        name.setMinWidth(0);
        name.setMaxWidth(Double.MAX_VALUE);
        name.setTooltip(tip(line.name()));
        name.getStyleClass().add("fund-company");
        name.setOnAction(event -> {
            name.setVisited(false);
            onCompany.accept(line.isin());
        });
        name.setDisable(line.isin().isEmpty());
        companies.add(name, 0, row);
        for (int i = 0; i < line.weights().length; i++) {
            Compared fund = shown.funds().get(i);
            if (fund.inside() == null) continue;
            double weight = line.weights()[i];
            if (Double.isNaN(weight)) {
                Label none = new Label(Change.NONE);
                none.getStyleClass().addAll("caption", "fund-figure");
                none.setTooltip(tip("Gehört hier nicht zu den zehn größten."));
                companies.add(none, i + 1, row);
                continue;
            }
            Rectangle bar = new Rectangle(Math.max(2, Math.round(34 * weight / heaviest)), 6);
            bar.getStyleClass().addAll("fund-mark", "fund-" + Math.max(0, lineup.colour(fund.fund().isin())));
            Label value = new Label(EtfText.share(weight), bar);
            value.setGraphicTextGap(5);
            value.getStyleClass().add("fund-figure");
            // The bars begin below each other, whatever number stands behind them.
            companies.add(value, i + 1, row);
        }
    }

    private static String source(List<Compared> funds) {
        List<String> lines = new ArrayList<>();
        funds.stream().map(Compared::inside).filter(Objects::nonNull).distinct()
                .forEach(one -> lines.add(one.index() + ", Stand " + EtfText.day(one.asOf())));
        String text = "Die zehn größten Werte des Index und ihr Anteil:\n" + String.join("\n", lines);
        return funds.stream().anyMatch(one -> one.inside() != null && one.fund().about().replication() == Replication.SYNTHETIC)
                ? text + "\nEin ETF mit Swap hält diese Aktien nicht unbedingt selbst, folgt ihnen aber." : text;
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(360);
        return tip;
    }

    // ── For tests and advisors ──────────────────────────────────

    /**
     * A line of the comparison.
     *
     * @param cells its name, then one text for each fund, e.g. "Kosten im Jahr", "0,20 %" and "0,07 %"
     */
    record Line(GridPane grid, int row, List<String> cells) {
        /** Where it stands in its grid. */
        Bounds area() {
            Bounds all = null;
            for (Node cell : grid.getChildren()) {
                if (!(cell instanceof Labeled) || GridPane.getRowIndex(cell) != row) continue;
                Bounds one = cell.getBoundsInParent();
                all = all == null ? one : new BoundingBox(Math.min(all.getMinX(), one.getMinX()), Math.min(all.getMinY(), one.getMinY()),
                        Math.max(all.getMaxX(), one.getMaxX()) - Math.min(all.getMinX(), one.getMinX()), Math.max(all.getMaxY(), one.getMaxY()) - Math.min(all.getMinY(), one.getMinY()));
            }
            return all;
        }
    }

    List<Line> lines() {
        List<Line> lines = new ArrayList<>();
        for (GridPane grid : List.of(figures, companies)) {
            for (int row = 0; row < grid.getRowCount(); row++) {
                int at = row;
                List<String> cells = grid.getChildren().stream().filter(cell -> cell instanceof Labeled && GridPane.getRowIndex(cell) == at)
                        .sorted(Comparator.comparing(GridPane::getColumnIndex)).map(cell -> ((Labeled) cell).getText()).toList();
                if (!cells.isEmpty()) lines.add(new Line(grid, at, cells));
            }
        }
        return lines;
    }

    /** Scrolls a part that was appended to the top, as far as there is something below it. */
    void reveal(Node section) {
        applyCss();
        layout();
        double height = text.getHeight(), seen = below.getViewportBounds().getHeight();
        if (height > seen) below.setVvalue(Math.clamp(section.getBoundsInParent().getMinY() / (height - seen), 0, 1));
    }

    /** Scrolls to a line. */
    void reveal(Line line) {
        double height = text.getHeight(), seen = below.getViewportBounds().getHeight();
        Bounds area = line.area();
        if (area == null || height <= seen) return;
        double top = text.sceneToLocal(line.grid().localToScene(area)).getMinY();
        below.setVvalue(Math.clamp((top - seen / 3) / (height - seen), 0, 1));
    }

    GridPane heads() {
        return heads;
    }
}
