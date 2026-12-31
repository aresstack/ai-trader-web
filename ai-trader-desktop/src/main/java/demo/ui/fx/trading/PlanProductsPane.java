package demo.ui.fx.trading;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.application.trading.plan.PlanOutlook;
import com.aresstack.aitrader.application.trading.plan.PlanProduct;
import com.aresstack.aitrader.application.trading.plan.PlanProducts;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.CellTip;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * What the plan can be carried out with: the products that fit its prices and its time, each with what it would win
 * and lose at the same risk, and the share itself below them to compare. A click takes one into the plan, a double click
 * shows it in the windows linked with this one as well.
 */
final class PlanProductsPane extends VBox {
    private static final double HEADER = 26;
    private static final int LEAST_LINES = 3, MOST_LINES = 6;
    /** So many products are enough to decide; the others are a click away. */
    private static final int BEST = 5;
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("dd.MM.yy");

    /** One product with what the plan would come to with it. */
    record Line(PlanProduct product, PlanOutlook outlook) {
    }

    private final ChoiceMenu<TraderProfile.Product> kind = new ChoiceMenu<>("Womit du den Plan umsetzt");
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Label message = new Label();
    private final Hyperlink more = new Hyperlink();
    private ScrollBar sideways;
    private final TableView<Line> table = new TableView<>();
    private final TableColumns columns;
    private final CellTip tips = new CellTip();
    private final ResearchServices services;
    private Consumer<PlanProduct> onChosen = product -> { }, onPicked = product -> { };
    private boolean filling;
    private boolean all;
    private PlanEditor editor;
    private PlanProducts.Offer offer;

