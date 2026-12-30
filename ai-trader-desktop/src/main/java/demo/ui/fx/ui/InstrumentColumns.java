package demo.ui.fx.ui;

import com.aresstack.aitrader.application.chart.ShortName;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentCode;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.present.AdvisorMay;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Which security a row is about, in the depot and in the list of orders alike: the columns WKN, Name and ISIN. One of
 * them is always there. At first it is the WKN, the shortest, and it is the one that stays when several are wanted and
 * the room does not suffice. The tooltip of a row says the rest ({@link #describe}). A warrant is called by what it is,
 * "Call auf Demo Industrie 78,00 €, bis 19.06.2026", not by its issuer.
 */
public final class InstrumentColumns<S> {
    private final Function<S, Optional<Instrument>> instrument;
    private final Function<S, String> otherwise;
    private final Supplier<ProductLinks> links;
    private final TableColumn<S, String> wkn = column("WKN", this::code);
    private final TableColumn<S, String> name = column("Name", row -> names(row).getFirst());
    private final TableColumn<S, String> isin = column("ISIN", row -> instrumentOf(row).map(InstrumentCode::isin).filter(text -> !text.isEmpty()).orElse("–"));

    /**
     * @param otherwise what to call a row whose instrument is not known, or not yet
     * @param links     asked for every row that is drawn, so it may change
     */
    public InstrumentColumns(Function<S, Optional<Instrument>> instrument, Function<S, String> otherwise, Supplier<ProductLinks> links) {
        this.instrument = instrument;
        this.otherwise = otherwise;
        this.links = links;
        name.setCellFactory(ignored -> new NameCell());
    }

    /** In the order in which they stand in the table. */
    public List<TableColumn<S, String>> columns() {
        return List.of(wkn, name, isin);
    }

    /** The table keeps whatever is switched on and is scrolled sideways; of these columns one stays at its left edge. */
    public TableColumns install(TableColumns columns) {
        return columns.names(wkn, name, isin).scrolls().offAtFirst(name, isin).fills(name)
                .explain(wkn, "Kurze Nummer des Wertpapiers. Hat es keine, steht hier die ISIN oder der Name.");
    }

    /** Everything that tells what the row is about, for its tooltip. */
    public String describe(S row) {
        Instrument known = instrumentOf(row).orElse(null);
        if (known == null) return otherwise.apply(row);
        ProductLink link = links.get().find(known);
        return (link.known() ? ProductText.describe(link) + "\n" : "") + InstrumentText.details(known);
    }

    private Optional<Instrument> instrumentOf(S row) {
        return row == null ? Optional.empty() : instrument.apply(row);
    }

    /** Never empty: the WKN, else the ISIN, else the name. */
    private String code(S row) {
        Instrument known = instrumentOf(row).orElse(null);
        if (known == null) return otherwise.apply(row);
        String number = InstrumentCode.wkn(known);
        if (number.isEmpty()) number = InstrumentCode.isin(known);
        return number.isEmpty() ? names(row).getFirst() : number;
    }

    /** What the row is called, the longest form first. */
    private List<String> names(S row) {
        Instrument known = instrumentOf(row).orElse(null);
        if (known == null) return List.of(otherwise.apply(row));
        ProductLink link = links.get().find(known);
        if (link.known()) {
            String share = ShortName.of(link.subject());
            return List.of(ProductText.name(link, share), ProductText.kind(link) + " " + share);
        }
        return known.name().isBlank() ? List.of(otherwise.apply(row)) : List.of(known.name(), ShortName.of(known));
    }

    private static <S> TableColumn<S, String> column(String title, Function<S, String> value) {
        TableColumn<S, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    /** The longest name there is room for. */
    private final class NameCell extends TableCell<S, String> {
        private List<String> names = List.of();

        @Override protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            S row = empty || getTableRow() == null ? null : getTableRow().getItem();
            names = row == null ? List.of() : names(row);
            AdvisorMay.read(this, row == null ? null : names.getFirst());
            setText(row == null ? null : names.getFirst());
        }

        @Override protected void layoutChildren() {
            if (!names.isEmpty()) {
                double room = getWidth() - snappedLeftInset() - snappedRightInset();
                String fitting = names.stream().filter(name -> TextWidths.of(name, getFont()) <= room).findFirst().orElse(names.getLast());
                if (!fitting.equals(getText())) setText(fitting);
            }
            super.layoutChildren();
        }
    }
}
