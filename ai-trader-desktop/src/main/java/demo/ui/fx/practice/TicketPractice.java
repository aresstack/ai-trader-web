package demo.ui.fx.practice;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeCheck;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeSettings;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.StyleSwitch;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Side;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * What the order ticket shows for a practice account in addition to its fields: the mark "Übung",
 * the free money and pieces, the costs worked out while the user types, pieces by share or amount,
 * and how the order is confirmed. Used on the FX thread; prices and rates are read on a worker.
 */
public final class TicketPractice implements AutoCloseable {
    /** The ticket's entries, asked whenever they are needed. */
    public interface Entries {
        Instrument instrument();

        Listing listing();

        OrderDraft.Side side();

        /** The complete order, or empty while something is missing. */
        Optional<OrderDraft> draft();

        /** The order over a single piece, at the present price while one of its own is missing. */
        OrderDraft piece();

        /** Where a complete purchase is to be sold again; null for none. */
        PracticeExit exit();

        void enterQuantity(BigDecimal pieces);

        /** Something could not be worked out; one German sentence. */
        void report(String text);
    }

    private static final String NOT_HELD = "Davon liegt nichts im Übungskonto.";

    private final PracticeDesk desk;
    private final PracticeBroker broker;
    private final AccountOverviewController accounts;
    private final Entries entries;
    private final PracticeDialogs dialogs;
    private final Label badge = new Label("Übung");
    private final Label money = new Label();
    private final Label costs = new Label();
    private final Label origin = new Label();
    private final MenuButton share = new MenuButton("Stück");
    private final IconButton options = new IconButton(Icons.MORE, "Einstellungen der Übungsorder");
    private final ContextMenu optionMenu = new ContextMenu();
    private final Subscription reports;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "practice-ticket");
        thread.setDaemon(true);
        return thread;
    });
    /** What the order comes to and what speaks against it, for a place too small for {@link #costs}. */
    private final ReadOnlyStringWrapper total = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper problem = new ReadOnlyStringWrapper("");
    private boolean checking;
    private boolean checkAgain;
    private boolean closed;

    public TicketPractice(PracticeDesk desk, AccountOverviewController accounts, Entries entries, PracticeDialogs dialogs) {
        this.desk = desk;
        this.broker = desk.broker();
        this.accounts = accounts;
        this.entries = entries;
        this.dialogs = dialogs;
        badge.getStyleClass().add("practice-badge");
        badge.setId("order-practice");
        badge.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        badge.setTooltip(new Tooltip("Spielgeld gegen echte Kurse. Diese Order erreicht keine Bank."));
        money.setId("order-practice-money");
        costs.setId("order-practice-costs");
        costs.setWrapText(true);
        money.setWrapText(true);
        origin.setId("order-practice-origin");
        origin.getStyleClass().add("caption");
        origin.setWrapText(true);
        share.setId("order-quantity-unit");
        share.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        share.setTooltip(new Tooltip("Menge als Anteil oder Betrag wählen"));
        share.setOnShowing(event -> share.getItems().setAll(shares()));
        share.getItems().setAll(shares());
        options.setId("order-practice-options");
        options.setOnAction(event -> {
            optionMenu.getItems().setAll(optionItems());
            optionMenu.show(options, Side.BOTTOM, 0, 0);
        });
        AdvisorMay.open(options, this::optionItems);
        for (Label label : List.of(badge, money, costs, origin)) label.managedProperty().bind(label.visibleProperty());
        share.managedProperty().bind(share.visibleProperty());
        options.managedProperty().bind(options.visibleProperty());
        reports = broker.onReport(account -> Platform.runLater(() -> {
            if (!closed && account.equals(accounts.selectedProperty().get())) refresh();
        }));
        refresh();
    }

    public Label badge() {
        return badge;
    }

    public MenuButton share() {
        return share;
    }

    public IconButton options() {
        return options;
    }

    /** Free money and pieces, the costs, and where the idea came from. */
    public List<Label> notes() {
        return List.of(origin, costs, money);
    }

    /** What the order comes to with its fee; empty while that is not known. */
    public ReadOnlyStringProperty totalProperty() {
        return total.getReadOnlyProperty();
    }

    /** Why the order would be refused; empty while nothing speaks against it. */
    public ReadOnlyStringProperty problemProperty() {
        return problem.getReadOnlyProperty();
    }

    /** Whether the ticket is for a practice account at the moment. */
    public boolean practising() {
        return accounts.practising();
    }

    /** What the chosen account has for an order: pieces to sell, or euros to spend. */
    public BigDecimal there(OrderDraft order) {
        AccountId account = accounts.selectedProperty().get();
        return order.side() == OrderDraft.Side.SELL ? broker.held(account, order.listing().instrumentId()) : broker.available(account);
    }

    /** Say where the order's idea came from; empty for an order of the user's own. */
    public void origin(String text) {
        origin.setText(text == null ? "" : text);
        origin.setVisible(practising() && !origin.getText().isBlank());
    }

    /** The entries, the prices or the account have changed. */
    public void refresh() {
        boolean practising = practising();
        for (Label label : List.of(badge, money, costs)) label.setVisible(practising);
        options.setVisible(practising);
        share.setVisible(practising);
        origin.setVisible(practising && !origin.getText().isBlank());
        if (!practising) showCosts("", "", "");
        if (!practising || closed) return;
        AccountId account = accounts.selectedProperty().get();
        if (!broker.accounts().contains(account)) return;
        Instrument instrument = entries.instrument();
        BigDecimal held = instrument == null ? BigDecimal.ZERO : broker.held(account, instrument.id());
        money.setText("Verfügbar " + PracticeWords.euros(broker.available(account))
                + (held.signum() == 0 ? "" : " · im Depot " + PracticeWords.pieces(held)));
        Optional<OrderDraft> draft = entries.draft();
        if (draft.isEmpty()) {
            showCosts("", "", "");
            return;
        }
        if (checking) {
            checkAgain = true;
            return;
        }
        checking = true;
        PracticeExit exit = entries.exit();
        worker.execute(() -> {
            String text;
            String sum = "";
            String against = "";
            try {
                PracticeCheck check = broker.check(account, draft.get(), exit);
                against = problem(draft.get(), check);
                sum = PracticeWords.total(draft.get().side(), check);
                String more = against.isEmpty() ? PracticeWords.replaced(check) : against;
                text = PracticeWords.costs(draft.get().side(), check) + (more.isEmpty() ? "" : "\n" + more);
            } catch (RuntimeException failure) {
                text = failure.getMessage() == null ? "" : failure.getMessage();
            }
            String shown = text, comesTo = sum, refused = against;
            Platform.runLater(() -> {
                checking = false;
                if (closed) return;
                if (entries.draft().isPresent() && still(account, draft.get().listing(), draft.get().side())) showCosts(shown, comesTo, refused);
                if (checkAgain) {
                    checkAgain = false;
                    refresh();
                }
            });
        });
    }

    private void showCosts(String text, String sum, String against) {
        costs.setText(text);
        costs.setVisible(practising() && !text.isBlank());
        StyleSwitch.set(costs, "trading-finding-warning", !against.isEmpty());
        total.set(sum);
        problem.set(against);
    }

    /** Why the order would be refused, said while the user can still change it. What is missing stands right below, so few words do. */
    private static String problem(OrderDraft draft, PracticeCheck check) {
        if (draft.side() == OrderDraft.Side.SELL && draft.quantity().compareTo(check.held()) > 0) {
            return check.held().signum() == 0 ? NOT_HELD : "Im Übungskonto liegen nur " + PracticeWords.pieces(check.held()) + ".";
        }
        boolean tooMuch = draft.side() == OrderDraft.Side.BUY && check.costs().filter(needed -> needed.total().compareTo(check.available()) > 0).isPresent();
        return tooMuch ? "Dafür reicht das Guthaben nicht." : check.refusal();
    }

    // ── Pieces by share or amount ───────────────────────────────

    private List<MenuItem> shares() {
        boolean sale = entries.side() == OrderDraft.Side.SELL;
        String of = sale ? " des Bestands" : " des Guthabens";
        MenuItem amount = new MenuItem("Betrag in Euro…");
        amount.setOnAction(event -> dialogs.amount(sale ? "Für wie viel verkaufen?" : "Für wie viel kaufen?").ifPresent(this::forAmount));
        return List.of(shareItem("25 %" + of, "0.25"), shareItem("50 %" + of, "0.5"), shareItem(sale ? "Alles verkaufen" : "Ganzes Guthaben", "1"),
                new SeparatorMenuItem(), amount);
    }

    private MenuItem shareItem(String text, String part) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> part(new BigDecimal(part)));
        return item;
    }

    /** Enter this share of the pieces held for a sale, or what this share of the free money buys. */
    void part(BigDecimal part) {
        AccountId account = accounts.selectedProperty().get();
        Instrument instrument = entries.instrument();
        if (instrument == null) {
            entries.report("Zuerst ein Wertpapier auswählen.");
            return;
        }
        if (entries.side() == OrderDraft.Side.SELL) {
            BigDecimal held = broker.held(account, instrument.id());
            if (held.signum() == 0) {
                entries.report(NOT_HELD);
                return;
            }
            entries.enterQuantity(part.compareTo(BigDecimal.ONE) == 0 ? held
                    : held.multiply(part).setScale(0, RoundingMode.DOWN).max(BigDecimal.ONE.min(held)));
            return;
        }
        forAmount(broker.available(account).multiply(part));
    }

    /** Enter as many whole pieces as this many euros buy, the fee included, or bring at a sale. */
    void forAmount(BigDecimal amount) {
        AccountId account = accounts.selectedProperty().get();
        Listing listing = entries.listing();
        Instrument instrument = entries.instrument();
        if (listing == null || instrument == null) {
            entries.report("Zuerst ein Wertpapier auswählen.");
            return;
        }
        OrderDraft.Side side = entries.side();
        boolean sale = side == OrderDraft.Side.SELL;
        OrderDraft piece = entries.piece();
        worker.execute(() -> {
            Optional<BigDecimal> pieces = Optional.empty();
            String problem = "Ohne Kurs lässt sich die Menge nicht berechnen.";
            try {
                pieces = broker.affordable(account, piece, amount);
                if (sale) pieces = pieces.map(value -> value.min(broker.held(account, instrument.id())));
            } catch (RuntimeException failure) {
                if (failure.getMessage() != null) problem = failure.getMessage();
            }
            Optional<BigDecimal> found = pieces;
            String reason = problem;
            Platform.runLater(() -> {
                if (closed || !still(account, listing, side)) return;
                if (found.isEmpty()) entries.report(reason);
                else if (found.get().signum() <= 0) entries.report("Der Betrag reicht nicht für ein Stück.");
                else entries.enterQuantity(found.get());
            });
        });
    }

    /** Whether the ticket is still about what was worked out in the background; the user may have turned to another security. */
    private boolean still(AccountId account, Listing listing, OrderDraft.Side side) {
        Listing now = entries.listing();
        return account.equals(accounts.selectedProperty().get()) && now != null && now.id().equals(listing.id()) && entries.side() == side;
    }

    // ── How an order is confirmed ───────────────────────────────

    private List<MenuItem> optionItems() {
        PracticeSettings settings = broker.settings();
        Menu confirmation = new Menu("Rückfrage vor dem Senden");
        ToggleGroup choice = new ToggleGroup();
        for (PracticeSettings.Confirmation value : PracticeSettings.Confirmation.values()) {
            RadioMenuItem item = new RadioMenuItem(value.label());
            item.setToggleGroup(choice);
            item.setSelected(value == settings.confirmation());
            item.setOnAction(event -> desk.settings(broker.settings().confirming(value)));
            confirmation.getItems().add(item);
        }
        CheckMenuItem keep = new CheckMenuItem("Nach dem Senden offen lassen");
        keep.setSelected(settings.keepTicketOpen());
        keep.setOnAction(event -> desk.settings(broker.settings().keepingTicketOpen(keep.isSelected())));
        return List.of(confirmation, keep);
    }

    @Override public void close() {
        closed = true;
        reports.close();
        worker.shutdown();
    }
}
