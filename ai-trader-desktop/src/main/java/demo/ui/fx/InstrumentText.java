package demo.ui.fx;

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
