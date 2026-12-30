package demo.ui.fx;

import com.aresstack.aitrader.application.search.InstrumentSearchFilter;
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
        add(lines, "ISIN", instrument.isin());
        add(lines, "Kennung", instrument.id());
        add(lines, "Handelsplätze", String.join(", ", instrument.exchangeIds()));
        return String.join("\n", lines);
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

    public static String incompleteHint(InstrumentSearchResult result) {
        List<String> notes = new ArrayList<>();
        if (!result.unresolvedIds().isEmpty()) {
            notes.add(result.unresolvedIds().size() + " Treffer ohne verfügbare Instrumentdetails");
        }
        if (result.omittedHits() > 0) {
            notes.add(result.omittedHits() + " weitere Treffer nicht geladen – Suchbegriff eingrenzen");
        }
        return String.join(" · ", notes);
    }

    /** Status line of a search: counts, filter scope and hits the filter could not check. */
    public static String searchStatus(InstrumentSearchFilter.Outcome outcome) {
        InstrumentSearchResult source = outcome.source();
        if (!outcome.filter().isActive()) {
            int count = outcome.instruments().size();
            String text = count + (count == 1 ? " Ergebnis" : " Ergebnisse");
            String incomplete = incompleteHint(source);
            return incomplete.isEmpty() ? text : text + " · " + incomplete;
        }
        String text = outcome.instruments().size() + " von " + outcome.checked() + " geladenen Treffern · lokal gefiltert";
        int unchecked = outcome.unchecked();
        return unchecked == 0 ? text : text + " · " + unchecked + " weitere Treffer nicht geprüft – Suchbegriff eingrenzen";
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
        String message = failure.getMessage();
        if (message == null || message.isBlank()) return "Abruf fehlgeschlagen.";
        if (message.contains("TBMX-Verbindung")) return "Nicht verbunden";
        return message.replace("TBMX-", "").replace("TBMX", "Broker");
    }

    private static void add(List<String> lines, String label, String value) {
        if (value != null && !value.isBlank()) lines.add(label + ": " + value);
    }
}
