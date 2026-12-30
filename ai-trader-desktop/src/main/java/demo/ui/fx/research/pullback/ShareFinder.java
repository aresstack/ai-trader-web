package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.pullback.PullbackTools;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Finds the share an advisor names: first among the stocks the program knows, which needs no connection, then with the
 * broker's search. A warrant or certificate leads to the share it is written on.
 */
final class ShareFinder implements PullbackTools.Finder {
    private static final Duration PATIENCE = Duration.ofSeconds(25);

    private final DesktopContext context;
    private final DeskMarkets markets;
    private final Supplier<Optional<Instrument>> viewed;
    private final SecurityLookup lookup;

    /** @param viewed the stock the user has open in the window of the radar */
    ShareFinder(DesktopContext context, DeskMarkets markets, Supplier<Optional<Instrument>> viewed) {
        this.context = context;
        this.markets = markets;
        this.viewed = viewed;
        lookup = new SecurityLookup(List.of(this::watched, this::members), this::searched);
    }

    @Override public PullbackTools.Found find(String text) {
        if (text.isEmpty()) {
            return new PullbackTools.Found(viewed.get().orElseThrow(() -> new IllegalArgumentException("Welche Aktie? view_list nennt die, die der Nutzer gerade ansieht.")), "");
        }
        SecurityLookup.Answer answer = lookup.find(text);
        if (!answer.found()) {
            throw new IllegalArgumentException(answer.others().isEmpty() ? "Zu „" + text + "“ finde ich keine Aktie."
                    : "„" + text + "“ passt auf mehrere: " + String.join("; ", answer.others().stream().map(SecurityLookup.Security::described).toList()) + ". Welche ist gemeint?");
        }
        SecurityLookup.Security security = answer.security();
        if (security.isin().isEmpty()) throw new IllegalArgumentException("Zu " + security.described() + " ist keine ISIN bekannt, deshalb gibt es keine Tageskurse.");
        if (DeskMarkets.company(security.isin())) return new PullbackTools.Found(share(security.isin(), security.name()), "");
        return about(broker(security).orElseGet(() -> share(security.isin(), security.name())));
    }

    /** What a security is about: a share itself, a product its underlying. */
    private PullbackTools.Found about(Instrument instrument) {
        if (instrument.isIndex()) throw new IllegalArgumentException("„" + instrument.name() + "“ ist ein Index. pullback_list zeigt, welche seiner Werte gefallen sind.");
        ProductLink link = markets.link(instrument, PATIENCE);
        if (link.underlying().isEmpty()) {
            if (link.product()) throw new IllegalArgumentException("„" + instrument.name() + "“ ist ein Schein oder Zertifikat, und worauf es sich bezieht, ist nicht bekannt. Welche Aktie steht dahinter?");
            return new PullbackTools.Found(instrument, "");
        }
        Instrument base = link.underlying().get();
        if (base.isIndex()) throw new IllegalArgumentException("„" + instrument.name() + "“ bezieht sich auf den Index „" + base.name() + "“. pullback_list zeigt, welche seiner Werte gefallen sind.");
        return new PullbackTools.Found(base, "„" + instrument.name() + "“ bezieht sich auf " + base.name() + "; betrachtet wird diese Aktie.");
    }

    private Optional<Instrument> broker(SecurityLookup.Security security) {
        try {
            return SelectionDefaults.instrument(context.overview().findInstruments(security.isin()).instruments(), security.isin()).map(InstrumentMasterData::withIsinFromId);
        } catch (RuntimeException unavailable) {
            // Not connected; the prices kept on disk are found by the ISIN alone.
            return Optional.empty();
        }
    }

    private static Instrument share(String isin, String name) {
        return new Instrument(isin, name, "", "", isin, "", null, List.of(), "", "");
    }

    private List<SecurityLookup.Security> watched() {
        List<SecurityLookup.Security> found = new ArrayList<>();
        if (context.watchlists() == null) return found;
        context.watchlists().all().forEach(list -> {
            for (WatchlistEntry entry : list.entries()) if (!entry.isin().isEmpty()) found.add(new SecurityLookup.Security(entry.isin(), entry.wkn(), "", entry.instrumentName()));
        });
        return found;
    }

    private List<SecurityLookup.Security> members() {
        return markets.known().stream().map(member -> new SecurityLookup.Security(member.isin(), "", "", member.name())).toList();
    }

    private List<SecurityLookup.Security> searched(String text) {
        return context.overview().findInstruments(text).instruments().stream().map(InstrumentMasterData::withIsinFromId).filter(found -> !found.isin().isBlank())
                .map(found -> new SecurityLookup.Security(found.isin(), found.wkn(), found.symbol(), found.name())).toList();
    }
}
