package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.ProductFigures;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.practice.Numbers;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Lets the user think of an order for a warrant, knock-out or certificate in prices of the share behind it. To every
 * price of the product belongs a field with the price of the underlying that brings it there today; either of the two
 * may be typed, the other one follows. For a share there is nothing to see.
 *
 * <pre>{@code
 * UnderlyingPrices.of(context.research()).ifPresent(prices -> {
 *     row.getChildren().add(prices.beside(limit, () -> buying));   // for every field with a price
 *     prices.show(instrument);                                     // whenever another security is shown
 * });
 * }</pre>
 */
public final class UnderlyingPrices implements AutoCloseable {
    /** For {@link #until}: the order has no last day. */
    public static final LocalDate OPEN = LocalDate.MAX;

    private final ProductDesk desk;
    private final List<Pair> pairs = new ArrayList<>();
    private final ReadOnlyBooleanWrapper present = new ReadOnlyBooleanWrapper();
    private final ReadOnlyStringWrapper name = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper unit = new ReadOnlyStringWrapper("");
    private Instrument shown;
    private Subscription following;
    private ProductSituation situation;
    private LocalDate until;
    private boolean writing;

    /** Empty without the services of a running program. */
    public static Optional<UnderlyingPrices> of(ResearchServices services) {
        return services == null ? Optional.empty() : services.find(ProductDesk.class).map(UnderlyingPrices::new);
    }

    private UnderlyingPrices(ProductDesk desk) {
        this.desk = desk;
    }

    // ── For the window ──────────────────────────────────────────

    /** Whether the security shown is a product, so that there is a price behind its price. */
    public ReadOnlyBooleanProperty presentProperty() {
        return present.getReadOnlyProperty();
    }

    /** What stands behind the product, for a label: "Aktie", "Index". */
    public ReadOnlyStringProperty nameProperty() {
        return name.getReadOnlyProperty();
    }

    /**
     * The field that belongs to a price of the product, without any label.
     *
     * @param purchase whether the product is bought for this price; asked whenever something changes
     */
    public TextField field(TextField price, BooleanSupplier purchase) {
        Pair pair = new Pair(price, purchase);
        pairs.add(pair);
        return pair.level;
    }

    /** The same field with its name, to stand behind the price in one row; it takes no room for a share. */
    public Node beside(TextField price, BooleanSupplier purchase) {
        Label before = new Label();
        before.textProperty().bind(name);
        before.setMinWidth(Region.USE_PREF_SIZE);
        Label after = new Label();
        after.textProperty().bind(unit);
        after.setMinWidth(Region.USE_PREF_SIZE);
        after.managedProperty().bind(unit.isNotEmpty());
        TextField level = field(price, purchase);
        HBox.setHgrow(level, Priority.ALWAYS);
        HBox row = new HBox(4, before, level, after);
        row.setAlignment(Pos.CENTER_LEFT);
        row.visibleProperty().bind(present);
        row.managedProperty().bind(present);
        // A greyed-out field cannot say why; the row around it can.
        Tooltip.install(row, pairs.getLast().tip);
        return row;
    }

    /** Turns to another security; null for none. */
    public void show(Instrument instrument) {
        if (Objects.equals(id(instrument), id(shown))) return;
        stop();
        shown = instrument;
        situation = null;
        for (Pair pair : pairs) pair.clear();
        ProductLink link = instrument == null ? null : desk.links().find(instrument);
        name(link);
        if (link != null && link.product()) {
            following = desk.situations().follow(instrument, now -> Platform.runLater(() -> {
                if (shown == instrument) take(now);
            }));
        }
        refresh();
    }

    /** The last day the order counts; null for today only, {@link #OPEN} for an order without end. */
    public void until(LocalDate day) {
        if (Objects.equals(day, until)) return;
        until = day;
        pairs.forEach(Pair::explain);
    }

    /** Purchase or sale may have changed: whichever price the user has named stays, the other one follows. */
    public void refresh() {
        pairs.forEach(Pair::follow);
    }

    private void take(ProductSituation now) {
        situation = now;
        name(now.link());
        for (Pair pair : pairs) {
            // A price in an order never changes by itself, only what is said about it.
            if (pair.named) pair.explain();
            else pair.follow();
        }
    }

