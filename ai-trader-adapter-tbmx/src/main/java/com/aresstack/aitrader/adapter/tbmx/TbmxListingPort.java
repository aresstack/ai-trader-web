package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.List;

public final class TbmxListingPort implements ListingPort {
    public TbmxListingPort(TbmxSnapshotClient client) {
    }

    @Override public List<Listing> findListings(Instrument instrument) {
        throw new UnsupportedOperationException(
                "Handelsplatzsuche ist nicht verfügbar: Das Format der Listing-ID ist noch nicht verifiziert.");
    }
}
