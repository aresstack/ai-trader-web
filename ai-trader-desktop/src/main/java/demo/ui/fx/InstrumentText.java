package demo.ui.fx;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.port.NotConnected;
import com.aresstack.aitrader.application.search.InstrumentSearchFilter;
import com.aresstack.aitrader.application.search.SearchText;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.Listing;

import java.util.ArrayList;
import java.util.List;

/** Format instruments, listings and search outcomes consistently across windows. */
public final class InstrumentText {
    private InstrumentText() {
    }

    public static String label(Instrument instrument) {
        String key = !instrument.wkn().isBlank() ? instrument.wkn() : instrument.id();
        return instrument.name().isBlank() ? key : instrument.name() + " (" + key + ")";
    }

    public static String details(Instrument instrument) {
        List<String> lines = new ArrayList<>();
        lines.add(instrument.name());
        add(lines, "Typ", instrument.type());
        add(lines, "Symbol", instrument.symbol());
        add(lines, "WKN", instrument.wkn());
        String isin = InstrumentMasterData.withIsinFromId(instrument).isin();
        add(lines, "ISIN", isin);
        if (!instrument.id().equalsIgnoreCase(isin)) add(lines, "Kennung", instrument.id());
        add(lines, "Handelsplätze", String.join(", ", instrument.exchangeIds()));
        return String.join("\n", lines);
    }

    /**
     * What tells a search hit from others, below its name: what it is, its WKN, and what the broker calls it where
     * that is another name. "DAX" is "GERMANY DAX(TR)" there and stands under that name in the chart.
     */
    public static String hit(Instrument instrument, String shownName) {
        List<String> parts = new ArrayList<>();
        String number = instrument.wkn().isBlank() ? InstrumentMasterData.withIsinFromId(instrument).isin() : instrument.wkn();
        for (String part : List.of(instrument.type(), number)) if (!part.isBlank()) parts.add(part);
        if (!SearchText.sameName(instrument.name(), shownName)) parts.add(instrument.name());
        return String.join(" · ", parts);
    }

    public static String listing(Listing listing) {
        String venue = listing.venue();
        String label = venue.equalsIgnoreCase(listing.exchangeId()) ? venue : venue + " (" + listing.exchangeId() + ")";
        return listing.currency().isBlank() ? label : label + " · " + listing.currency();
    }

    /** The exchange as short as it stays clear, for a title bar; a foreign currency is said, the euro is not. */
    public static String venue(Listing listing) {
        return listing.currency().isBlank() || listing.currency().equals("EUR") ? listing.venue() : listing.venue() + " · " + listing.currency();
    }

    /** How many instruments a search found; only a list that was cut off says more. */
    public static String hitCount(InstrumentSearchResult result) {
        int count = result.instruments().size();
        if (count == 0) return result.unresolvedIds().isEmpty() ? "Keine Treffer" : result.unresolvedIds().size() + " Treffer ohne Angaben vom Broker";
        return result.omittedHits() == 0 ? count + " Treffer"
                : count + " von " + result.totalHits() + " Treffern · Suchbegriff genauer eingeben";
    }

    /** The same after a filter took some of them away; it cannot say anything about hits that were cut off. */
    public static String hitCount(InstrumentSearchFilter.Outcome outcome) {
        if (!outcome.filter().isActive()) return hitCount(outcome.source());
        int omitted = outcome.source().omittedHits();
        return outcome.instruments().size() + " von " + outcome.checked() + " Treffern"
                + (omitted == 0 ? "" : " · " + omitted + " weitere nicht geladen");
    }

    /** What a list of hits that shows their number itself has to say besides: that it is empty or not complete. */
    public static String hitNote(InstrumentSearchResult result) {
        if (result.instruments().isEmpty() || result.omittedHits() > 0) return hitCount(result);
        int missing = result.unresolvedIds().size();
        return missing == 0 ? "" : missing + (missing == 1 ? " weiterer" : " weitere") + " Treffer ohne Angaben vom Broker";
    }

    /** Which hits are missing because the broker says nothing about them, for a tooltip; empty when none is. */
    public static String missingHits(InstrumentSearchResult result) {
        List<String> ids = result.unresolvedIds();
        if (ids.isEmpty()) return "";
        String more = result.instruments().isEmpty() ? "" : ids.size() == 1 ? "weiterer " : "weitere ";
        return (ids.size() == 1 ? "Ein " + more + "Treffer fehlt" : ids.size() + " " + more + "Treffer fehlen")
                + ", weil der Broker keine Angaben dazu liefert:\n" + String.join(", ", ids);
    }

    /** Short description of the active filter restrictions, e.g. "Typ Aktie, Handelsplatz FRA". */
    public static String filterSummary(InstrumentSearchFilter filter) {
        List<String> parts = new ArrayList<>();
        if (filter.field() != InstrumentSearchFilter.Field.ALL) parts.add("nur " + filter.field().label());
        if (!filter.type().isEmpty()) parts.add("Typ " + filter.type());
        if (!filter.exchangeId().isEmpty()) parts.add("Handelsplatz " + filter.exchangeId());
        return parts.isEmpty() ? "keine" : String.join(", ", parts);
    }

    /** How old a price is by the provider's word ("realtime", "DLY", …), as the user says it; empty when it does not tell. */
    public static String priceAge(String quality) {
        String text = quality == null ? "" : quality.toLowerCase(java.util.Locale.ROOT);
        if (text.isBlank() || text.equals("unknown")) return "";
        if (text.contains("delay") || text.equals("dly") || text.contains("verz")) return "verzögert";
        if (text.contains("real") || text.equals("rt") || text.equals("live") || text.contains("echtzeit")) return "Echtzeit";
        if (text.contains("eod") || text.contains("end") || text.contains("close")) return "Tagesschluss";
        return "";
    }

    public static String failure(Throwable failure) {
        if (failure instanceof NotConnected) return "Nicht verbunden";
        String message = failure.getMessage();
        if (message == null || message.isBlank()) return "Abruf fehlgeschlagen.";
        if (message.contains("TBMX-Verbindung")) return "Nicht verbunden";
        return message.replace("TBMX-", "").replace("TBMX", "Broker");
    }

    private static void add(List<String> lines, String label, String value) {
        if (value != null && !value.isBlank()) lines.add(label + ": " + value);
    }
}