    private void name(ProductLink link) {
        present.set(link != null && link.product());
        name.set(link == null || !link.product() ? "" : link.known() ? noun(link) : "Basiswert");
        // Its currency is worth a word only where it is not that of the order.
        boolean other = situation != null && link != null && link.known() && !link.subject().isIndex() && !situation.underlyingCurrency().isEmpty()
                && !situation.underlyingCurrency().equalsIgnoreCase(situation.currency());
        unit.set(other ? AlertText.unit(situation.underlyingCurrency()) : "");
    }

    private static String noun(ProductLink link) {
        return ProductText.underlying(link.subject()).substring(4);
    }

    @Override public void close() {
        stop();
        shown = null;
    }

    private void stop() {
        if (following != null) following.close();
        following = null;
    }

    private static String id(Instrument instrument) {
        return instrument == null ? null : instrument.id();
    }

    // ── One price and what lies behind it ───────────────────────

    private final class Pair {
        private final TextField price;
        private final TextField level = new TextField();
        private final BooleanSupplier purchase;
        private final Tooltip tip = new Tooltip();
        /** The user has typed the price of the underlying; it stays as it is until the price of the product is changed. */
        private boolean named;

        Pair(TextField price, BooleanSupplier purchase) {
            this.price = price;
            this.purchase = purchase;
            level.setPrefColumnCount(5);
            if (price.getId() != null) level.setId(price.getId() + "-underlying");
            level.setTooltip(tip);
            price.textProperty().addListener((observable, before, now) -> {
                if (writing) return;
                named = false;
                follow();
            });
            level.textProperty().addListener((observable, before, now) -> {
                if (writing) return;
                named = true;
                follow();
            });
            follow();
        }

        void clear() {
            named = false;
            write(level, "");
        }

        /** Fills in the price the user has not named. */
        void follow() {
            if (named) write(price, Numbers.positive(level.getText()).flatMap(this::priceAt).map(Numbers::price).orElse(""));
            else write(level, Numbers.positive(price.getText()).flatMap(this::levelAt).map(value -> ProductFigures.number(value, 2)).orElse(""));
            explain();
        }

        private Optional<BigDecimal> priceAt(BigDecimal underlying) {
            if (situation == null) return Optional.empty();
            return (purchase.getAsBoolean() ? situation.costAt(underlying, situation.today()) : situation.priceAt(underlying, situation.today()))
                    .map(value -> value.setScale(value.compareTo(BigDecimal.ONE) < 0 ? 3 : 2, RoundingMode.HALF_UP)).filter(value -> value.signum() > 0);
        }

        private Optional<BigDecimal> levelAt(BigDecimal product) {
            if (situation == null) return Optional.empty();
            return purchase.getAsBoolean() ? situation.underlyingForCost(product, situation.today()) : situation.underlyingAt(product, situation.today());
        }

        void explain() {
            String gap = gap();
            level.setDisable(!gap.isEmpty());
            if (!gap.isEmpty()) {
                level.setPromptText("");
                tip.setText(gap);
                return;
            }
            String now = situation.underlying().map(value -> ProductFigures.number(value, 2)).orElse("");
            level.setPromptText(now);
            String share = ProductText.underlying(situation.link().subject());
            String follows = "Tippst du hier einen Kurs ein, folgt der Preis " + ProductText.possessive(ProductText.product(situation.link())) + ".";
            tip.setText(Numbers.positive(price.getText()).map(value -> ProductText.order(situation, purchase.getAsBoolean(), value, last()))
                    .orElse("Kurs " + ProductText.possessive(share) + ", jetzt " + situation.underlying().map(value -> AlertText.price(value, situation.underlyingCurrency())).orElse("unbekannt") + ".")
                    + "\n" + follows);
        }

        /** Why nothing can be worked out; empty when it can. */
        private String gap() {
            if (situation == null) return "Der Kurs wird geladen.";
            if (situation.knockedOut()) return ProductText.sentence(situation);
            return situation.gap();
        }
    }

    private LocalDate last() {
        return OPEN.equals(until) ? situation.today().plusMonths(1) : until;
    }

    private void write(TextField field, String text) {
        if (field.getText().equals(text)) return;
        writing = true;
        try {
            field.setText(text);
        } finally {
            writing = false;
        }
    }
}
