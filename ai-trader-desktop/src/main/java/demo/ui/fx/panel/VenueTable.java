package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.Freshness;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.VenueOffer;
import com.aresstack.aitrader.application.exchanges.VenueOffer.Standing;
import com.aresstack.aitrader.application.exchanges.VenueOffers;
import com.aresstack.aitrader.application.exchanges.VenueSession;
import com.aresstack.aitrader.application.exchanges.VenueText;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.OrderValue;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TableColumns;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The venues below the answer, the cheapest first: what the order comes to at each, how much worse that is than at the best,
 * and what is behind it. Venues whose price cannot be had now stand below, greyed.
 */
final class VenueTable {
    private final TableView<VenueOffer> table = new TableView<>();
    private final SteadyRows<VenueOffer> rows = new SteadyRows<>(table, offer -> offer.listing().id());
    private final ZoneId zone;
    private final TableColumn<VenueOffer, String> total;
    private Consumer<VenueOffer> onTaken = offer -> { }, onOpened = offer -> { };
    private Predicate<VenueOffer> filter = offer -> true;
    private VenueOffers.Answer answer;

    /** @param menu the menu of a row; the row it was opened on is the selected one of {@link #clicked()} */
    VenueTable(Node placeholder, ContextMenu menu, ZoneId zone) {
        this.zone = zone;
        table.setId("exchange-comparison");
        table.getStyleClass().add("exchange-table");
        table.setPlaceholder(placeholder);
        TableColumn<VenueOffer, String> venue = SteadyRows.column("venue", "Börse", offer -> offer.listing().venue(), offer -> Optional.of(offer.listing().venue()), this::named);
        total = SteadyRows.column("total", "Kosten", this::total, offer -> offer.value().flatMap(OrderValue::amount).map(Money::amount), null);
        for (TableColumn<VenueOffer, String> strong : List.of(venue, total)) strong.getStyleClass().add("venue-strong");
        TableColumn<VenueOffer, String> behind = SteadyRows.column("behind", "Unterschied", this::behind, offer -> offer.behind().map(Money::amount), null);
        TableColumn<VenueOffer, String> bid = SteadyRows.column("bid", "Geld", offer -> price(offer, offer.quote().bid()), offer -> offer.quote().bid().map(Quote::price),
                (cell, offer) -> marked(cell, "venue-side", offer != null && !buy()));
        TableColumn<VenueOffer, String> ask = SteadyRows.column("ask", "Brief", offer -> price(offer, offer.quote().ask()), offer -> offer.quote().ask().map(Quote::price),
                (cell, offer) -> marked(cell, "venue-side", offer != null && buy()));
        TableColumn<VenueOffer, String> spread = SteadyRows.column("spread", "Spanne", offer -> text(offer.quote().spreadPercent(), QuoteText::percent), offer -> offer.quote().spreadPercent(), null);
        TableColumn<VenueOffer, String> session = SteadyRows.column("session", "Handel", this::session, offer -> offer.session().changes(), null);
        TableColumn<VenueOffer, String> age = SteadyRows.column("age", "Stand", this::age, offer -> offer.priceTime().map(time -> Duration.between(time, now())), null);
        TableColumn<VenueOffer, String> change = SteadyRows.column("change", "Heute", offer -> text(offer.quote().changePercent(), QuoteText::signedPercent), offer -> offer.quote().changePercent(),
                (cell, offer) -> {
                    int sign = offer == null ? 0 : offer.quote().changePercent().map(value -> value.setScale(2, java.math.RoundingMode.HALF_UP).signum()).orElse(0);
                    marked(cell, "price-up", sign > 0);
                    marked(cell, "price-down", sign < 0);
                });
        // Nobody counts what is traded with a bank, and nobody trades an index; a zero would look as if nobody wanted to.
        Function<VenueOffer, Optional<BigDecimal>> traded = offer -> offer.quote().snapshot().flatMap(snapshot -> snapshot.dayVolume())
                .filter(pieces -> pieces.signum() > 0 || !offer.direct() && !index());
        TableColumn<VenueOffer, String> volume = SteadyRows.column("volume", "Volumen", offer -> text(traded.apply(offer), QuoteText::volume), traded, null);
        Function<VenueOffer, Optional<Money>> fees = offer -> offer.value().flatMap(value -> value.fee().total());
        TableColumn<VenueOffer, String> fee = SteadyRows.column("fee", "Gebühr", offer -> text(fees.apply(offer), QuoteText::money), offer -> fees.apply(offer).map(Money::amount), null);
        TableColumn<VenueOffer, String> bidSize = SteadyRows.column("bid-size", "Stück Geld", offer -> text(size(offer.quote().bid()), QuoteText::volume), offer -> size(offer.quote().bid()), null);
        TableColumn<VenueOffer, String> askSize = SteadyRows.column("ask-size", "Stück Brief", offer -> text(size(offer.quote().ask()), QuoteText::volume), offer -> size(offer.quote().ask()), null);
        TableColumn<VenueOffer, String> last = SteadyRows.column("last", "Letzter", offer -> price(offer, offer.quote().last()), offer -> offer.quote().last().map(Quote::price), null);
        TableColumn<VenueOffer, String> currency = SteadyRows.column("currency", "Währung", offer -> offer.quote().currency(), offer -> Optional.ofNullable(offer.quote().currency()), null);
        table.getColumns().addAll(List.of(venue, total, behind, bid, ask, spread, session, age, volume, change, fee, bidSize, askSize, last, currency));
        TableColumns.of(table, "venues").fills(venue, 165).always(total).together(bid, ask).optional(behind, spread, session, age, change, volume, fee, last)
                .together(bidSize, askSize).optional(currency)
                .offAtFirst(fee, last, bidSize, askSize, currency)
                .numbers(total, behind, bid, ask, spread, session, age, volume, change, fee, bidSize, askSize, last)
                .explain(total, "Was die Order dort insgesamt kostet oder bringt, mit Gebühr und in Euro")
                .explain(behind, "Um wie viel schlechter es dort ist als am besten Platz, oder warum sich der Platz gerade nicht vergleichen lässt")
                .explain(bid, "Zu diesem Kurs kannst du verkaufen").explain(ask, "Zu diesem Kurs kannst du kaufen")
                .explain(spread, "Abstand zwischen Geld und Brief in Prozent. So viel verlierst du, wenn du sofort wieder verkaufst.")
                .explain(session, "Bis wann dort gehandelt wird oder ab wann wieder").explain(age, "Wie alt der Kurs ist")
                .explain(volume, "Heute dort gehandelte Stücke. Im Direkthandel zählt sie niemand.").explain(change, "Veränderung seit dem Schluss des Vortags")
                .explain(fee, "Gebühr dieser Order nach der Preisliste deiner Bank").explain(last, "Kurs des letzten Umsatzes")
                .explain(bidSize, "Stückzahl zum Geldkurs").explain(askSize, "Stückzahl zum Briefkurs")
                .install();
        Confidential.stake(total);
        table.setRowFactory(ignored -> new Row(menu));
        table.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) clicked().ifPresent(onOpened);
        });
        table.addEventHandler(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN) clicked().ifPresent(onTaken);
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) clicked().ifPresent(onOpened);
        });
    }

    private final class Row extends TableRow<VenueOffer> {
        private final Tooltip more = new Tooltip();

        private Row(ContextMenu menu) {
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 1 && getItem() != null) onTaken.accept(getItem());
            });
            setContextMenu(menu);
            more.setOnShowing(event -> more.setText(details(getItem())));
        }

        @Override protected void updateItem(VenueOffer item, boolean empty) {
            super.updateItem(item, empty);
            boolean there = !empty && item != null;
            marked(this, "venue-inactive", there && item.standing().compareTo(Standing.BEFORE) >= 0);
            marked(this, "venue-best", there && item.rank() == 1);
            setTooltip(there ? more : null);
        }
    }

    TableView<VenueOffer> node() {
        return table;
    }

    /** The user clicked on a venue, or went to it with the arrow keys. */
    void setOnTaken(Consumer<VenueOffer> handler) {
        onTaken = handler;
    }

    /** The user double-clicked a venue. */
    void setOnOpened(Consumer<VenueOffer> handler) {
        onOpened = handler;
    }

    Optional<VenueOffer> clicked() {
        return rows.selected();
    }

    void setFilter(Predicate<VenueOffer> shown) {
        filter = Objects.requireNonNull(shown, "shown");
        fill();
    }

    /** @param selected the venue the other windows are at; its row is marked. Null leaves the mark where it is. */
    void show(VenueOffers.Answer result, ListingId selected) {
        answer = result;
        total.setText(result == null || result.order().buy() ? "Kosten" : "Erlös");
        fill();
        select(selected);
    }

    void select(ListingId id) {
        if (id != null) rows.select(id);
    }

    private void fill() {
        rows.show(answer == null ? List.of() : answer.rows().stream().filter(filter).toList());
    }

    private boolean buy() {
        return answer == null || answer.order().buy();
    }

    private boolean index() {
        return answer != null && answer.instrument().isIndex();
    }

    private Instant now() {
        return answer.at();
    }

    // ---- what stands in the cells ----

    private void named(TableCell<VenueOffer, String> cell, VenueOffer offer) {
        direct(cell, offer != null && offer.direct());
    }

    /** Behind the name of a venue: whether trading there means trading with the issuer or a partner of the bank. */
    static void direct(TableCell<?, String> cell, boolean marked) {
        if (!marked) {
            cell.setGraphic(null);
            return;
        }
        if (cell.getGraphic() != null) return;
        Label direct = new Label("direkt");
        direct.getStyleClass().add("venue-direct");
        cell.setGraphic(direct);
        cell.setContentDisplay(ContentDisplay.RIGHT);
        cell.setGraphicTextGap(6);
        cell.setAlignment(Pos.CENTER_LEFT);
    }

    /** A venue of unknown fee among others whose fee is known can only be dearer than its price says. */
    private String total(VenueOffer offer) {
        String amount = VenueText.amount(offer).orElse(QuoteText.MISSING);
        boolean open = offer.value().filter(value -> value.value().isPresent() && value.total().isEmpty()).isPresent();
        return open && !answer.feesMissing() ? (buy() ? "ab " : "bis ") + amount : amount;
    }

    private String behind(VenueOffer offer) {
        return offer.rank() == 1 || index() ? "" : offer.behind().map(difference -> difference.amount().abs().compareTo(new BigDecimal("0.005")) < 0 ? "gleich"
                : (buy() ? "+" : "−") + QuoteText.money(difference)).or(() -> VenueText.apart(offer)).orElse("");
    }

    private static String price(VenueOffer offer, Optional<Quote> quote) {
        return quote.map(found -> QuoteText.price(found.price(), offer.quote().currency())).orElse(QuoteText.MISSING);
    }

    private static Optional<BigDecimal> size(Optional<Quote> quote) {
        return quote.map(Quote::size).filter(size -> size.signum() > 0);
    }

    private String session(VenueOffer offer) {
        String said = QuoteText.session(offer.session(), now(), zone);
        if (!said.isEmpty()) return said;
        return offer.session().state() == VenueSession.State.UNKNOWN && offer.quote().freshness().usable() ? "läuft" : QuoteText.MISSING;
    }

    private String age(VenueOffer offer) {
        if (offer.quote().freshness() == Freshness.FAILED) return "nicht erreichbar";
        return offer.priceTime().map(time -> QuoteText.age(time, now(), zone)).orElse(QuoteText.MISSING);
    }

    /** Everything about one venue in words, for its tooltip. */
    private String details(VenueOffer offer) {
        if (offer == null || answer == null) return "";
        List<String> lines = new ArrayList<>();
        lines.add(offer.listing().venue() + (offer.direct() ? ": Handel direkt mit dem Emittenten oder einem Partner deiner Bank" : ""));
        offer.price().ifPresent(price -> {
            String fee = offer.value().filter(value -> value.value().isPresent()).map(value -> VenueText.fee(offer, buy()).orElse("Gebühr unbekannt")).orElse("");
            lines.add(VenueText.pieces(answer.order().quantity()) + " zu " + VenueText.each(price.price(), offer.quote().currency()) + (fee.isEmpty() ? "" : ", " + fee));
        });
        offer.value().filter(OrderValue::converted).flatMap(OrderValue::rate).ifPresent(rate -> lines.add("Umgerechnet mit " + rate.describe()));
        VenueText.spread(offer.quote()).ifPresent(spread -> lines.add("Spanne " + spread));
        // That nobody sells an index there now would sound as if somebody else did.
        if (!index()) {
            VenueText.caution(offer, buy(), now(), zone).ifPresent(caution -> lines.add(Character.toUpperCase(caution.charAt(0)) + caution.substring(1)));
        }
        offer.quote().error().ifPresent(lines::add);
        return String.join("\n", lines);
    }

    private static <T> String text(Optional<T> value, Function<T, String> format) {
        return value.map(format).orElse(QuoteText.MISSING);
    }

    private static void marked(Node node, String style, boolean marked) {
        StyleSwitch.set(node, style, marked);
    }
}
