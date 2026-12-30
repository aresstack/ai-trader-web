package demo.ui.fx.informer;

import com.aresstack.aitrader.adapter.sec.SecCompanies;
import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.analysts.RatingLimits;
import com.aresstack.aitrader.application.analysts.RatingWeight;
import com.aresstack.aitrader.application.company.CompanyTools;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.workspace.DesktopContext;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Company figures and analysts' ratings for the advisors, over everything this desk knows securities from. */
public final class CompanyDesk {
    private CompanyDesk() {
    }

    /** @param outside false in the demo mode, where no company of the real world is looked up */
    public static void register(DeskToolbox toolbox, DesktopContext context, boolean outside) {
        SecurityLookup lookup = lookup(context, outside);
        context.research().provide(SecurityLookup.class, lookup);
        new CompanyTools(lookup, context.securityInfo(),
                outside ? symbol -> MarketIntel.get().companyReports().bySymbol(symbol) : null,
                () -> MarketIntel.get().context(), context.research().findOr(CurrencyRates.class, CurrencyRates.none()),
                context.research().findOr(RatingWeight.class, new RatingWeight(RatingLimits.USUAL)), context.worker(), ZoneId.systemDefault()).register(toolbox);
    }

    /** Watchlists and collected index members first: they carry the names the user reads every day. */
    public static SecurityLookup lookup(DesktopContext context, boolean outside) {
        List<Supplier<List<SecurityLookup.Security>>> known = new ArrayList<>();
        known.add(() -> watched(context));
        known.add(() -> members(context));
        if (outside) known.add(() -> listed(MarketIntel.get().companyReports()));
        return new SecurityLookup(known, text -> found(context, text));
    }

    private static List<SecurityLookup.Security> watched(DesktopContext context) {
        List<SecurityLookup.Security> result = new ArrayList<>();
        for (Watchlist list : context.watchlists().all()) {
            for (WatchlistEntry entry : list.entries()) {
                if (!entry.isin().isEmpty()) result.add(new SecurityLookup.Security(entry.isin(), entry.wkn(), "", entry.instrumentName()));
            }
        }
        return result;
    }

    private static List<SecurityLookup.Security> members(DesktopContext context) {
        List<SecurityLookup.Security> result = new ArrayList<>();
        for (MarketIndex index : context.indices().catalog().indexes()) {
            context.indices().composition(index.isin()).ifPresent(composition -> {
                for (IndexMember member : composition.members()) result.add(new SecurityLookup.Security(member.isin(), "", "", member.name()));
            });
        }
        return result;
    }

    private static List<SecurityLookup.Security> listed(SecCompanies companies) {
        return companies.listed().stream().map(share -> new SecurityLookup.Security(share.isin(), "", share.symbol(), share.name())).toList();
    }

    /** The broker's instrument id is the ISIN of a security; an instrument without one is of no use here. */
    private static List<SecurityLookup.Security> found(DesktopContext context, String text) {
        List<SecurityLookup.Security> result = new ArrayList<>();
        for (Instrument instrument : context.overview().findInstruments(text).instruments()) {
            Instrument known = InstrumentMasterData.withIsinFromId(instrument);
            if (!known.isin().isBlank() && !known.isIndex()) result.add(new SecurityLookup.Security(known.isin(), known.wkn(), "", known.name()));
        }
        return result;
    }
}
