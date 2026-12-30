package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.pullback.PullbackTools;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Finds the share an advisor names. A warrant or certificate leads to the share it is written on. */
final class ShareFinder implements PullbackTools.Finder {
    private static final Duration PATIENCE = Duration.ofSeconds(25);

    private final MarketOverview overview;
    private final ResearchServices services;
    private final Supplier<Optional<Instrument>> viewed;
    private final BooleanSupplier online;

    /**
     * @param viewed the stock the user has open in the window of the radar
     * @param online whether the provider can be asked
     */
    ShareFinder(MarketOverview overview, ResearchServices services, Supplier<Optional<Instrument>> viewed, BooleanSupplier online) {
        this.overview = overview;
        this.services = services;
        this.viewed = viewed;
        this.online = online;
    }

    @Override public PullbackTools.Found find(String text) {
        if (text.isEmpty()) {
            return new PullbackTools.Found(viewed.get().orElseThrow(() -> new IllegalArgumentException("Welche Aktie? view_list nennt die, die der Nutzer gerade ansieht.")), "");
        }
        NamedSecurities securities = new NamedSecurities(overview, services.findOr(SecurityLookup.class, new SecurityLookup(List.of(), null)));
        NamedSecurities.Found found = securities.find(text);
        if (!found.known()) throw new IllegalArgumentException("„" + text + "“: " + found.problem());
        return about(DeskMarkets.identified(found.instrument()));
    }

    /** What a security is about: a share itself, a product its underlying. */
    private PullbackTools.Found about(Instrument instrument) {
        if (instrument.isIndex()) throw new IllegalArgumentException("„" + instrument.name() + "“ ist ein Index. pullback_list zeigt, welche seiner Werte gefallen sind.");
        Subject subject = subject(instrument, services, online.getAsBoolean());
        if (subject.unknown()) throw new IllegalArgumentException("„" + instrument.name() + "“ ist ein Schein oder Zertifikat, und worauf es sich bezieht, ist nicht bekannt. Welche Aktie steht dahinter?");
        if (!subject.product()) return new PullbackTools.Found(instrument, "");
        Instrument base = subject.instrument();
        if (base.isIndex()) throw new IllegalArgumentException("„" + instrument.name() + "“ bezieht sich auf den Index „" + base.name() + "“. pullback_list zeigt, welche seiner Werte gefallen sind.");
        return new PullbackTools.Found(base, "„" + instrument.name() + "“ bezieht sich auf " + base.name() + "; betrachtet wird diese Aktie.");
    }

    /**
     * @param instrument the share or index behind a product, otherwise the security itself
     * @param product    whether it was a product that was asked about
     * @param unknown    whether nobody knows what the product refers to
     */
    record Subject(Instrument instrument, boolean product, boolean unknown) {
    }

    /**
     * Whose fall is meant by a security. Asks the provider about a product nobody has looked up yet. Blocking.
     *
     * @param online without a connection nobody answers, so there is nothing to wait for: what is known has to do
     */
    static Subject subject(Instrument instrument, ResearchServices services, boolean online) {
        if (instrument.isIndex() || DeskMarkets.company(instrument.isin())) return new Subject(instrument, false, false);
        ProductLinks links = services.findOr(ProductLinks.class, ProductLinks.none());
        ProductLink link = online ? links.await(instrument, PATIENCE) : links.focus(instrument);
        return link.underlying().map(base -> new Subject(DeskMarkets.identified(base), true, false)).orElseGet(() -> new Subject(instrument, link.product(), link.product()));
    }
}
