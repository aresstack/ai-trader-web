package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import java.util.List;

public interface ListingPort {
    List<Listing> findListings(Instrument instrument);
}
