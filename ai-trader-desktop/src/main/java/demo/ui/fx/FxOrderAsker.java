package demo.ui.fx;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderChange;
import demo.ui.fx.practice.Numbers;
import demo.ui.fx.ui.Dialogs;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.Supplier;

/** Asks the user in dialogs over the window that started the operation. Cancel is the default answer. */
final class FxOrderAsker implements OrderFlow.Asker {
    private final Supplier<Window> owner;

    FxOrderAsker(Supplier<Window> owner) {
        this.owner = owner;
    }

    @Override public boolean confirm(String title, String text) {
        return ask(title, text, false);
    }

    @Override public boolean confirmTwice(String title, String text) {
        return ask(title, text, true);
    }

    private boolean ask(String title, String text, boolean tickFirst) {
        ButtonType yes = new ButtonType("Senden", ButtonBar.ButtonData.YES);
        ButtonType no = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, text, no, yes);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.initOwner(owner.get());
        Button sending = (Button) alert.getDialogPane().lookupButton(yes);
        sending.setId("order-confirm-send");
        ((Button) alert.getDialogPane().lookupButton(no)).setDefaultButton(true);
        sending.setDefaultButton(false);
        if (tickFirst) {
            CheckBox read = new CheckBox("Angaben geprüft");
            read.setId("order-confirm-read");
            Label overview = new Label(text);
            overview.setWrapText(true);
            alert.getDialogPane().setContent(new VBox(12, overview, read));
            sending.disableProperty().bind(read.selectedProperty().not());
        }
        Dialogs.decorate(alert);
        return alert.showAndWait().filter(yes::equals).isPresent();
    }

    @Override public Optional<OrderChange> change(BrokerOrder order) {
        return change(order, "Order " + order.id() + " ändern");
    }

    @Override public Optional<OrderChange> change(BrokerOrder order, String title) {
        TextField quantity = field(order.quantity());
        TextField limit = field(order.limit());
        TextField stop = field(order.stop());
        // A price the order does not have cannot be added by a change, and a trailing stop moves by itself.
        limit.setDisable(order.limit() == null);
        stop.setDisable(order.stop() == null || order.type() != null && order.type().startsWith("Trailing"));
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        grid.setPadding(new Insets(10));
        grid.addRow(0, new Label("Menge"), quantity);
        grid.addRow(1, new Label("Limit"), limit);
        grid.addRow(2, new Label("Stop"), stop);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.initOwner(owner.get());
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, ButtonType.OK);
        Node ok = dialog.getDialogPane().lookupButton(ButtonType.OK);
        Runnable check = () -> ok.setDisable(read(order, quantity, limit, stop).isEmpty());
        for (TextField field : new TextField[] {quantity, limit, stop}) field.textProperty().addListener((o, before, now) -> check.run());
        check.run();
        Dialogs.decorate(dialog);
        return dialog.showAndWait().filter(ButtonType.OK::equals).flatMap(button -> read(order, quantity, limit, stop));
    }

    /** The values that differ from the order; empty when nothing differs or an entry is no positive number. */
    static Optional<OrderChange> read(BrokerOrder order, TextField quantity, TextField limit, TextField stop) {
        try {
            BigDecimal size = changed(order.quantity(), quantity.getText());
            BigDecimal newLimit = limit.isDisabled() ? null : changed(order.limit(), limit.getText());
            BigDecimal newStop = stop.isDisabled() ? null : changed(order.stop(), stop.getText());
            return Optional.of(new OrderChange(size, newLimit, newStop, null));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static BigDecimal changed(BigDecimal before, String entered) {
        BigDecimal value = Numbers.read(entered).orElseThrow(() -> new IllegalArgumentException("empty"));
        return before != null && before.compareTo(value) == 0 ? null : value;
    }

    private static TextField field(BigDecimal value) {
        return new TextField(Numbers.plain(value));
    }
}
