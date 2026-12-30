package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.TradeSize;
import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ContextMenuEvent;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * What an idea can be followed with, the product the user usually trades first: what one piece costs, what it makes
 * at the target and at the stop, and how many pieces the risk per trade allows. The chosen line is the one the
 * buttons above act on.
 */
final class ProductTable extends TableView<ProductTable.Way> {
    private static final double ROW = 24, HEADER = 26;

    private boolean filling;
    /** Whether the user chose the line; then the same kind stays chosen for the next idea. */
    private boolean meant;
    private BiConsumer<Way, ContextMenuEvent> onMenu = (way, event) -> { };

    /**
     * One way to follow the idea.
     *
     * @param product {@code null} for the share itself
     * @param chance  what is won at the target, in percent of the stake
     * @param risk    what is lost at the stop, in percent of the stake
     * @param paper   where a real product is found and what it costs to trade; empty for the others
     * @param today   whether the price is one of today
     */
    record Way(TraderProfile.Product kind, IdeaProduct product, String name, double price, String currency, double chance, double risk,
               Optional<PositionSize> size, String basis, String paper, boolean today) {
        /** Whether exactly this can be bought. */
        boolean real() {
            return product == null || !product.typical();
        }

        BigDecimal quantity() {
            return size.map(PositionSize::quantity).orElse(null);
        }

        /** The limit for a purchase; {@code null} when the price is one of days ago. */
        BigDecimal limit() {
            return today ? BigDecimal.valueOf(price) : null;
        }
    }

    ProductTable() {
        setId("idea-products");
        setAccessibleText("Womit");
        TableColumn<Way, String> name = column("Womit", 210, Way::name);
        TableColumn<Way, String> price = column("Preis", 66, way -> IdeaText.price(way.price(), way.currency()));
        TableColumn<Way, String> target = column("Am Ziel", 64, way -> IdeaText.whole(way.chance()));
        TableColumn<Way, String> stop = column("Am Stopp", 66, way -> IdeaText.whole(-way.risk()));
        TableColumn<Way, String> pieces = column("Stück", 56, way -> way.size().map(size -> IdeaText.number(size.quantity().doubleValue(), 0)).orElse("–"));
        TableColumn<Way, String> stake = column("Einsatz", 70, way -> way.size().map(size -> euros(size.stake())).orElse("–"));
        TableColumn<Way, String> loss = column("Verlust", 66, way -> way.size().map(size -> euros(size.loss())).orElse("–"));
        getColumns().addAll(List.of(name, price, target, stop, pieces, stake, loss));
        TableColumns.of(this, "idea-products").always(name, target, stop, pieces).fills(name, 210).optional(price, stake, loss)
                .numbers(price, target, stop, pieces, stake, loss)
                .explain(target, "Was ein Verkauf bringt, wenn die Aktie am letzten Tag der Idee am Ziel steht.")
                .explain(stop, "Was verloren geht, wenn die Aktie am letzten Tag der Idee am Stopp steht.")
                .explain(pieces, "So viele Stück, dass am Stopp nicht mehr verloren geht, als du in „Mein Handel“ für einen Handel erlaubst.")
                .explain(loss, "Was am Stopp verloren geht, wenn du so viele Stück kaufst.")
                .install();
        setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(Way way, boolean empty) {
                super.updateItem(way, empty);
                setTooltip(empty || way == null || way.basis().isEmpty() ? null : IdeaList.tip(way.basis()));
            }
        });
        setFixedCellSize(ROW);
        setMinWidth(0);
        getSelectionModel().selectedItemProperty().addListener((observable, before, now) -> {
            if (!filling) meant = now != null;
        });
        setOnContextMenuRequested(event -> {
            Way way = getSelectionModel().getSelectedItem();
            if (way != null && way.product() != null && way.real()) onMenu.accept(way, event);
            event.consume();
        });
    }

    /** What a right-click on a product that can be bought opens. */
    void setOnMenu(BiConsumer<Way, ContextMenuEvent> handler) {
        onMenu = handler;
    }

    private static TableColumn<Way, String> column(String title, double width, Function<Way, String> text) {
        TableColumn<Way, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(text.apply(cell.getValue())));
        column.setPrefWidth(width);
        column.setSortable(false);
        return column;
    }

    private static String euros(Money amount) {
        return IdeaText.number(amount.amount().doubleValue(), 0) + " €";
    }

    /**
     * One line for the share and for each kind of product: what the market offers now, else what the idea was made with.
     *
     * @param euros euros for one unit of the share's currency; {@code null} when unknown
     */
    static List<Way> ways(TradeIdea idea, List<MarketProducts.Offer> market, TraderProfile profile, Double euros, LocalDate today) {
        List<Way> ways = new ArrayList<>();
        for (TraderProfile.Product kind : TraderProfile.Product.values()) {
            Optional<MarketProducts.Offer> now = market.stream().filter(offer -> offer.product().kind() == kind).findFirst();
            now.map(MarketProducts.Offer::product).or(() -> idea.product(kind)).ifPresent(product ->
                    ways.add(way(product, now.flatMap(MarketProducts.Offer::dear), profile, today)));
        }
        // With the share itself nobody here follows a falling price.
        if (idea.direction() == IdeaDirection.RISING) ways.add(new Way(TraderProfile.Product.SHARE, null, "Aktie", idea.levels().entry().doubleValue(),
                idea.security().currency(), idea.levels().chancePercent(), idea.levels().riskPercent(), TradeSize.share(profile, idea.levels(), euros, null), "", "", true));
        ways.sort(Comparator.comparing((Way way) -> way.kind() != profile.preferred()).thenComparing(Way::kind));
        return ways;
    }

    private static Way way(IdeaProduct product, Optional<VolatilityComparison> dear, TraderProfile profile, LocalDate today) {
        String paper = IdeaText.paper(product) + dear.map(compared -> ", " + compared.level().label() + " bewertet").orElse("");
        String basis = IdeaText.product(product) + "\n" + IdeaText.basis(product) + dear.map(compared -> "\n" + compared.explanation()).orElse("");
        return new Way(product.kind(), product, IdeaText.shortly(product), product.price(), product.currency(), product.chancePercent(), product.riskPercent(),
                TradeSize.product(profile, product, null), basis, paper, product.day().equals(today));
    }

    void show(List<Way> ways) {
        TraderProfile.Product kept = meant ? kind(getSelectionModel().getSelectedItem()) : null;
        filling = true;
        try {
            getItems().setAll(ways);
            double height = HEADER + ROW * ways.size() + 2;
            setMinHeight(height);
            setPrefHeight(height);
            setMaxHeight(height);
            // The first one that can really be bought: the buttons above are about it.
            getSelectionModel().select(ways.stream().filter(way -> way.kind() == kept).findFirst()
                    .or(() -> ways.stream().filter(Way::real).findFirst()).orElse(ways.isEmpty() ? null : ways.getFirst()));
        } finally {
            filling = false;
        }
    }

    private static TraderProfile.Product kind(Way way) {
        return way == null ? null : way.kind();
    }

    /** The kind of product to look for on the market: the chosen one, else the first there is; empty for none. */
    Optional<TraderProfile.Product> wanted() {
        Way chosen = getSelectionModel().getSelectedItem();
        if (chosen != null && chosen.product() != null) return Optional.of(chosen.kind());
        return getItems().stream().filter(way -> way.product() != null).map(Way::kind).findFirst();
    }

    ReadOnlyObjectProperty<Way> chosenProperty() {
        return getSelectionModel().selectedItemProperty();
    }
}
