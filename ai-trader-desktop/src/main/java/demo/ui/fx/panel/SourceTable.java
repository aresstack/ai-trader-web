package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.Freshness;
import com.aresstack.aitrader.application.exchanges.KnownPrice;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TableColumns;
import javafx.scene.control.ContextMenu;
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
import java.util.Optional;
import java.util.function.Consumer;

/**
 * What everybody says a security is worth, the most reliable first: the price, how far it is from the one on screen, how old it
 * is, and what to know about it. The venue on screen is the selected row; a click on another one takes that one.
 */
final class SourceTable {
    private final TableView<KnownPrice> table = new TableView<>();
    private final SteadyRows<KnownPrice> rows = new SteadyRows<>(table, SourceTable::key);
    private final ZoneId zone;
    private final Consumer<Listing> taken;
    private Instant now = Instant.EPOCH;
    private ListingId shown;
    /** The row a menu was opened on. */
    private KnownPrice pointed;

    /**
     * @param menu  the menu of a row, see {@link #pointed()}
     * @param taken the user clicked on a venue, or went to it with the arrow keys
     */
    SourceTable(ContextMenu menu, Consumer<Listing> taken, ZoneId zone) {
        this.zone = zone;
        this.taken = taken;
        table.setId("price-sources");
        table.getStyleClass().add("exchange-table");
        TableColumn<KnownPrice, String> source = SteadyRows.column("source", "Quelle", KnownPrice::source, price -> Optional.of(price.source()),
                (cell, price) -> VenueTable.direct(cell, price != null && price.direct()));
        TableColumn<KnownPrice, String> price = SteadyRows.column("price", "Kurs", row -> row.price().map(value -> QuoteText.price(value, row.currency())).orElse(QuoteText.MISSING),
                KnownPrice::price, null);
        TableColumn<KnownPrice, String> away = SteadyRows.column("away", "Abweichung", this::away, KnownPrice::away, null);
        TableColumn<KnownPrice, String> age = SteadyRows.column("age", "Stand", row -> row.price().flatMap(value -> row.at()).map(at -> QuoteText.age(at, now, zone)).orElse(QuoteText.MISSING),
                row -> row.at().map(at -> Duration.between(at, now)), null);
        TableColumn<KnownPrice, String> remark = SteadyRows.column("remark", "Hinweis", KnownPrice::remark, row -> Optional.of(row.remark()).filter(words -> !words.isEmpty()), null);
        table.getColumns().addAll(List.of(source, price, away, age, remark));
        TableColumns.of(table, "price-sources").fills(source, 150).always(price, age).optional(away, remark).numbers(price, away, age)
                .explain(source, "Wer diesen Kurs nennt. Ein Klick auf einen Handelsplatz übernimmt ihn in Chart und Order.")
                .explain(price, "Was dort zuletzt bezahlt wurde. Bei einem Schein: was dir dort jemand dafür zahlt.")
                .explain(away, "Um wie viel Prozent er höher oder niedriger ist als der Kurs oben")
                .explain(age, "Wie alt der Kurs ist").explain(remark, "Was du über diesen Kurs wissen solltest")
                .install();
        table.setRowFactory(ignored -> new Row(menu));
        table.addEventHandler(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN) rows.selected().ifPresent(this::take);
        });
    }

    private final class Row extends TableRow<KnownPrice> {
        private final Tooltip more = new Tooltip();

        private Row(ContextMenu menu) {
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 1 && getItem() != null) take(getItem());
            });
            setOnContextMenuRequested(event -> pointed = getItem());
            setContextMenu(menu);
            more.setOnShowing(event -> more.setText(details(getItem())));
        }

        @Override protected void updateItem(KnownPrice item, boolean empty) {
            super.updateItem(item, empty);
            boolean there = !empty && item != null;
            StyleSwitch.set(this, "venue-inactive", there && (item.price().isEmpty() || item.freshness() != Freshness.CURRENT && item.freshness() != Freshness.DELAYED));
            setTooltip(there ? more : null);
        }
    }

    TableView<KnownPrice> node() {
        return table;
    }

    /** The row the menu was opened on. */
    Optional<KnownPrice> pointed() {
        return Optional.ofNullable(pointed);
    }

    /** @param venue the one on screen */
    void show(List<KnownPrice> prices, ListingId venue, Instant now) {
        this.now = now;
        shown = venue;
        rows.show(prices);
        rows.select(shown);
    }

    /** Nobody can trade at a source that is no venue; a click there changes nothing. */
    private void take(KnownPrice price) {
        price.listing().ifPresentOrElse(taken, () -> rows.select(shown));
    }

    private static Object key(KnownPrice price) {
        return price.listing().<Object>map(Listing::id).orElse(price.source());
    }

    private String away(KnownPrice row) {
        if (row.listing().filter(venue -> venue.id().equals(shown)).isPresent()) return "";
        return row.away().map(gap -> gap.setScale(2, java.math.RoundingMode.HALF_UP).compareTo(BigDecimal.ZERO) == 0 ? "gleich" : QuoteText.signedPercent(gap)).orElse(QuoteText.MISSING);
    }

    private String details(KnownPrice price) {
        if (price == null) return "";
        List<String> lines = new ArrayList<>();
        lines.add(price.said(now, zone));
        if (price.direct()) lines.add("Handel direkt mit dem Emittenten oder einem Partner deiner Bank");
        lines.addAll(price.details());
        return String.join("\n", lines);
    }
}
