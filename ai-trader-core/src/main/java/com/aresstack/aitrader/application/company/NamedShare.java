package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.chart.ShortName;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The share of a company at the broker, found by the name the company goes by in America. Of most smaller American companies the
 * program knows only this name and the symbol, but prices go by the ISIN. The right one or none: a name that is merely similar
 * may be another company's.
 */
public final class NamedShare {
    /** What the American authority adds to a name: "Demo Motors Corp /DE/", "Demo Energie AG/ADR"; and the Danish legal form. */
    private static final String ADDED = "(\\s*[/\\\\]\\s*\\p{L}{2,4}\\s*[/\\\\]?|\\s+A[/ ]S)+$";
    /** What the broker adds without saying anything about the company. */
    private static final String IDLE = "the|usa?|new|sp|spons|ad[rs]s?|ho?ld?g?s?|gr|grp|\\d+|\\p{L}";

    private final MarketOverview market;

    public NamedShare(MarketOverview market) {
        this.market = market;
    }

    /**
     * Blocking: asks the broker's search, a second time when the whole name leads nowhere.
     *
     * @return empty when no share bears the name, or more than one
     */
    public Optional<Instrument> find(String name) {
        String company = name.strip().replaceFirst(ADDED, "");
        String words = ShortName.whole(company);
        if (words.isEmpty()) return Optional.empty();
        Map<String, Instrument> hits = new LinkedHashMap<>();
        search(company, words, hits);
        List<Instrument> same = named(company, hits, false);
        if (same.isEmpty()) {
            // The broker shortens long names: "Demo Finl Hldgs" is found by its first word.
            search(company, words.split(" ")[0], hits);
            same = named(company, hits, false);
            if (same.isEmpty()) same = named(company, hits, true);
        }
        List<Instrument> american = same.stream().filter(hit -> hit.isin().startsWith("US")).toList();
        if (!american.isEmpty()) same = american;
        return same.size() == 1 ? Optional.of(same.getFirst()) : Optional.empty();
    }

    private void search(String company, String words, Map<String, Instrument> hits) {
        // In Germany another company may bear the name of an American one, as Merck does.
        boolean german = company.matches("(?i).*\\b(AG|A G|SE|KGaA)\\b.*");
        market.findInstruments(words).instruments().stream().filter(hit -> SecurityForm.of(hit) == SecurityForm.STOCK)
                .map(InstrumentMasterData::withIsinFromId).filter(hit -> Isin.valid(hit.isin()) && (german || !hit.isin().startsWith("DE")))
                .forEach(hit -> hits.putIfAbsent(hit.isin(), hit));
    }

    private List<Instrument> named(String company, Map<String, Instrument> hits, boolean shortened) {
        return hits.values().stream().filter(hit -> same(company, market.commonName(hit), shortened)).toList();
    }

    /** @param shortened whether "finl" and "therap." may stand for "financial" and "therapeutics" */
    static boolean same(String company, String listed, boolean shortened) {
        String[] whole = telling(company), brief = telling(listed);
        if (String.join("", whole).equals(String.join("", brief))) return true;
        if (brief.length < whole.length || !brief[0].equals(whole[0])) return false;
        for (int at = 1; at < brief.length; at++) {
            if (at >= whole.length ? !brief[at].matches(IDLE) : !brief[at].equals(whole[at]) && !(shortened && shortens(brief[at], whole[at], listed))) return false;
        }
        return true;
    }

    /** The first letter and further ones in their order. The mere beginning needs its full stop: "Gold" is not short for "Goldmining". */
    private static boolean shortens(String brief, String whole, String listed) {
        return brief.length() > 1 && whole.matches(String.join(".*", brief.split("")) + ".*")
                && (!whole.startsWith(brief) || listed.toLowerCase(Locale.ROOT).contains(brief + "."));
    }

    /** "U.S. Demo-Bank Inc." and "US DEMO BANK CORP." are both [us, demo, bank]. */
    private static String[] telling(String name) {
        String spaced = name.replaceAll("(?<=\\b\\p{L})\\.(?=\\p{L}\\b)", "").replace('.', ' ');
        return ShortName.whole(spaced).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip().split(" ");
    }
}
