package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.tools.data.QuoteTools;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;

/** What the advisors read without any window: the same services the windows show, asked directly. */
public final class DataTools {
    private DataTools() {
    }

    /** @param clock the demo's time in the demo mode */
    public static void register(DeskToolbox toolbox, DesktopContext context, Clock clock) {
        var services = context.research();
        ZoneId zone = ZoneId.systemDefault();
        var securities = new NamedSecurities(context.overview(), services.findOr(SecurityLookup.class, new SecurityLookup(List.of(), null)));
        new QuoteTools(securities, context.overview(), context.listingPreference(), () -> services.find(DailyHistory.class),
                () -> services.findOr(ProductLinks.class, ProductLinks.none()), () -> services.findOr(CurrencyRates.class, CurrencyRates.none()),
                context.worker(), clock, zone).register(toolbox);
    }
}
