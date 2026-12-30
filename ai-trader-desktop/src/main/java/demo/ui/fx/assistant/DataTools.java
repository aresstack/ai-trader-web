package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.data.CalendarTools;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.tools.data.PlanTools;
import com.aresstack.aitrader.application.tools.data.QuoteTools;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.workspace.DesktopContext;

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
        Supplier<ProductLinks> links = () -> services.findOr(ProductLinks.class, ProductLinks.none());
        Supplier<CurrencyRates> rates = () -> services.findOr(CurrencyRates.class, CurrencyRates.none());
        Function<Instrument, Optional<ProductSituation>> products = instrument -> services.find(ProductSituations.class).map(situations -> situations.now(instrument));
        new QuoteTools(securities, context.overview(), context.listingPreference(), () -> services.find(DailyHistory.class), links, rates,
                context.worker(), clock, zone).register(toolbox);
        new CalendarTools(securities, () -> services.find(CalendarReader.class), () -> services.findOr(UpcomingEvents.class, UpcomingEvents.none()), clock, zone)
                .register(toolbox);
        new PlanTools(securities, context.overview(), context.listingPreference(), context.trading(),
                () -> services.find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard), rates, links, products, clock, zone)
                .register(toolbox);
        if (context.accountOverview() == null) return;
        new DepotTools(() -> depot(context), context.overview(), context.listingPreference(), products, context.worker(), clock, zone).register(toolbox);
    }

    /** The reading the depot window shows; the windows' own controllers keep it up to date. */
    private static DepotTools.Depot depot(DesktopContext context) {
        var account = context.accountOverview();
        try {
            return DeskTools.onFx(() -> new DepotTools.Depot(account.statusProperty().get(), account.portfolioProperty().get(), List.copyOf(account.cash()),
                    context.orders() == null ? null : context.orders().feed().state()));
        } catch (Exception failure) {
            throw new IllegalStateException("Das Depot ist gerade nicht lesbar.", failure);
        }
    }
}