    /** @param workspace seen from the window of the plan */
    PlanProductsPane(ResearchServices services, FxWorkspace workspace) {
        super(4);
        this.services = services;
        kind.setId("plan-kind");
        kind.setAccessibleText("Produkt");
        for (TraderProfile.Product product : TraderProfile.Product.values()) {
            // A fund is bought like a share: whoever wants one plans for the fund itself.
            if (product != TraderProfile.Product.ETF) kind.add(product, label(product));
        }
        busy.setId("plan-search-busy");
        busy.setPrefSize(13, 13);
        busy.setMinSize(13, 13);
        busy.setMaxSize(13, 13);
        busy.setVisible(false);
        message.setId("plan-products-message");
        message.getStyleClass().add("muted");
        message.setMinWidth(0);
        HBox.setHgrow(message, Priority.ALWAYS);
        more.setId("plan-products-more");
        more.getStyleClass().add("quiet-link");
        more.setMinWidth(Region.USE_PREF_SIZE);
        more.setOnAction(event -> {
            all = !all;
            if (editor != null) fill();
        });
        AdvisorMay.press(more);
        HBox bar = new HBox(8, kind, busy, message, more);
        bar.setAlignment(Pos.CENTER_LEFT);

        table.setId("plan-products");
        table.getStyleClass().add("plan-products");
        table.fixedCellSizeProperty().bind(ThemeManager.get().row(24));
        table.fixedCellSizeProperty().addListener((observable, before, height) -> lines(table.getItems().size()));
        table.skinProperty().addListener((observable, before, drawn) -> Platform.runLater(this::followScrollBar));
        table.setPlaceholder(new Label(""));
        TableColumn<Line, Line> name = new TableColumn<>("Produkt");
        name.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        name.setComparator(Comparator.comparing(line -> line.product().name()));
        name.setCellFactory(column -> new NameCell());
        TableColumn<Line, BigDecimal> price = number("Kurs", line -> line.product().ask(), null);
        price.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(BigDecimal value, boolean empty) {
                super.updateItem(value, empty);
                Line line = getTableRow() == null ? null : getTableRow().getItem();
                setText(empty || value == null || line == null ? "" : (TradingText.price(value) + " " + TradingText.symbol(line.product().currency())).strip());
            }
        });
        TableColumn<Line, LocalDate> until = new TableColumn<>("Läuft bis");
        until.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().product().lastDay().orElse(null)));
        until.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(LocalDate day, boolean empty) {
                super.updateItem(day, empty);
                Line line = getTableRow() == null ? null : getTableRow().getItem();
                setText(empty || line == null ? "" : day != null ? SHORT.format(day) : line.product().source() == PlanProduct.Source.SHARE ? "" : "ohne Ende");
            }
        });
        TableColumn<Line, BigDecimal> pieces = number("Stück", line -> line.outlook().quantity(), TradingText::quantity);
        TableColumn<Line, BigDecimal> risk = money("Risiko", line -> line.outlook().risk().negate());
        TableColumn<Line, BigDecimal> chance = money("Chance", line -> line.outlook().chance());
        TableColumn<Line, BigDecimal> leverage = number("Hebel", line -> BigDecimal.valueOf(line.product().leverage()), value -> TradingText.number(value, 1));
        TableColumn<Line, BigDecimal> level = number("Basispreis", line -> line.product().level().orElse(null), TradingText::price);
        TableColumn<Line, BigDecimal> even = number("Gewinnschwelle", line -> line.outlook().breakEven().orElse(null), TradingText::price);
        TableColumn<Line, String> wkn = text("WKN", line -> line.product().product() == null ? "" : line.product().product().wkn());
        TableColumn<Line, String> issuer = text("Emittent", line -> line.product().terms() == null ? "" : line.product().terms().issuer());
        // In a narrow window the table is scrolled sideways, so what decides stands first.
        table.getColumns().add(name);
        table.getColumns().add(price);
        table.getColumns().add(risk);
        table.getColumns().add(chance);
        table.getColumns().add(until);
        table.getColumns().add(pieces);
        table.getColumns().add(leverage);
        table.getColumns().add(level);
        table.getColumns().add(even);
        table.getColumns().add(wkn);
        table.getColumns().add(issuer);
        columns = TableColumns.of(table, "plan-products").names(name, wkn).scrolls().always(price, risk, chance).fills(name, 150).optional(pieces, until, leverage, even, level, wkn, issuer)
                .numbers(price, pieces, risk, chance, leverage, level, even).offAtFirst(even, level, issuer)
                .explain(price, "Was ein Stück jetzt kostet")
                .explain(until, "Danach gibt es das Papier nicht mehr")
                .explain(pieces, "So viele Stück verlieren bis zum Stopp höchstens, was du erlaubst")
                .explain(risk, "Verlust, wenn der Stopp greift, mit Gebühren")
                .explain(chance, "Gewinn, wenn das Ziel am letzten Tag der Haltedauer erreicht wird, nach Gebühren")
                .explain(leverage, "Um so viel Prozent bewegt sich das Papier, wenn sich der Kurs um 1 % bewegt")
                .explain(even, "Ab diesem Kurs am Ende der Haltedauer machst du Gewinn");
        columns.install();
        table.setRowFactory(view -> new Row());
        ListPick.in(table, workspace, line -> line.product().real() ? InstrumentTransfer.of(ProductLinks.instrument(line.product().product())) : null)
                .does((line, chart) -> onPicked.accept(line.product()));
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, line) -> {
            if (!filling && line != null) onChosen.accept(line.product());
        });
        getChildren().addAll(bar, table);
        lines(LEAST_LINES);
    }

    private static String label(TraderProfile.Product product) {
        return product == TraderProfile.Product.SHARE ? "Aktie" : product.label();
    }

    void setOnKind(Consumer<TraderProfile.Product> handler) {
        kind.setOnChosen(handler);
    }

    /** One click: the plan buys this one. */
    void setOnChosen(Consumer<PlanProduct> handler) {
        onChosen = handler;
    }

    /** A double click: the windows linked with the plan show it as well. */
    void setOnPicked(Consumer<PlanProduct> handler) {
        onPicked = handler;
    }

    TableColumns columns() {
        return columns;
    }

    /** @param offer what the search has found so far; {@code null} before its first answer */
    void show(PlanEditor shown, PlanProducts.Offer found) {
        editor = shown;
        offer = found;
        boolean usable = !editor.readOnly() && !editor.falling(), index = editor.basis().share().isIndex();
        kind.setAvailable(TraderProfile.Product.SHARE, !index, label(TraderProfile.Product.SHARE), "einen Index kann man nicht kaufen");
        kind.setWanted(editor.kind());
        kind.setDisable(!usable);
        busy.setVisible(offer == null ? editor.prices().isPresent() : offer.searching());
        String said = offer == null ? "" : offer.message();
        if (offer != null && !offer.searching() && !said.isEmpty() && offer.products().stream().anyMatch(product -> !product.real())) {
            said += " Gerechnet wird mit einem Beispiel.";
        }
        message.setText(said);
        message.setTooltip(PlanPriceField.tip(said));

        boolean listed = editor.kind() != TraderProfile.Product.SHARE;
        table.setVisible(listed);
        table.setManaged(listed);
        fill();
    }

    private void fill() {
        boolean listed = table.isManaged();
        int found = listed && offer != null ? offer.products().size() : 0;
        more.setVisible(found > BEST);
        more.setManaged(found > BEST);
        more.setText(all ? "nur die besten" : "alle " + found);
        more.setTooltip(PlanPriceField.tip(all ? "Wieder nur die besten zeigen" : "Alle Papiere zeigen, die passen könnten"));
        filling = true;
        try {
            List<Line> lines = new ArrayList<>();
            if (found > 0) {
                for (PlanProduct product : all ? offer.products() : best()) editor.outlook(product).ifPresent(outlook -> lines.add(new Line(product, outlook)));
            }
            if (listed && offer != null && offer.share() != null) editor.outlook(offer.share()).ifPresent(outlook -> lines.add(new Line(offer.share(), outlook)));
            // While another search runs its predecessor's finds stay, so that nothing flickers.
            if (!lines.isEmpty() || offer == null || !offer.searching()) {
                boolean sorted = !table.getSortOrder().isEmpty();
                table.getItems().setAll(lines);
                if (sorted) table.sort();
                lines(lines.size());
            }
            Optional<PlanProduct> chosen = editor.product();
            Line line = table.getItems().stream().filter(candidate -> chosen.map(product -> product.same(candidate.product())).orElse(false)).findFirst().orElse(null);
            if (line == null) table.getSelectionModel().clearSelection();
            else table.getSelectionModel().select(line);
        } finally {
            filling = false;
        }
        columns.refresh();
    }

    /** The first ones, with at least one of every type and the one the plan has. */
    private List<PlanProduct> best() {
        List<PlanProduct> products = offer.products();
        if (products.size() <= BEST) return products;
        List<PlanProduct> picked = new ArrayList<>();
        editor.product().flatMap(chosen -> products.stream().filter(chosen::same).findFirst()).ifPresent(picked::add);
        Set<ProductType> types = EnumSet.noneOf(ProductType.class);
        picked.forEach(product -> types.add(type(product)));
        for (PlanProduct product : products) if (types.add(type(product))) picked.add(product);
        for (PlanProduct product : products) if (picked.size() < BEST && !picked.contains(product)) picked.add(product);
        return products.stream().filter(picked::contains).toList();
    }

    private static ProductType type(PlanProduct product) {
        return product.terms() == null ? ProductType.UNKNOWN : product.terms().type();
    }

    void clear() {
        filling = true;
        table.getItems().clear();
        filling = false;
        message.setText("");
        busy.setVisible(false);
        more.setVisible(false);
        more.setManaged(false);
        all = false;
    }

    private void lines(int count) {
        double line = table.getFixedCellSize(), around = HEADER + 2 + (sideways != null && sideways.isVisible() ? sideways.prefHeight(-1) : 0);
        double height = around + line * Math.max(LEAST_LINES, Math.min(MOST_LINES, count));
        table.setPrefHeight(height);
        table.setMinHeight(around + line * LEAST_LINES);
        table.setMaxHeight(height);
    }

    /** The bar for scrolling sideways comes and goes with the width of the window; it must not cover a line. */
    private void followScrollBar() {
        if (sideways != null) return;
        for (Node node : table.lookupAll(".scroll-bar")) {
            if (node instanceof ScrollBar bar && bar.getOrientation() == Orientation.HORIZONTAL) sideways = bar;
        }
        if (sideways == null) return;
        sideways.visibleProperty().addListener((observable, before, visible) -> Platform.runLater(() -> lines(table.getItems().size())));
        lines(table.getItems().size());
    }

    ChoiceMenu<TraderProfile.Product> kind() {
        return kind;
    }

    TableView<Line> table() {
        return table;
    }

    // ---- columns ----

    private static TableColumn<Line, BigDecimal> number(String title, Function<Line, BigDecimal> value, Function<BigDecimal, String> text) {
        TableColumn<Line, BigDecimal> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
        column.setComparator(Comparator.nullsLast(Comparator.<BigDecimal>naturalOrder().reversed()));
        if (text != null) {
            column.setCellFactory(cells -> new TableCell<>() {
                @Override protected void updateItem(BigDecimal figure, boolean empty) {
                    super.updateItem(figure, empty);
                    setText(empty || figure == null ? "" : text.apply(figure));
                }
            });
        }
        return column;
    }

    /** A result in whole euros. Without a colour: every line of the column would have the same. */
    private static TableColumn<Line, BigDecimal> money(String title, Function<Line, Money> value) {
        return number(title, line -> line.outlook().none() ? null : value.apply(line).amount(), TradingText::roundEuro);
    }

    private static TableColumn<Line, String> text(String title, Function<Line, String> value) {
        TableColumn<Line, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
        return column;
    }

    private static final class NameCell extends TableCell<Line, Line> {
        @Override protected void updateItem(Line line, boolean empty) {
            super.updateItem(line, empty);
            getStyleClass().remove("plan-example");
            if (empty || line == null) {
                setText("");
                return;
            }
            PlanProduct product = line.product();
            setText(switch (product.source()) {
                case SHARE -> "Zum Vergleich: die Aktie";
                case CALCULATED -> "Beispiel: " + product.name();
                default -> product.name();
            });
            if (!product.real()) getStyleClass().add("plan-example");
        }
    }

    private final class Row extends TableRow<Line> {
        private final ContextMenu menu = new ContextMenu();

        Row() {
            InstrumentActions.attach(services, menu, () -> Optional.ofNullable(getItem()).filter(line -> line.product().real())
                    .map(line -> new InstrumentActions.Target(ProductLinks.instrument(line.product().product()), null, line.product().ask(), PanelKind.TRADE_PLAN, this)));
            tips.on(this, () -> getItem() == null ? "" : describe(getItem()));
        }

        @Override protected void updateItem(Line line, boolean empty) {
            super.updateItem(line, empty);
            setContextMenu(empty || line == null || !line.product().real() ? null : menu);
        }
    }

    private static String describe(Line line) {
        PlanProduct product = line.product();
        List<String> parts = new ArrayList<>();
        if (!product.real()) parts.add("So würde sich ein typisches Papier dieser Art verhalten. Kaufen kann man es nicht.");
        else if (product.source() == PlanProduct.Source.SHARE) parts.add(product.name() + ", mit demselben Risiko gerechnet.");
        else parts.add(product.name() + (product.product().wkn().isBlank() ? "" : ", WKN " + product.product().wkn())
                    + (product.terms() == null || product.terms().issuer().isBlank() ? "" : ", " + product.terms().issuer()));
        line.outlook().breakEven().ifPresent(even -> parts.add("Gewinn ab einem Kurs von " + TradingText.price(even) + "."));
        parts.addAll(product.concerns());
        return String.join("\n", parts);
    }
}
