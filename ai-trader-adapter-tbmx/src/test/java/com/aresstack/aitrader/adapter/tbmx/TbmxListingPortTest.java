package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class TbmxListingPortTest {
    private final TbmxListingPort port = new TbmxListingPort(null);

    @Test void joinsConfirmedProviderIdentifiers() {
        assertEquals("SYNTH.TEST", port.listingId("SYNTH", "TEST"));
        assertThrows(IllegalArgumentException.class, () -> port.listingId("SYNTH", ""));
        assertThrows(IllegalArgumentException.class, () -> port.listingId(null, "TEST"));
    }

    @Test void mapsVenueAndKeepsMissingPriceFactorUnknown() {
        Instrument instrument = new Instrument("SYNTH", "Synthetic", "", "",
                "", "", null, Collections.singletonList("TEST"));
        Listing listing = port.decode(instrument, "TEST", "SYNTH.TEST",
                "{\"exchange\":{\"name\":\"Test Exchange\"},\"currency\":{\"id\":\"EUR\"}}");
        assertEquals("SYNTH.TEST", listing.id().value());
        assertEquals("Test Exchange", listing.venue());
        assertEquals("EUR", listing.currency());
        assertNull(listing.priceFactor());
        assertThrows(IllegalStateException.class,
                () -> port.decode(instrument, "TEST", "SYNTH.TEST", "[]"));
    }
}
