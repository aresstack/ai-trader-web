package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.search.KnownInstrument;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The security somebody means with a name, WKN, ISIN or US symbol, as the desk trades it; indexes and warrants too. A
 * name that fits several is never guessed: the answer says which ones there are.
 */
public final class NamedSecurities {
    private static final int OTHERS = 8;

    /**
     * @param instrument the one meant; null when there is none
     * @param others     further ones the words fit, in words
     * @param problem    why there is none, as a sentence; empty when there is one
     */
    public record Found(Instrument instrument, List<String> others, String problem) {
        public Found {
            others = List.copyOf(others);
        }

        public boolean known() {
            return instrument != null;
        }
    }

    private final MarketOverview market;
    private final SecurityLookup lookup;

    /** @param lookup knows US symbols and the names of the user's own lists, also without a connection */
    public NamedSecurities(MarketOverview market, SecurityLookup lookup) {
        this.market = market;
        this.lookup = lookup;
    }

    /** Blocking: asks the broker's search. */
    public Found find(String words) {
        String asked = words == null ? "" : words.strip();
        if (asked.isEmpty()) return none("Kein Wertpapier genannt.");
        List<Instrument> hits = List.of();
        String failure = "";
        try {
            hits = market.findInstruments(asked).instruments();
            Optional<Instrument> meant = hits.stream().filter(hit -> market.means(asked, hit) || asked.equalsIgnoreCase(hit.name())).findFirst();
            if (meant.isPresent()) return new Found(meant.get(), List.of(), "");
        } catch (RuntimeException unavailable) {
            failure = reason(unavailable);
        }
        SecurityLookup.Answer known = lookup.find(asked);
        List<String> others = known.others().stream().map(SecurityLookup.Security::described).toList();
        if (known.found()) {
            // The broker's search was in doubt, so what else it found belongs in the answer.
            if (others.isEmpty()) others = hits.stream().filter(hit -> !isin(hit).equalsIgnoreCase(known.security().isin())).limit(OTHERS / 2).map(this::title).toList();
            return found(known.security(), "", others, failure);
        }
        KnownInstrument noShare = known.noShare();
        if (noShare != null) return found(new SecurityLookup.Security(noShare.isin(), noShare.wkn(), "", noShare.name()), noShare.kind(), others, failure);
        if (!failure.isEmpty() && others.isEmpty()) return none("Die Suche geht gerade nicht: " + failure);
        if (hits.size() == 1) return new Found(hits.get(0), List.of(), "");
        if (others.isEmpty()) others = hits.stream().limit(OTHERS).map(this::title).toList();
        return others.isEmpty() ? none("Dazu finde ich kein Wertpapier.")
                : new Found(null, others, "Das können mehrere sein: " + String.join("; ", others) + ". Nenn die WKN oder ISIN.");
    }

    /**
     * The broker's instrument of a security known by other means; without the broker what is known of it.
     *
     * @param type what it is, e.g. "Index"; empty for a share
     */
    private Found found(SecurityLookup.Security security, String type, List<String> others, String failure) {
        if (failure.isEmpty()) {
            try {
                Optional<Instrument> instrument = instrument(security.isin().isEmpty() ? security.name() : security.isin());
                if (instrument.isPresent()) return new Found(instrument.get(), others, "");
            } catch (RuntimeException unavailable) {
                failure = reason(unavailable);
            }
        }
        if (failure.isEmpty()) return new Found(null, others, security.described() + " ist beim Broker nicht zu finden.");
        if (security.isin().isEmpty()) return new Found(null, others, "Die Suche geht gerade nicht: " + failure);
        return new Found(new Instrument(security.isin(), security.name(), "", "", security.isin(), security.wkn(), null, List.of(), "", type), others, "");
    }

    private Optional<Instrument> instrument(String key) {
        List<Instrument> found = market.findInstruments(key).instruments();
        Optional<Instrument> exact = found.stream().filter(instrument -> key.equalsIgnoreCase(instrument.isin()) || key.equalsIgnoreCase(instrument.id())).findFirst();
        // An ISIN is found or not; whatever else comes back for it is another security.
        return exact.isPresent() || Isin.valid(key) ? exact : found.stream().findFirst();
    }

    /** "Demo Industries AG (WKN DEMO01, ISIN DE000DEMO018)", under the name people know it by. */
    public String title(Instrument instrument) {
        List<String> ids = new ArrayList<>();
        if (!instrument.wkn().isBlank()) ids.add("WKN " + instrument.wkn());
        if (!isin(instrument).isBlank()) ids.add("ISIN " + isin(instrument));
        return market.commonName(instrument) + (ids.isEmpty() ? "" : " (" + String.join(", ", ids) + ")");
    }

    /**
     * The ISIN of what somebody names; empty when nobody knows it. Blocking, as {@link #find}.
     *
     * @throws IllegalArgumentException in words when several fit
     */
    public String isinOf(String words) {
        Found found = find(words);
        if (found.known()) return isin(found.instrument());
        if (!found.others().isEmpty()) throw new IllegalArgumentException(found.problem());
        return "";
    }

    /** The broker's id of a security is its ISIN. */
    private static String isin(Instrument instrument) {
        return instrument.isin().isBlank() && Isin.valid(instrument.id()) ? instrument.id() : instrument.isin();
    }

    private static Found none(String problem) {
        return new Found(null, List.of(), problem);
    }

    static String reason(Throwable failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) return "Der Abruf ist fehlgeschlagen.";
        return message.contains("TBMX-Verbindung") ? "Keine Verbindung zum Broker." : message.strip();
    }
}
