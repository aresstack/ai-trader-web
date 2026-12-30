package com.aresstack.aitrader.adapter.demo.trading.marketdata;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.marketdata.PriceSource;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Synthetic non-venue sources for the demo underlying, so the demo shows every kind of source
 * next to the demo venues: an issuer indication, a value calculated back from a tracker and a
 * delayed third-party value that lags behind. All of them follow the demo venue price by fixed
 * factors; nothing here describes a real product or provider.
 */
public final class DemoPriceSources implements PriceSource {
    public static final InstrumentRef TRACKER = new InstrumentRef("DEMO-TR1", "DEMO05", "", "Demo Tracker");
    /** Pieces of the demo underlying per tracker. */
    public static final String TRACKER_RATIO = "0.1";
    private static final BigDecimal FALLBACK = new BigDecimal("100.00");
    private static final MathContext MC = MathContext.DECIMAL64;

    private final TradingData data;
    private final Clock clock;

    public DemoPriceSources(TradingData data, Clock clock) {
        this.data = data;
        this.clock = clock;
    }

    @Override public String id() {
        return "demo";
    }

    @Override public List<PriceCandidate> candidates(UnderlyingRequest request) {
        if (request.instrument() == null || !request.instrument().sameInstrument(TradingFixtures.UNDERLYING)) return List.of();
        BigDecimal base = base();
        Instant now = clock.instant();
        BigDecimal indication = base.multiply(new BigDecimal("1.0004"), MC).setScale(2, RoundingMode.HALF_UP);
        BigDecimal trackerMid = base.multiply(new BigDecimal(TRACKER_RATIO), MC).setScale(3, RoundingMode.HALF_UP);
        BigDecimal derived = trackerMid.divide(new BigDecimal(TRACKER_RATIO), MC).setScale(2, RoundingMode.HALF_UP);
        BigDecimal lagging = base.multiply(new BigDecimal("1.0060"), MC).setScale(2, RoundingMode.HALF_UP);
        return List.of(
                new PriceCandidate("demo:indication", TradingFixtures.ISSUER + " (Indikation)", PriceKind.ISSUER_INDICATION, indication,
                        null, null, "EUR", now.minusSeconds(2), DataQuality.FIXTURE, Duration.ZERO, false, TradingFixtures.PRODUCT,
                        "Basiswertindikation zu " + TradingFixtures.PRODUCT.label(), true, "Unverbindliche Indikation des Emittenten."),
                new PriceCandidate("demo:tracker", TRACKER.label() + " (" + TradingFixtures.ISSUER + ")", PriceKind.DERIVED_LINEAR, derived,
                        null, null, "EUR", now.minusSeconds(3), DataQuality.FIXTURE, Duration.ZERO, false, TRACKER,
                        trackerMid.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " EUR ÷ " + TRACKER_RATIO.replace('.', ','), true, ""),
                new PriceCandidate("demo:screener", "Demo-Screener", PriceKind.THIRD_PARTY, lagging, null, null, "EUR",
                        now.minus(Duration.ofMinutes(15)), DataQuality.DELAYED, Duration.ofMinutes(15), false, null, "", true,
                        "Verzögerte Fremdquelle, nur zur Orientierung."));
    }

    /** Middle of the first demo venue with both sides, at night the last one; else a fixed price. */
    private BigDecimal base() {
        for (Listing listing : data.listings(TradingFixtures.UNDERLYING)) {
            QuoteSnapshot quote = data.quote(listing);
            if (quote.bid().available() && quote.ask().available()) return quote.bid().value().add(quote.ask().value()).divide(BigDecimal.valueOf(2), MC);
        }
        return FALLBACK;
    }
}
