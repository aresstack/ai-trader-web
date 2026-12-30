package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the user has to do with this security: pieces in the depot, warrants on it, and the alarms set on it. */
final class PositionCard extends Card {
    private static final int ROWS = 4;

    /**
     * A warrant or certificate on this security that lies in the depot.
     *
     * @param gain percent since the purchase at the running price; null while it is unknown
     */
    private record Product(ProductLink link, AccountPosition position, Double gain) {
    }

    private final Label worth = Bits.whole("", "second");
    private final Label gain = Bits.move(null);
    private final Node value = Bits.line(8, worth, gain);
    private final VBox products = new VBox(3);
    private final VBox alarms = new VBox(3);
    private final ChangeListener<AccountPortfolio> changed = (property, before, now) -> again();
    private final List<Subscription> heard = new ArrayList<>();
    /** The products shown here stand everywhere in the program as this service says. */
    private final Map<String, Subscription> followed = new HashMap<>();
    private final Map<String, ProductSituation> situations = new HashMap<>();
    private List<Product> shownProducts = List.of();
    private List<String> shownAlarms = List.of();
    private StockBriefing briefing;

    PositionCard(PageActions page) {
        super(BriefingCard.POSITION, page);
        content(value, products, alarms);
        Confidential.mark(this);
        details(PanelKind.PORTFOLIO, "Depot öffnen");
        if (page.desk().context().accountOverview() != null) page.desk().context().accountOverview().portfolioProperty().addListener(changed);
        page.desk().context().research().find(AlertDesk.class).ifPresent(desk -> heard.add(desk.onChange(() -> Platform.runLater(this::again))));
        heard.add(page.desk().links().onChange(link -> Platform.runLater(this::again)));
    }

    private void again() {
        if (briefing != null) show(briefing);
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[0];
    }

    @Override double usualHeight() {
        return 92;
    }

    @Override Answer fill(StockBriefing next) {
        briefing = next;
        Instrument instrument = next.subject().instrument();
        AccountPosition held = held(instrument);
        List<Product> onIt = productsOn(instrument);
        follow(onIt);
        List<String> set = page().desk().context().research().find(AlertDesk.class).map(desk -> desk.alerts(instrument).stream().map(alert -> alert.text()).toList()).orElse(List.of());
        if (!onIt.equals(shownProducts)) {
            shownProducts = onIt;
            products.getChildren().setAll(onIt.stream().limit(ROWS).map(this::row).toList());
        }
        if (!set.equals(shownAlarms)) {
            shownAlarms = List.copyOf(set);
            alarms.getChildren().setAll(set.stream().limit(ROWS).map(text -> Bits.line(6, Bits.symbol(Icons.BELL), Bits.wide(Bits.wrapped(text)))).toList());
        }
        show(products, !onIt.isEmpty());
        show(alarms, !set.isEmpty());
        // How a warrant stands is told by the card about it, from running prices.
        BigDecimal now = held == null || next.subject().form() == SecurityForm.DERIVATIVE ? null : worth(held, next);
        show(value, now != null);
        if (held == null) {
            if (!onIt.isEmpty()) return Answer.of("Du hast " + (onIt.size() == 1 ? "einen Schein" : onIt.size() + " Scheine") + " darauf");
            return set.isEmpty() ? Answer.none("Nichts im Depot, kein Alarm", "") : Answer.of("Nichts im Depot");
        }
        if (now != null) {
            worth.setText("Wert " + BriefingText.price(now, currency()));
            Double percent = gain(held, now);
            Bits.move(gain, percent);
            show(gain, percent != null);
            Bits.tip(gain, "Gewinn oder Verlust seit dem Kauf");
        }
        return Answer.of("Du hast " + pieces(held), held.averageCost() == null || held.averageCost().signum() <= 0 ? ""
                : "Gekauft im Schnitt zu " + BriefingText.price(held.averageCost(), "EUR"));
    }

