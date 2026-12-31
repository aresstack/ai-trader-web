package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.evidence.EvidenceLab;
import com.aresstack.aitrader.analysis.evidence.PriceArchive;
import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.evidence.ShareReading;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.SelectionDefaults;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Reads any share the broker knows, measured or not, and says what it gives at the moment. */
final class ShareReader implements ShareReading.Reader {
    private final EvidenceLab lab;
    private final StoredPrices prices;
    private final ResearchServices services;
    private final MarketOverview overview;

    ShareReader(EvidenceLab lab, StoredPrices prices, ResearchServices services, MarketOverview overview) {
        this.lab = lab;
        this.prices = prices;
        this.services = services;
        this.overview = overview;
    }

    @Override public ShareReading read(String security, int tradingDays) {
        return lab.read(history(share(security)), tradingDays);
    }

    @Override public PastCases past(String security, String subjectId, Situation situation, int days) {
        PriceArchive.Listed share = share(security);
        // What the measurement has stored is there at once; any other share is searched now.
        return lab.situation(share.isin()).equals(Situation.ANY) ? lab.past(history(share), subjectId, situation, days) : lab.past(subjectId, situation, share.isin(), days);
    }

    private PriceArchive.Listed share(String security) {
        if (security == null || security.isBlank()) throw new IllegalArgumentException("Welche Aktie? view_list nennt die, die der Nutzer gerade ansieht.");
        return measured(security.strip()).or(() -> searched(security.strip())).orElseThrow(() -> new IllegalArgumentException("Zu „" + security + "“ finde ich keine Aktie."));
    }

    private PriceHistory history(PriceArchive.Listed share) {
        HomeMarket home = prices.home(share.market()).orElseThrow(() -> new IllegalArgumentException("Die Tageskurse sind noch nicht bereit."));
        DailyHistory history = services.find(DailyHistory.class).orElseThrow(() -> new IllegalArgumentException("Die Tageskurse sind noch nicht bereit."));
        Optional<DailySeries> series = history.series(share.isin(), share.name(), home, HistoryKeeper.ALL_SESSIONS);
        Optional<PriceHistory> known = series.map(found -> prices.history(found, share.name(), share.market(), home)).filter(found -> found.size() > 0);
        return known.orElseThrow(() -> new IllegalArgumentException("Für " + share.name() + " gibt es keine Tageskurse."));
    }

    /** A share of the indexes by ISIN or name; no request needed. */
    private Optional<PriceArchive.Listed> measured(String wanted) {
        List<PriceArchive.Listed> shares = prices.shares();
        String name = wanted.toLowerCase(Locale.ROOT);
        return shares.stream().filter(share -> share.isin().equalsIgnoreCase(wanted) || share.name().equalsIgnoreCase(wanted)).findFirst()
                .or(() -> {
                    List<PriceArchive.Listed> begin = shares.stream().filter(share -> share.name().toLowerCase(Locale.ROOT).startsWith(name)).toList();
                    return begin.size() == 1 ? Optional.of(begin.get(0)) : Optional.empty();
                });
    }

    private Optional<PriceArchive.Listed> searched(String wanted) {
        if (overview == null) return Optional.empty();
        return SelectionDefaults.instrument(overview.findInstruments(wanted).instruments(), wanted).filter(found -> !found.isin().isBlank())
                .map(ShareReader::listed);
    }

    private static PriceArchive.Listed listed(Instrument instrument) {
        String country = instrument.isin().substring(0, 2).toUpperCase(Locale.ROOT);
        Situation.Market market = switch (country) {
            case "US" -> Situation.Market.US;
            case "AT", "BE", "ES", "FI", "FR", "IE", "IT", "LU", "NL", "PT" -> Situation.Market.EURO;
            // Anything else is read where it trades in euros.
            default -> Situation.Market.GERMANY;
        };
        return new PriceArchive.Listed(instrument.isin(), instrument.name(), market);
    }
}
