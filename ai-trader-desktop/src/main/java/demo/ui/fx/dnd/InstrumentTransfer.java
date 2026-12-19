package demo.ui.fx.dnd;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.List;
import java.util.Objects;

/**
 * An instrument carried by a drag-and-drop, from a watchlist, a search, an index, the depot or a
 * derivative finder into an instrument-bound panel.
 *
 * <p>Either a resolved {@link Instrument} (with an optional listing, e.g. a watchlist entry's
 * venue) or only an identifier the workspace resolves at the broker, e.g. the ISIN of an index
 * member or a finder hit that has no broker instrument yet.
 *
 * @param label short name shown while dragging
 */
public record InstrumentTransfer(Instrument instrument, Listing listing, String instrumentId, String label) {
    public InstrumentTransfer {
        if (instrument == null && (instrumentId == null || instrumentId.isBlank())) {
            throw new IllegalArgumentException("Instrument or instrument id is required.");
        }
        if (instrument != null && listing != null && !listing.instrumentId().equals(instrument.id())) {
            throw new IllegalArgumentException("Listing does not belong to the instrument.");
        }
        instrumentId = instrument != null ? instrument.id() : instrumentId.strip();
        label = label == null || label.isBlank() ? (instrument != null ? instrument.name() : instrumentId) : label;
    }

    public static InstrumentTransfer of(Instrument instrument) {
        return new InstrumentTransfer(Objects.requireNonNull(instrument, "instrument"), null, null, null);
    }

    public static InstrumentTransfer of(Instrument instrument, Listing listing) {
        return new InstrumentTransfer(Objects.requireNonNull(instrument, "instrument"), listing, null, null);
    }

    /** A listing known by name only, e.g. a watchlist entry; master data is completed by the workspace. */
    public static InstrumentTransfer of(String name, Listing listing, String isin, String wkn) {
        Instrument instrument = new Instrument(listing.instrumentId(), name == null ? listing.instrumentId() : name,
                listing.venue(), listing.currency(), isin == null ? "" : isin, wkn == null ? "" : wkn,
                listing.priceFactor(), List.of(listing.exchangeId()));
        return new InstrumentTransfer(instrument, listing, null, name);
    }

    /** Only an identifier such as an ISIN or WKN; resolved when dropped. */
    public static InstrumentTransfer byId(String instrumentId, String label) {
        return new InstrumentTransfer(null, null, instrumentId, label);
    }

    public boolean resolved() {
        return instrument != null;
    }
}
