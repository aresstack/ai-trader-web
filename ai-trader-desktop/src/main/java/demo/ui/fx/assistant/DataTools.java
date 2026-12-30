package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.Discretion;
import com.aresstack.aitrader.application.tools.data.CalendarTools;
import com.aresstack.aitrader.application.tools.data.EarningsTools;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.tools.data.PlanTools;
import com.aresstack.aitrader.application.tools.data.QuoteTools;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import demo.ui.fx.account.DepotDesk;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/** What the advisors read without any window: the same services the windows show, asked directly. */
public final class DataTools {
    private DataTools() {
    }

    /** @param clock the demo's time in the demo mode */
    public static void register(DeskToolbox toolbox, DesktopContext context, Clock clock) {
        var services = context.research();
        ZoneId zone = ZoneId.systemDefault();
        var securities = new NamedSecurities(context.overview(), services.findOr(SecurityLookup.class, new SecurityLookup(List.of(), null)));
        toolbox.isinByName(securities::isinOf);
        Supplier<ProductLinks> links = () -> services.findOr(ProductLinks.class, ProductLinks.none());
        Supplier<CurrencyRates> rates = () -> services.findOr(CurrencyRates.class, CurrencyRates.none());
        Function<Instrument, Optional<ProductSituation>> products = instrument -> services.find(ProductSituations.class).map(situations -> situations.now(instrument));
        new QuoteTools(securities, context.overview(), context.listingPreference(), () -> services.find(DailyHistory.class), links, products, rates,
                context.worker(), clock, zone).register(toolbox);
        new CalendarTools(securities, () -> services.find(CalendarReader.class), () -> services.findOr(UpcomingEvents.class, UpcomingEvents.none()), clock, zone)
                .register(toolbox);
        new EarningsTools(securities, () -> services.findOr(UpcomingEvents.class, UpcomingEvents.none()), clock, zone).register(toolbox);
        new PlanTools(securities, context.overview(), context.listingPreference(), context.trading(),
                () -> services.find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard), rates, links, products, clock, zone)
                .register(toolbox);
        if (context.accountOverview() == null) return;
        keepDepotNumbers(toolbox.discretion(), context.accountOverview().accounts());
        new DepotTools(() -> depot(context), context.overview(), context.listingPreference(), products,
                (depot, situations, patience) -> services.find(DepotDesk.class).map(desk -> desk.describe(depot, situations, patience)).orElse(""), context.worker(), clock, zone).register(toolbox);
    }

    /** The numbers of the depots at the bank stand in several windows; no tool passes them on, whichever window it reads. */
    static void keepDepotNumbers(Discretion discretion, ObservableList<AccountId> accounts) {
        Runnable keep = () -> accounts.stream().filter(account -> !PracticeAccounts.isPractice(account)).forEach(account -> discretion.keep("Depot", account.value()));
        accounts.addListener((ListChangeListener<AccountId>) change -> keep.run());
        keep.run();
    }

    /** What the depot window shows of the bank's depot; while the user practises, the reading the trading system keeps of it. */
    private static DepotTools.Depot depot(DesktopContext context) {
        var account = context.accountOverview();
        OwnOrderFeed.State orders = context.orders() == null ? null : context.orders().feed().state();
        try {
            DepotTools.Depot shown = DeskTools.onFx(() -> account.practising() ? null
                    : new DepotTools.Depot(connected(context), account.statusProperty().get(), account.portfolioProperty().get(), List.copyOf(account.cash()), orders));
            if (shown != null) return shown;
        } catch (Exception failure) {
            throw new IllegalStateException("Das Depot ist gerade nicht lesbar.", failure);
        }
        AccountState bank = context.trading().data().account();
        return new DepotTools.Depot(connected(context), bank.account() == null ? "Bitte mit dem Broker verbinden." : "Die Positionen werden noch gelesen.",
                bank.positionsKnown() ? new AccountPortfolio(null, TraderProfile.CURRENCY, bank.positions()) : null, null, orders);
    }

    private static boolean connected(DesktopContext context) {
        return context.connection() != null && context.connection().state() == ConnectionController.State.CONNECTED;
    }
}
