package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class InstrumentMasterDataTest {
    /** As the broker describes E.ON: no ISIN field, but WKN, type and all venues. */
    private final Instrument eonDetails = new Instrument("DE000ENAG999", "E.ON SE Namens-Aktien o.N.", "ETR, FRA, TGT", "",
            "", "ENAG99", BigDecimal.ONE, List.of("ETR", "FRA", "TGT"), "EOAN", "Aktie");
    /** As an older watchlist entry or a bare chart listing hands it over: id, name and one venue only. */
    private final Instrument eonFromWatchlist = new Instrument("DE000ENAG999", "E.ON SE Namens-Aktien o.N.", "Frankfurt", "EUR",
            "", "", BigDecimal.ONE, List.of("FRA"));

    @Test void completesMissingMasterDataFromBrokerDetailsAndDerivesIsinFromInstrumentId() {
        AtomicInteger lookups = new AtomicInteger();
        InstrumentMasterData masterData = new InstrumentMasterData(id -> {
            lookups.incrementAndGet();
            return id.equals(eonDetails.id()) ? Optional.of(eonDetails) : Optional.empty();
        });
        Instrument completed = masterData.complete(eonFromWatchlist);
        assertEquals("DE000ENAG999", completed.isin(), "ISIN for the Informer");
        assertEquals("ENAG99", completed.wkn());
        assertEquals("Aktie", completed.type());
        assertEquals(List.of("FRA", "ETR", "TGT"), completed.exchangeIds(), "known venue first, then all others");
        assertEquals("Frankfurt", completed.venue(), "the caller's venue is kept");
        assertEquals("EUR", completed.currency(), "the caller's currency is kept");
        assertEquals("EOAN", completed.symbol());

        masterData.complete(eonFromWatchlist);
        assertEquals(1, lookups.get(), "found details are remembered");
    }

    @Test void derivesIsinFromIdWhenNotConnected() {
        InstrumentMasterData masterData = new InstrumentMasterData(id -> {
            throw new IllegalStateException("Nicht verbunden");
        });
        Instrument completed = masterData.complete(eonFromWatchlist);
        assertEquals("DE000ENAG999", completed.isin());
        assertEquals("", completed.wkn(), "nothing else is invented");
    }

    @Test void keepsKnownValuesAndNeverGuessesAnIsinFromOtherIds() {
        Instrument withIsin = new Instrument("X1", "Name", "", "", "DE0005557508", "555750", null, List.of("ETR"));
        Instrument details = new Instrument("X1", "Other", "", "", "", "999999", null, List.of("ETR", "FRA"), "", "Aktie");
        InstrumentMasterData masterData = new InstrumentMasterData(id -> Optional.of(details));
        Instrument completed = masterData.complete(withIsin);
        assertEquals("DE0005557508", completed.isin());
        assertEquals("555750", completed.wkn(), "a known WKN is not overwritten");
        assertEquals("Name", completed.name());
        assertEquals("Aktie", completed.type());

        Instrument opaque = new Instrument("12345", "12345", "", "", "", "", null, List.of());
        InstrumentMasterData unknown = new InstrumentMasterData(id -> Optional.empty());
        assertEquals("", unknown.complete(opaque).isin(), "a non-ISIN id is not reinterpreted");
        Instrument badCheckDigit = new Instrument("DE000ENAG998", "x", "", "", "", "", null, List.of());
        assertEquals("", unknown.complete(badCheckDigit).isin(), "an id with a wrong check digit is not an ISIN");
    }

    @Test void nameThatOnlyRepeatsTheIdIsReplaced() {
        Instrument bare = new Instrument("DE000ENAG999", "DE000ENAG999", "Frankfurt", "EUR", "", "", BigDecimal.ONE, List.of("FRA"));
        Instrument completed = new InstrumentMasterData(id -> Optional.of(eonDetails)).complete(bare);
        assertEquals("E.ON SE Namens-Aktien o.N.", completed.name());
    }

    @Test void detailsOfAnotherInstrumentAreIgnored() {
        Instrument other = new Instrument("DE0005557508", "Telekom", "", "", "", "555750", null, List.of("ETR", "FRA"), "", "Aktie");
        Instrument completed = new InstrumentMasterData(id -> Optional.of(other)).complete(eonFromWatchlist);
        assertEquals("", completed.wkn());
        assertEquals("DE000ENAG999", completed.isin());
    }

    @Test void completeInstrumentNeedsNoLookup() {
        Instrument full = new Instrument("DE0005557508", "Telekom", "", "", "DE0005557508", "555750", null,
                List.of("ETR", "FRA"), "", "Aktie");
        InstrumentMasterData masterData = new InstrumentMasterData(id -> fail("no lookup expected"));
        assertSame(full, masterData.complete(full));
        assertNull(masterData.complete(null));
    }
}
