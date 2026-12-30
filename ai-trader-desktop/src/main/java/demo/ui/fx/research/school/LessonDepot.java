package demo.ui.fx.research.school;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.school.Goal;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The practice account in a lesson. A lesson about orders is given in it, whatever depot the user has chosen, so that
 * nothing in it can reach a bank; afterwards their depot is chosen again. Sending stays with the user even here.
 */
final class LessonDepot {
    /** Under this name the school notes what the user had chosen; of a depot of the bank only that it was one, never its number. */
    private static final String HOME = "stage.depot", BANK = "bank";
    /** What an example order is worth, in the currency of its venue, and where its limit lies as a part of the price. */
    private static final BigDecimal WORTH = new BigDecimal(1000), BELOW = new BigDecimal("0.98");

    private final DesktopContext context;
    private final PracticeDesk desk;
    private final AccountOverviewController accounts;
    /** What the user had chosen; null when nothing was, e.g. before the login. Counts only while {@link #lent}. */
    private AccountId before;
    private boolean lent;

    private LessonDepot(DesktopContext context, PracticeDesk desk) {
        this.context = context;
        this.desk = desk;
        accounts = context.accountOverview();
    }

    /** Empty as long as the program has no practice account. */
    static Optional<LessonDepot> of(DesktopContext context) {
        return context.research().find(PracticeDesk.class).map(desk -> new LessonDepot(context, desk));
    }

    /** From here on every window that follows the depot shows the practice account. */
    void take(SchoolStore store) {
        Fx.run(() -> {
            AccountId chosen = accounts.selectedProperty().get();
            if (lent || desk.own(chosen)) return;
            lent = true;
            before = chosen;
            // Known to the next start of the program, should this one end in the middle of the lesson.
            store.note(HOME, PracticeAccounts.isPractice(chosen) ? chosen.value() : BANK);
            desk.choose(desk.account());
        });
    }

    /** The user's depot again, unless they have chosen another one meanwhile. */
    void giveBack(SchoolStore store) {
        Fx.run(() -> {
            if (!lent) return;
            lent = false;
            store.note(HOME, null);
            if (desk.own(accounts.selectedProperty().get())) accounts.restore(before);
            before = null;
        });
    }

    /** Chooses the user's depot again after a lesson the end of the program cut off. On the JavaFX thread. */
    static void tidy(SchoolStore store, DesktopContext context) {
        String home = store.noted(HOME, "");
        if (home.isEmpty()) return;
        store.note(HOME, null);
        context.accountOverview().restore(home.equals(BANK) ? null : new AccountId(home));
    }

    /** The user's own practice orders of this sort. What follows a purchase by itself is not one of them. */
    Set<String> orders(Goal.PracticeOrder wanted) {
        return desk.broker().ownAccounts().stream().flatMap(account -> desk.broker().practiceOrders(account).stream())
                .filter(order -> order.parentId() == null || order.parentId().isEmpty()).filter(order -> fits(order, wanted))
                .map(PracticeOrder::id).collect(Collectors.toSet());
    }

    private static boolean fits(PracticeOrder order, Goal.PracticeOrder wanted) {
        boolean side = wanted.side() == null || (wanted.side() == Goal.PracticeOrder.Side.BUY) == (order.terms().side() == OrderDraft.Side.BUY);
        return side && (wanted.type() == null || order.terms().type() == switch (wanted.type()) {
            case MARKET -> OrderDraft.Type.MARKET;
            case LIMIT -> OrderDraft.Type.LIMIT;
            case STOP -> OrderDraft.Type.STOP;
            case STOP_LIMIT -> OrderDraft.Type.STOP_LIMIT;
            case TRAILING -> OrderDraft.Type.TRAILING_STOP;
        });
    }

    /**
     * Fills in the order ticket with a purchase that suits the task, its limit a little below the price; sending it is
     * left to the user. Not on the JavaFX thread.
     *
     * @param security the share to buy, as one would type it into the search
     * @return whether it could be filled in; without a price it cannot
     */
    boolean fill(Goal.PracticeOrder wanted, String security) {
        Instrument share = SelectionDefaults.instrument(context.overview().findInstruments(security).instruments(), security).orElse(null);
        Listing venue = share == null ? null : context.listingPreference().choose(share, context.overview().listings(share)).orElse(null);
        BigDecimal price = venue == null ? null : context.overview().marketData(venue).last().map(MarketDataSnapshot.Quote::price).filter(last -> last.signum() > 0).orElse(null);
        if (price == null) return false;
        BigDecimal below = price.multiply(BELOW).setScale(Math.max(2, price.scale()), RoundingMode.DOWN);
        BigDecimal limit = wanted.type() == Goal.PracticeOrder.Type.MARKET ? null : context.trading().data().priceGrid(venue).atMost(below).orElse(below);
        BigDecimal pieces = WORTH.divide(price, 0, RoundingMode.DOWN).max(BigDecimal.ONE);
        desk.prepare(new PracticeTicket(share, venue, OrderDraft.Side.BUY, pieces, limit, null, null, "Trading-Schule"));
        return true;
    }
}
