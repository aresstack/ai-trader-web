package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.briefing.PriceRange;

import java.util.Optional;

/**
 * What the price and the pieces of today are measured by, from the candles of the very venue and so in its currency.
 *
 * @param year   lowest and highest price of the last 52 weeks before today; empty where the venue has no candles
 * @param volume what is usually traded there; empty where that is too little to tell
 */
public record VenueHistory(Optional<PriceRange> year, Optional<UsualVolume> volume) {
    public static final VenueHistory NONE = new VenueHistory(Optional.empty(), Optional.empty());
}
