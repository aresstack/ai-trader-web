package demo.ui.fx;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;

import java.util.List;
import java.util.Optional;

/**
 * Finds the broker's instrument for an ISIN. The broker's instrument details carry no ISIN
 * field; for securities its instrument id is the ISIN. So an instrument counts as the one asked
 * for when either its ISIN field or its id is exactly that ISIN; a similar name never does.
 */
public final class BrokerInstruments {
    private BrokerInstruments() {
    }

    /** Blocking; the result carries the ISIN also when the broker left the field empty. */
    public static Optional<Instrument> byIsin(MarketOverview overview, String isin) {
        if (isin == null || isin.isBlank()) return Optional.empty();
        String wanted = isin.strip();
        try {
            Optional<Instrument> direct = overview.instrument(wanted).filter(found -> matches(found, wanted));
            if (direct.isPresent()) return direct.map(InstrumentMasterData::withIsinFromId);
        } catch (RuntimeException unknownId) {
            // The id is not the ISIN at this provider: the search decides.
        }
        return match(overview.findInstruments(wanted).instruments(), wanted);
    }

    static Optional<Instrument> match(List<Instrument> found, String isin) {
        return found.stream().filter(candidate -> matches(candidate, isin)).findFirst().map(InstrumentMasterData::withIsinFromId);
    }

    private static boolean matches(Instrument candidate, String isin) {
        return isin.equalsIgnoreCase(candidate.isin()) || (candidate.isin().isBlank() && isin.equalsIgnoreCase(candidate.id()));
    }
}
