package demo.ui.fx.practice;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import demo.ui.fx.account.AccountDisplay;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.InstrumentColumns;
import demo.ui.fx.ui.TableColumns;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.stage.Modality;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * The books of a practice account, the newest line first: every purchase, sale, dividend and what it cost. What happens
 * while the window is open appears in it.
 */
final class PracticeBookings implements AutoCloseable {
    private final PracticeDesk desk;
    private final PracticeBroker broker;
    private final AccountId account;
    /** The newest first; the table sorts them as the user wishes. */
    private final ObservableList<PracticeBooking> lines = FXCollections.observableArrayList();
    private final TableView<PracticeBooking> table = new TableView<>();
    private final InstrumentColumns<PracticeBooking> instruments;
    private final TableColumns columns;
    private final List<Subscription> subscriptions;

    static void show(PracticeDesk desk, AccountId account, Window owner) {
        PracticeBookings books = new PracticeBookings(desk, account);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Buchungen · " + AccountDisplay.identifier(account));
        dialog.initOwner(owner);
        dialog.initModality(Modality.NONE);
        dialog.setResizable(true);
        dialog.getDialogPane().getButtonTypes().setAll(new ButtonType("Schließen", ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.getDialogPane().setContent(books.table);
        dialog.getDialogPane().setPrefSize(860, 420);
        dialog.setOnHidden(event -> books.close());
        Dialogs.decorate(dialog);
        dialog.show();
    }

    private PracticeBookings(PracticeDesk desk, AccountId account) {
        this.desk = desk;
        this.broker = desk.broker();
        this.account = account;
        instruments = new InstrumentColumns<>(this::instrument, PracticeBooking::instrumentId, desk::links);
        table.setId("practice-bookings");
        table.setPlaceholder(new EmptyState(Icons.LIST, "Noch keine Buchungen."));
        table.setRowFactory(ignored -> new Row());
        SortedList<PracticeBooking> sorted = new SortedList<>(lines);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        columns = configure();
        read();
        subscriptions = List.of(
                broker.onReport(changed -> {
                    if (changed.equals(account)) Platform.runLater(this::read);
                }),
                desk.links().onChange(link -> Platform.runLater(() -> {
                    table.refresh();
                    columns.refresh();
                })));
    }

    private TableColumns configure() {
        TableColumn<PracticeBooking, Instant> time = column("Zeit", PracticeBooking::time, OrderText::time);
        TableColumn<PracticeBooking, String> kind = column("Vorgang", booking -> booking.kind().label(), text -> text);
        TableColumn<PracticeBooking, BigDecimal> pieces = column("Stück", booking -> booking.quantity().signum() == 0 ? null : booking.quantity(),
                OrderText::quantity);
        TableColumn<PracticeBooking, BigDecimal> price = column("Kurs", PracticeBooking::price, OrderText::price);
        price.setCellFactory(ignored -> cell((booking, value) -> PracticeWords.price(value, booking.currency())));
        TableColumn<PracticeBooking, BigDecimal> fee = column("Gebühr", booking -> booking.fee().signum() == 0 ? null : booking.fee(),
                PracticeWords::euros);
        TableColumn<PracticeBooking, BigDecimal> cash = column("Betrag", PracticeBooking::cash, PracticeWords::signed);
        TableColumn<PracticeBooking, BigDecimal> result = column("Ergebnis", booking -> broker.resultOf(account, booking.id()).orElse(null),
                PracticeWords::signed);
        TableColumn<PracticeBooking, String> note = column("Bemerkung", PracticeWords::remark, text -> text);
        table.getColumns().addAll(List.of(time, kind));
        table.getColumns().addAll(instruments.columns());
        table.getColumns().addAll(List.of(pieces, price, fee, cash, result, note));
        // Whatever is switched on can be reached, as in the depot; here the moment tells one line from the next.
        return instruments.install(TableColumns.of(table, "practice-bookings")).names(time).fills(note)
                .numbers(pieces, price, fee, cash, result)
                .explain(cash, "Was auf das Konto kam oder davon abging, mit Gebühr.")
                .explain(result, "Gewinn oder Verlust nach allen Gebühren.").install();
    }

    /** Reports also come with every price. Only what is new is put on top, so a chosen line stays chosen. */
    private void read() {
        List<PracticeBooking> newestFirst = broker.accounts().contains(account) ? broker.bookings(account).reversed() : List.of();
        int more = newestFirst.size() - lines.size();
        if (more >= 0 && newestFirst.subList(more, newestFirst.size()).equals(lines)) lines.addAll(0, newestFirst.subList(0, more));
        else lines.setAll(newestFirst);
    }

    private Optional<Instrument> instrument(PracticeBooking booking) {
        return booking.instrumentId().isEmpty() ? Optional.empty() : broker.instrument(booking.instrumentId());
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
    }

    /** Says in full what the line is about, and offers for it what the program offers for every security. */
    private final class Row extends TableRow<PracticeBooking> {
        Row() {
            setOnContextMenuRequested(event -> Optional.ofNullable(getItem()).flatMap(PracticeBookings.this::instrument).ifPresent(instrument ->
                    InstrumentActions.show(desk.services(), new InstrumentActions.Target(instrument, null, null, PanelKind.PORTFOLIO, table),
                            event.getScreenX(), event.getScreenY())));
        }

        @Override protected void updateItem(PracticeBooking booking, boolean empty) {
            super.updateItem(booking, empty);
            setTooltip(!empty && booking != null && instrument(booking).isPresent() ? tooltip(booking) : null);
        }

        /** Read when it is about to appear: what a warrant refers to may be found out after the row was drawn. */
        private Tooltip tooltip(PracticeBooking booking) {
            Tooltip tip = new Tooltip(instruments.describe(booking));
            tip.setOnShowing(event -> tip.setText(instruments.describe(booking)));
            return tip;
        }
    }

    private static <T> TableColumn<PracticeBooking, T> column(String title, Function<PracticeBooking, T> value, Function<T, String> text) {
        TableColumn<PracticeBooking, T> column = new TableColumn<>(title);
        column.setCellValueFactory(row -> new SimpleObjectProperty<>(value.apply(row.getValue())));
        column.setCellFactory(ignored -> cell((booking, shown) -> text.apply(shown)));
        return column;
    }

    private static <T> TableCell<PracticeBooking, T> cell(BiFunction<PracticeBooking, T, String> text) {
        return new TableCell<>() {
            @Override protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                PracticeBooking booking = getTableRow() == null ? null : getTableRow().getItem();
                setText(empty || item == null || booking == null ? null : text.apply(booking, item));
            }
        };
    }
}