    /** One warrant: what it is, how it stands since the purchase; a click shows it on this page. */
    private Node row(Product product) {
        Label name = Bits.text(product.link().type().label());
        name.setMinWidth(0);
        HBox row = Bits.line(6, Bits.symbol(Icons.WALLET), Bits.wide(name), Bits.whole(pieces(product.position()), "small"), Bits.move(product.gain()));
        Bits.tip(row, ProductText.describe(product.link()));
        return Bits.click(row, () -> page().go(product.position().instrumentId()));
    }

    private static String pieces(AccountPosition held) {
        return BriefingText.number(held.quantity(), 3) + " Stück";
    }

    private String currency() {
        String currency = page().desk().context().accountOverview().portfolioProperty().get().currency();
        return currency == null ? "EUR" : currency;
    }

    private List<AccountPosition> positions() {
        if (page().desk().context().accountOverview() == null) return List.of();
        AccountPortfolio portfolio = page().desk().context().accountOverview().portfolioProperty().get();
        if (portfolio == null) return List.of();
        return portfolio.positions().stream().filter(position -> position.instrumentId() != null && !position.instrumentId().isBlank()
                && position.quantity() != null && position.quantity().signum() != 0).toList();
    }

    private AccountPosition held(Instrument instrument) {
        return positions().stream().filter(position -> position.instrumentId().equals(instrument.id())
                || !instrument.isin().isBlank() && position.instrumentId().equalsIgnoreCase(instrument.isin())).findFirst().orElse(null);
    }

    private List<Product> productsOn(Instrument underlying) {
        InstrumentRef wanted = InstrumentRef.of(underlying);
        List<Product> found = new ArrayList<>();
        for (AccountPosition position : positions()) {
            ProductLink link = page().desk().links().find(new InstrumentRef(position.instrumentId(), "", "", ""));
            if (link.known() && InstrumentRef.of(link.subject()).sameInstrument(wanted)) found.add(new Product(link, position, gain(situations.get(position.instrumentId()))));
        }
        return found;
    }

    private static Double gain(ProductSituation situation) {
        return situation == null ? null : situation.profitShare().map(share -> share.doubleValue() * 100).orElse(null);
    }

    /** Keeps an eye on exactly the products shown here. */
    private void follow(List<Product> products) {
        ProductSituations service = page().desk().context().research().find(ProductSituations.class).orElse(null);
        if (service == null) return;
        List<String> wanted = products.stream().limit(ROWS).map(product -> product.position().instrumentId()).toList();
        followed.entrySet().removeIf(entry -> {
            if (wanted.contains(entry.getKey())) return false;
            entry.getValue().close();
            situations.remove(entry.getKey());
            return true;
        });
        products.stream().limit(ROWS).filter(product -> !followed.containsKey(product.position().instrumentId())).forEach(product -> {
            String id = product.position().instrumentId();
            followed.put(id, service.follow(product.link().instrument(), situation -> Platform.runLater(() -> {
                if (!followed.containsKey(id)) return;
                Double before = gain(situations.put(id, situation));
                if (!java.util.Objects.equals(before, gain(situation))) again();
            })));
        });
    }

    /** At the running price where it is in the currency of the depot, else what the depot says. */
    private BigDecimal worth(AccountPosition held, StockBriefing next) {
        return next.price() != null && next.currency().equalsIgnoreCase(currency()) ? held.quantity().multiply(next.price()) : held.netValue();
    }

    private static Double gain(AccountPosition held, BigDecimal worth) {
        if (worth == null || held.averageCost() == null || held.averageCost().signum() <= 0) return null;
        BigDecimal paid = held.averageCost().multiply(held.quantity());
        return paid.signum() <= 0 ? null : (worth.doubleValue() / paid.doubleValue() - 1) * 100;
    }

    @Override String text() {
        List<String> lines = new ArrayList<>(List.of(super.text()));
        shownProducts.forEach(product -> lines.add(ProductText.describe(product.link()) + ", " + pieces(product.position())));
        shownAlarms.forEach(alarm -> lines.add("Alarm: " + alarm));
        return String.join("\n", lines);
    }

    @Override void close() {
        super.close();
        heard.forEach(Subscription::close);
        followed.values().forEach(Subscription::close);
        followed.clear();
        if (page().desk().context().accountOverview() != null) page().desk().context().accountOverview().portfolioProperty().removeListener(changed);
    }
}
