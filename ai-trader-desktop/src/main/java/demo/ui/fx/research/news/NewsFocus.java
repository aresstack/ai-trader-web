package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.events.CompanyNames;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import demo.ui.fx.DemoMode;

import java.util.Set;

/**
 * What the news of a security are about: the share itself, the share or index behind a warrant, the market of an index,
 * or simply the name of anything else, e.g. gold.
 */
public final class NewsFocus {
    private NewsFocus() {
    }

    /** @param own ISINs of the user's shares, for the news on them */
    public static Focus of(Instrument chosen, ProductLinks links, MarketOverview overview, Set<String> own) {
        if (chosen == null) return Focus.none(own);
        Instrument subject = links.subject(DemoMode.active() ? DemoCompanies.withIsin(chosen) : chosen);
        String name = overview == null ? subject.name() : overview.commonName(subject);
        String isin = isin(subject);
        if (subject.isIndex()) return new Focus(subject.id(), isin, name, country(isin), own, name);
        boolean company = subject.type().equalsIgnoreCase("Aktie") || subject.type().isBlank() && !isin.isEmpty();
        String label = CompanyNames.shortName(name);
        // A company is found by its ISIN and by every way to write its name; gold or the dollar only by the word itself.
        return new Focus(subject.id(), isin, company ? "" : name, "", own, label.isBlank() ? name : label);
    }

    private static String isin(Instrument instrument) {
        if (Isin.valid(instrument.isin())) return instrument.isin();
        return NewsDeskSetup.isin(instrument.id());
    }

    /** The market an index belongs to, whose general news are its own; its ISIN begins with the country. */
    private static String country(String isin) {
        if (isin.length() < 2) return "";
        String code = isin.substring(0, 2);
        return code.equals("XS") || code.equals("XC") ? "" : code.equals("EU") ? HeadlinePlaces.EURO_AREA : code;
    }
}
