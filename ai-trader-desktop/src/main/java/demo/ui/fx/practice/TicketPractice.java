package demo.ui.fx.practice;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeCheck;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.practice.PracticeSize;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.cost.OrderOutlook;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeSettings;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.trading.OutlookText;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.StyleSwitch;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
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
import java.util.ArrayList;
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

        /** The same as far as it is entered. */
        PracticeExit wished();

        void enterQuantity(BigDecimal pieces);

        /** Something could not be worked out; one German sentence. */
        void report(String text);
    }

    private static final String NOT_HELD = "Davon liegt nichts im Übungskonto.";
    private static final String NO_PRICE = "Ohne Kurs lässt sich die Menge nicht berechnen.";

    /**
     * What is said about an order.
     *
     * @param total   what it comes to
     * @param problem why it would be refused
     * @param outlook what comes of it in the end
     * @param currency the one its venue quotes in
     * @param safer   pieces that lose no more than the user allows, where the order loses more; null otherwise
     */
    private record Found(String costs, String total, String problem, OrderOutlook outlook, String currency, BigDecimal safer) {
        private static final Found NOTHING = only("");

        private static Found only(String text) {
            return new Found(text, "", "", OrderOutlook.UNKNOWN, "", null);
        }
    }

    /** A number of pieces worked out in the background; {@code null} with the reason why there is none. */
    private record Pieces(BigDecimal number, String remark) {
    }

    private final PracticeDesk desk;
    private final PracticeBroker broker;
    private final AccountOverviewController accounts;
    private final Entries entries;
    private final PracticeDialogs dialogs;
    private final Label badge = new Label("Übung");
    private final Label money = new Label();
    private final Label costs = new Label();
    private final Label outlook = new Label();
    private final Hyperlink safer = new Hyperlink();
    private final Label origin = new Label();
    private final MenuButton share = new MenuButton("Stück");
    private final IconButton options = new IconButton(Icons.MORE, "Einstellungen der Übungsorder");
    private final ContextMenu optionMenu = new ContextMenu();
    private final Subscription reports;
    private final Subscription ownLimits;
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
        outlook.setId("order-practice-outlook");
        outlook.setWrapText(true);
        outlook.setTooltip(new Tooltip());
        safer.setId("order-safer");
        safer.setWrapText(true);
        // It begins where the lines above it do.
        safer.setPadding(Insets.EMPTY);
        safer.setOnAction(event -> {
            safer.setVisited(false);
            forLimits();
        });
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
        for (Node node : List.of(badge, money, costs, outlook, safer, origin)) node.managedProperty().bind(node.visibleProperty());
        share.managedProperty().bind(share.visibleProperty());
        options.managedProperty().bind(options.visibleProperty());
        reports = broker.onReport(account -> Platform.runLater(() -> {
            if (!closed && account.equals(accounts.selectedProperty().get())) refresh();
        }));
        ownLimits = desk.services().find(TraderProfiles.class).map(profiles -> profiles.onChange(changed -> Platform.runLater(() -> {
            if (!closed) refresh();
        }))).orElse(() -> { });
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

    /** Where the idea came from, the costs, what comes of the order, and the free money and pieces. */
    public List<Node> notes() {
        return List.of(origin, costs, outlook, safer, money);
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
        for (Label label : List.of(badge, money)) label.setVisible(practising);
        options.setVisible(practising);
        share.setVisible(practising);
        origin.setVisible(practising && !origin.getText().isBlank());
        if (!practising) show(Found.NOTHING);
        if (!practising || closed) return;
        AccountId account = accounts.selectedProperty().get();
        if (!broker.accounts().contains(account)) return;
        Instrument instrument = entries.instrument();
        BigDecimal held = instrument == null ? BigDecimal.ZERO : broker.held(account, instrument.id());
        money.setText("Verfügbar " + PracticeWords.euros(broker.available(account))
                + (held.signum() == 0 ? "" : " · im Depot " + PracticeWords.pieces(held)));
        Optional<OrderDraft> draft = entries.draft();
        if (draft.isEmpty()) {
            show(Found.NOTHING);
            return;
        }
        if (checking) {
            checkAgain = true;
            return;
        }
        checking = true;
        PracticeExit exit = entries.exit();
        BigDecimal stop = entries.wished().stop();
        worker.execute(() -> {
            Found answer;
            try {
                answer = found(account, draft.get(), exit, stop);
            } catch (RuntimeException failure) {
                answer = Found.only(failure.getMessage() == null ? "" : failure.getMessage());
            }
            Found found = answer;
            Platform.runLater(() -> {
                checking = false;
                if (closed) return;
                if (entries.draft().isPresent() && still(account, draft.get().listing(), draft.get().side())) show(found);
                if (checkAgain) {
                    checkAgain = false;
                    refresh();
                }
            });
        });
    }

    /** @param stop where a purchase is given up, however it was entered; null for none */
    private Found found(AccountId account, OrderDraft draft, PracticeExit exit, BigDecimal stop) {
        PracticeCheck check = broker.check(account, draft, exit);
        String against = problem(draft, check);
        String more = against.isEmpty() ? PracticeWords.replaced(check) : against;
        String costs = PracticeWords.costs(draft.side(), check) + (more.isEmpty() ? "" : "\n" + more), total = PracticeWords.total(draft.side(), check);
        if (!against.isEmpty()) return new Found(costs, total, against, OrderOutlook.UNKNOWN, "", null);
        // Only who has said what a trade may lose is told that this one may lose more.
        BigDecimal atStop = check.outlook().atStop();
        boolean tooRisky = stop != null && atStop != null && desk.services().find(TraderProfiles.class).filter(TraderProfiles::chosen).isPresent()
                && atStop.negate().compareTo(limits().lossPerTrade().amount()) > 0;
        BigDecimal pieces = tooRisky ? broker.suiting(account, draft, stop, limits()).map(PracticeSize::pieces).filter(number -> number.signum() > 0).orElse(null) : null;
        return new Found(costs, total, "", check.outlook(), draft.listing().currency(), pieces);
    }

    private void show(Found found) {
        costs.setText(found.costs());
        costs.setVisible(practising() && !found.costs().isBlank());
        StyleSwitch.set(costs, "trading-finding-warning", !found.problem().isEmpty());
        outlook.setText(OutlookText.of(found.outlook(), found.currency()));
        outlook.getTooltip().setText(OutlookText.meaning(found.outlook()));
        outlook.setVisible(practising() && !outlook.getText().isEmpty());
        safer.setVisible(practising() && found.safer() != null);
        if (found.safer() != null) {
            safer.setText("Mit " + PracticeWords.pieces(found.safer()) + " höchstens " + loss() + " Verlust");
            safer.setTooltip(new Tooltip("So viel darf ein Handel bei dir höchstens verlieren, das steht in den Einstellungen unter „Mein Handel“. Ein Klick trägt die Stückzahl ein."));
        }
        total.set(found.total());
        problem.set(found.problem());
    }

    /** What the user allows one trade to lose and to tie up; the usual amounts until they have said so. */
    private TraderProfile limits() {
        return desk.services().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard);
    }

    private String loss() {
        return OutlookText.about(limits().lossPerTrade().amount());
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
        List<MenuItem> items = new ArrayList<>(List.of(shareItem("25 %" + of, "0.25"), shareItem("50 %" + of, "0.5"),
                shareItem(sale ? "Alles verkaufen" : "Ganzes Guthaben", "1"), new SeparatorMenuItem(), amount));
        if (!sale) items.add(riskItem());
        return items;
    }

    private MenuItem riskItem() {
        MenuItem item = new MenuItem("Höchstens " + loss() + " Verlust");
        item.setId("order-quantity-risk");
        item.setOnAction(event -> forLimits());
        item.setDisable(entries.wished().stop() == null);
        return MenuTips.tip(item, item.isDisable() ? "Dafür braucht der Kauf einen Stopp: weiter unten „Gleich Ziel und Stopp festlegen“."
                : "So viele Stück, dass am Stopp höchstens dieser Betrag verloren geht, Gebühren eingerechnet. Du legst ihn in den Einstellungen unter „Mein Handel“ fest.");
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
        enter(account, listing, side, () -> broker.affordable(account, piece, amount)
                .map(pieces -> sale ? pieces.min(broker.held(account, instrument.id())) : pieces)
                .map(pieces -> pieces.signum() > 0 ? new Pieces(pieces, "") : new Pieces(null, "Der Betrag reicht nicht für ein Stück."))
                .orElseGet(() -> new Pieces(null, NO_PRICE)));
    }

    /** Enter as many pieces as may be lost down to the stop entered, by what the user allows one trade to lose and to tie up. */
    void forLimits() {
        AccountId account = accounts.selectedProperty().get();
        Listing listing = entries.listing();
        BigDecimal stop = entries.wished().stop();
        if (listing == null || stop == null) return;
        OrderDraft piece = entries.piece();
        TraderProfile limits = limits();
        enter(account, listing, OrderDraft.Side.BUY, () -> broker.suiting(account, piece, stop, limits)
                .map(size -> new Pieces(size.pieces().signum() > 0 ? size.pieces() : null, limited(size, limits))).orElseGet(() -> new Pieces(null, NO_PRICE)));
    }

    /** Why it is not more pieces, unless that is what was asked for. */
    private static String limited(PracticeSize size, TraderProfile limits) {
        boolean none = size.pieces().signum() == 0;
        String loss = OutlookText.about(limits.lossPerTrade().amount()), stake = OutlookText.about(limits.stakePerTrade().amount());
        return switch (size.limit()) {
            case LOSS -> none ? "Schon ein Stück verliert am Stopp mehr als " + loss + "." : "";
            case STAKE -> none ? "Schon ein Stück kostet mehr als dein Einsatz von " + stake + " je Handel." : "Mehr lässt dein Einsatz von höchstens " + stake + " je Handel nicht zu.";
            case MONEY -> none ? "Das Guthaben reicht nicht für ein Stück." : "Für mehr reicht das Guthaben nicht.";
        };
    }

    /** Work out a number of pieces in the background and enter it, or say why there is none. */
    private void enter(AccountId account, Listing listing, OrderDraft.Side side, Supplier<Pieces> reckoning) {
        worker.execute(() -> {
            Pieces answer;
            try {
                answer = reckoning.get();
            } catch (RuntimeException failure) {
                answer = new Pieces(null, failure.getMessage() == null ? NO_PRICE : failure.getMessage());
            }
            Pieces pieces = answer;
            Platform.runLater(() -> {
                if (closed || !still(account, listing, side)) return;
                if (pieces.number() != null) entries.enterQuantity(pieces.number());
                if (!pieces.remark().isEmpty()) entries.report(pieces.remark());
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
        ownLimits.close();
        worker.shutdown();
    }
}
