package demo.ui.fx.practice;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.practice.PracticeFees;
import demo.ui.fx.account.AccountDisplay;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** The few questions about the practice accounts themselves: open, rename, begin again, delete, fees, bookings. */
public final class PracticeDialogs {
    private final PracticeDesk desk;
    private final PracticeBroker broker;
    private final AccountOverviewController accounts;
    private final Supplier<Window> owner;

    public PracticeDialogs(PracticeDesk desk, AccountOverviewController accounts, Supplier<Window> owner) {
        this.desk = desk;
        this.broker = desk.broker();
        this.accounts = accounts;
        this.owner = owner;
    }

    /** Everything that can be done with the accounts, for the menu of a window. What does not fit now is greyed out. */
    public List<MenuItem> menu() {
        AccountId chosen = accounts.selectedProperty().get();
        boolean own = broker.ownAccounts().contains(chosen);
        boolean practice = accounts.practising();
        List<MenuItem> items = new ArrayList<>();
        items.add(item("Neues Übungskonto…", true, this::open));
        items.add(item("Umbenennen…", own, () -> rename(chosen)));
        items.add(item("Neu beginnen…", own, () -> startOver(chosen)));
        items.add(item("Löschen…", practice && (!own || broker.ownAccounts().size() > 1), () -> remove(chosen)));
        items.add(new SeparatorMenuItem());
        items.add(item("Gebühren…", own, () -> fees(chosen)));
        items.add(item("Buchungen…", practice, () -> bookings(chosen)));
        return items;
    }

    private static MenuItem item(String text, boolean possible, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setDisable(!possible);
        item.setOnAction(event -> action.run());
        return item;
    }

    public void open() {
        open(broker, accounts, owner.get());
    }

    /** Asks for the name and the play money of a new account and puts it on screen; for places that need no more than this. */
    public static void open(PracticeBroker broker, AccountOverviewController accounts, Window owner) {
        TextField name = field("practice-name", "");
        name.setPromptText(PracticeAccount.USUAL_NAME);
        TextField capital = field("practice-capital", Numbers.sum(PracticeAccount.USUAL_CAPITAL));
        Dialog<ButtonType> dialog = dialog(owner, "Neues Übungskonto", "Anlegen", () -> Numbers.positive(capital.getText()).isPresent(), name, capital);
        dialog.getDialogPane().setContent(form("Name", name, "Spielgeld in €", capital));
        Platform.runLater(name::requestFocus);
        if (!agreed(dialog)) return;
        AccountId opened = broker.open(name.getText(), Numbers.positive(capital.getText()).orElseThrow());
        // The new account reaches the lists with the next turn of the FX thread; then it is the one on screen.
        Platform.runLater(() -> accounts.select(opened));
    }

    public void rename(AccountId account) {
        TextField name = field("practice-name", broker.name(account));
        Dialog<ButtonType> dialog = dialog("Übungskonto umbenennen", "Übernehmen", () -> !name.getText().isBlank(), name);
        dialog.getDialogPane().setContent(form("Name", name));
        Platform.runLater(name::requestFocus);
        if (agreed(dialog)) broker.rename(account, name.getText());
    }

    public void startOver(AccountId account) {
        TextField capital = field("practice-capital", Numbers.sum(broker.report(account).startCapital()));
        Dialog<ButtonType> dialog = dialog("Neu beginnen", "Neu beginnen", () -> Numbers.positive(capital.getText()).isPresent(), capital);
        Label lost = new Label("Positionen, Orders und Buchungen von „" + AccountDisplay.identifier(account) + "“ werden weggelegt.");
        lost.setWrapText(true);
        lost.setMaxWidth(320);
        GridPane form = form("Spielgeld in €", capital);
        form.add(lost, 0, 1, 2, 1);
        dialog.getDialogPane().setContent(form);
        if (agreed(dialog)) broker.startOver(account, Numbers.positive(capital.getText()).orElseThrow());
    }

