package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The security a page is about, and whose session decides what "today" means.
 *
 * @param listing the listing the user looks at; null when none is chosen yet
 * @param home    the market the security is at home in; its session, prices and currency are the ones a
 *                valuation and a comparison need, wherever the user himself trades
 * @param company the security whose business, dates and news the page tells: the security itself, for a
 *                derivative its underlying, null when that is not known
 */
public record Subject(Instrument instrument, Listing listing, SecurityForm form, HomeMarket home, Instrument company) {
    /** Indexes are kept apart from shares, because one ISIN may be quoted as an index in points and in euros. */
    public static final HomeMarket INDEXES = new HomeMarket("index", "Leitindizes", "", List.of(), List.of(), ZoneId.of("Europe/Berlin"));
    private static final Set<String> AMERICAN = Set.of("US6488151084", "US2605661048", "US6311011026", "XC0009694271", "US78380F1021");
    /** What an index calls itself, or the place it is listed under, when it holds what trades in New York. */
    private static final Pattern NAMED_AMERICAN = Pattern.compile("\\bUSA?\\b(?![- ]?(Dollar|\\$))|\\bU\\.S\\.");
    private static final Pattern WITHOUT_AMERICA = Pattern.compile("\\bex[- ]", Pattern.CASE_INSENSITIVE);

    public Subject {
        Objects.requireNonNull(instrument, "instrument");
        form = form == null ? SecurityForm.of(instrument) : form;
        home = home == null ? HomeMarket.GERMANY : home;
    }

    /** A security that is described by itself. */
    public static Subject of(Instrument instrument, Listing listing, MarketMap map) {
        SecurityForm form = SecurityForm.of(instrument);
        return new Subject(instrument, listing, form, home(instrument, listing, map), form == SecurityForm.DERIVATIVE ? null : instrument);
    }

    /** A derivative whose underlying became known: the business side of the page tells the underlying's story. */
    public Subject withCompany(Instrument underlying, MarketMap map) {
        return new Subject(instrument, listing, form, home(underlying, null, map), underlying);
    }

    /**
     * American are the securities with an American ISIN, the members of American indexes whatever their seat
     * (many large ones sit in Ireland or Switzerland), and foreign ones the user looks at in New York.
     * Everything else is read in Germany, where comdirect quotes all of it in euros.
     */
    static HomeMarket home(Instrument instrument, Listing listing, MarketMap map) {
        if (instrument.isIndex()) return INDEXES;
        String isin = instrument.isin().strip().toUpperCase(Locale.ROOT);
        if (home(isin, map) == HomeMarket.US) return HomeMarket.US;
        return !isin.startsWith("DE") && listing != null && HomeMarket.US.choose(List.of(listing)).isPresent() ? HomeMarket.US : HomeMarket.GERMANY;
    }

    /** The home market of a company of which only the ISIN is known. */
    static HomeMarket home(String isin, MarketMap map) {
        String key = isin.strip().toUpperCase(Locale.ROOT);
        if (key.startsWith("US")) return HomeMarket.US;
        if (key.isEmpty() || map == null) return HomeMarket.GERMANY;
        return map.companies().stream().filter(company -> company.isin().equals(key)).findFirst()
                .filter(company -> company.indexes().stream().anyMatch(Subject::american))
                .map(company -> HomeMarket.US).orElse(HomeMarket.GERMANY);
    }

    private static boolean american(MarketMap.IndexEntry entry) {
        if (AMERICAN.contains(entry.index().isin().toUpperCase(Locale.ROOT))) return true;
        String name = entry.index().name();
        return !WITHOUT_AMERICA.matcher(name).find()
                && (NAMED_AMERICAN.matcher(name).find() || entry.regions().size() == 1 && NAMED_AMERICAN.matcher(entry.regions().getFirst()).find());
    }

    /** Stable key of the security: its ISIN, else its WKN, else the provider's id. */
    public String key() {
        return key(instrument);
    }

    public static String key(Instrument instrument) {
        if (!instrument.isin().isBlank()) return instrument.isin().strip().toUpperCase(Locale.ROOT);
        return instrument.wkn().isBlank() ? instrument.id() : instrument.wkn().strip().toUpperCase(Locale.ROOT);
    }

    /** Whether prices of the listing the user looks at are the home market's prices. */
    public boolean atHome() {
        return listing != null && home.choose(List.of(listing)).isPresent();
    }

    /** Trading hours of the home market. */
    public MarketSession session() {
        return MarketSession.of(home.zone()).orElse(MarketSession.XETRA);
    }
}
