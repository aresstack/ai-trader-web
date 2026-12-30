package demo.ui.fx.practice;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import demo.ui.fx.account.AccountDisplay;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Modality;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/** The books of a practice account, the newest line first: every purchase, sale, dividend and what it cost. */
final class PracticeBookings {
    private PracticeBookings() {
    }

    static void show(PracticeBroker broker, AccountId account, Window owner) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Buchungen · " + AccountDisplay.identifier(account));
        dialog.initOwner(owner);
        dialog.initModality(Modality.NONE);
        dialog.setResizable(true);
        dialog.getDialogPane().getButtonTypes().setAll(new ButtonType("Schließen", ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.getDialogPane().setContent(table(broker, account));
        dialog.getDialogPane().setPrefSize(860, 420);
        Dialogs.decorate(dialog);
        dialog.show();
    }

    static TableView<PracticeBooking> table(PracticeBroker broker, AccountId account) {
        TableView<PracticeBooking> table = new TableView<>();
        table.setId("practice-bookings");
        table.setPlaceholder(new EmptyState(demo.ui.fx.toolwindow.Icons.LIST, "Noch keine Buchungen."));
        TableColumn<PracticeBooking, Instant> time = column("Zeit", PracticeBooking::time, OrderText::time);
        TableColumn<PracticeBooking, String> kind = column("Vorgang", booking -> booking.kind().label(), text -> text);
        TableColumn<PracticeBooking, String> name = column("Wertpapier", booking -> booking.instrumentId().isEmpty() ? ""
                : broker.instrument(booking.instrumentId()).map(Instrument::name).orElse(booking.instrumentId()), text -> text);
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
        table.getColumns().setAll(List.of(time, kind, name, pieces, price, fee, cash, result, note));
        List<PracticeBooking> newestFirst = new ArrayList<>(broker.bookings(account));
        Collections.reverse(newestFirst);
        table.setItems(FXCollections.observableArrayList(newestFirst));
        TableColumns.of(table, "practice-bookings").always(time, kind, cash).fills(name).optional(result, pieces, price, fee, note)
                .numbers(pieces, price, fee, cash, result).install();
        return table;
    }

    private static <T> TableColumn<PracticeBooking, T> column(String title, Function<PracticeBooking, T> value, Function<T, String> text) {
        TableColumn<PracticeBooking, T> column = new TableColumn<>(title);
        column.setCellValueFactory(row -> new SimpleObjectProperty<>(value.apply(row.getValue())));
        column.setCellFactory(ignored -> cell((booking, shown) -> text.apply(shown)));
        return column;
    }

    private static <T> TableCell<PracticeBooking, T> cell(java.util.function.BiFunction<PracticeBooking, T, String> text) {
        return new TableCell<>() {
            @Override protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                PracticeBooking booking = getTableRow() == null ? null : getTableRow().getItem();
                setText(empty || item == null || booking == null ? null : text.apply(booking, item));
            }
        };
    }
}