    public void remove(AccountId account) {
        Dialog<ButtonType> dialog = dialog("Übungskonto löschen", "Löschen", () -> true);
        Label question = new Label("„" + AccountDisplay.identifier(account) + "“ mit allen Positionen, Orders und Buchungen löschen?");
        question.setWrapText(true);
        question.setMaxWidth(320);
        dialog.getDialogPane().setContent(question);
        if (agreed(dialog)) broker.remove(account);
    }

    /** What an order costs where the price list has no answer. */
    public void fees(AccountId account) {
        PracticeFees now = broker.fees(account);
        TextField base = field("practice-fee-base", Numbers.price(now.fixed()));
        TextField percent = field("practice-fee-percent", Numbers.plain(now.percent()));
        TextField minimum = field("practice-fee-minimum", Numbers.price(now.minimum()));
        TextField maximum = field("practice-fee-maximum", Numbers.price(now.maximum()));
        BooleanSupplier complete = () -> read(base, percent, minimum, maximum) != null;
        Dialog<ButtonType> dialog = dialog("Gebühren je Order", "Übernehmen", complete, base, percent, minimum, maximum);
        GridPane form = form("Grundgebühr in €", base, "Anteil am Kurswert in %", percent, "Mindestens in €", minimum, "Höchstens in €", maximum);
        Label when = new Label("", Icons.of(Icons.INFO, 14));
        when.setTooltip(new Tooltip("Gilt nur, wo die Preisliste deiner Bank keine Antwort hat."));
        form.add(when, 2, 0);
        dialog.getDialogPane().setContent(form);
        if (agreed(dialog)) broker.fees(account, read(base, percent, minimum, maximum));
    }

    /** The four figures as fees; null while one is missing or they contradict each other. */
    private static PracticeFees read(TextField base, TextField percent, TextField minimum, TextField maximum) {
        try {
            return new PracticeFees(amount(base), amount(percent), amount(minimum), amount(maximum));
        } catch (RuntimeException incomplete) {
            return null;
        }
    }

    private static BigDecimal amount(TextField field) {
        BigDecimal value = Numbers.read(field.getText()).orElseThrow();
        if (value.signum() < 0) throw new IllegalArgumentException("negative");
        return value;
    }

    /** An amount of money to buy or sell for; empty when the user gave up. */
    Optional<BigDecimal> amount(String title) {
        TextField amount = field("practice-amount", "");
        Dialog<ButtonType> dialog = dialog(title, "Übernehmen", () -> Numbers.positive(amount.getText()).isPresent(), amount);
        dialog.getDialogPane().setContent(form("Betrag in €", amount));
        Platform.runLater(amount::requestFocus);
        return agreed(dialog) ? Numbers.positive(amount.getText()) : Optional.empty();
    }

    public void bookings(AccountId account) {
        PracticeBookings.show(desk, account, owner.get());
    }

    private Dialog<ButtonType> dialog(String title, String yes, BooleanSupplier complete, TextField... watched) {
        return dialog(owner.get(), title, yes, complete, watched);
    }

    private static Dialog<ButtonType> dialog(Window owner, String title, String yes, BooleanSupplier complete, TextField... watched) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.initOwner(owner);
        ButtonType agree = new ButtonType(yes, ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(agree, new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE));
        Node button = dialog.getDialogPane().lookupButton(agree);
        button.setId("practice-dialog-ok");
        Runnable check = () -> button.setDisable(!complete.getAsBoolean());
        for (TextField field : watched) field.textProperty().addListener((observable, before, now) -> check.run());
        check.run();
        Dialogs.decorate(dialog);
        return dialog;
    }

    private static boolean agreed(Dialog<ButtonType> dialog) {
        return dialog.showAndWait().filter(answer -> answer.getButtonData() == ButtonBar.ButtonData.OK_DONE).isPresent();
    }

    private static TextField field(String id, String text) {
        TextField field = new TextField(text);
        field.setId(id);
        field.setPrefColumnCount(12);
        return field;
    }

    /** Captions and fields in pairs. */
    private static GridPane form(Object... pairs) {
        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(8);
        for (int i = 0; i < pairs.length; i += 2) {
            Label caption = new Label((String) pairs[i]);
            caption.setLabelFor((Node) pairs[i + 1]);
            form.addRow(i / 2, caption, (Node) pairs[i + 1]);
        }
        return form;
    }
}
