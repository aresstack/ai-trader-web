package com.aresstack.aitrader.adapter.demo.trading.derivative;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.Scenario;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.n;

/**
 * Synthetic products for valuation, scenarios and the maturity comparison. The demo underlying
 * stands at {@value #SPOT}; the quotes of the ladder are Black-Scholes values at a volatility of
 * 30 % and no interest, one cent either side. Nothing here describes a real security.
 */
public final class DerivativeFixtures {
    public static final String SPOT = "100";
    public static final String VOLATILITY = "0.30";

    private DerivativeFixtures() {
    }

    /** Underlying at {@value #SPOT}, 30 % volatility, no interest, no exchange rate. */
    public static MarketInputs inputs() {
        return inputs(SPOT, VOLATILITY, null);
    }

    /** Build inputs from texts; pass {@code null} for a value that is not delivered. */
    public static MarketInputs inputs(String spot, String volatility, String fxRate) {
        return new MarketInputs(TradingFixtures.price(spot), sourced(volatility, DataQuality.FIXTURE), sourced("0", DataQuality.FIXTURE),
                sourced(fxRate, DataQuality.FIXTURE), TradingFixtures.NOW);
    }

    private static Sourced<BigDecimal> sourced(String value, DataQuality quality) {
        return value == null ? null : Sourced.of(n(value), TradingFixtures.NOW, TradingFixtures.SOURCE, quality);
    }

    public static Listing listing(InstrumentRef product) {
        return new Listing(new ListingId(product.instrumentId() + "." + TradingFixtures.VENUE), product.instrumentId(), TradingFixtures.VENUE,
                "Demo Stuttgart", "EUR", BigDecimal.ONE);
    }

    /** A candidate with a fresh quote, minimum size 1, lot size 1 and a cent grid. */
    public static ProductCandidate candidate(DerivativeTerms terms, String bid, String ask) {
        return new ProductCandidate(terms, TradingFixtures.quote(listing(terms.product()), bid, ask), BigDecimal.ONE, BigDecimal.ONE,
                TradingFixtures.centGrid());
    }

    public static DerivativeTerms discountCall(String id, String strike, String cap, LocalDate valuation) {
        return terms(id, "Demo Discount-Call " + id, ProductType.DISCOUNT_CALL, strike, cap, null, valuation);
    }

    public static DerivativeTerms classicCall(String id, String strike, LocalDate valuation) {
        return terms(id, "Demo Call " + id, ProductType.CLASSIC_CALL, strike, null, null, valuation);
    }

    private static DerivativeTerms terms(String id, String name, ProductType type, String strike, String cap, String barrier, LocalDate valuation) {
        return new DerivativeTerms(new InstrumentRef("DEMO-" + id, "DEMO" + id, "", name), type, Optional.of(TradingFixtures.UNDERLYING_ID),
                "EUR", "EUR", n(strike), cap == null ? null : n(cap), barrier == null ? null : n(barrier), n("0.1"), valuation,
                valuation == null ? null : valuation.plusDays(7), Money.eur("0.001"), false, false, TradingFixtures.ISSUER, Set.of(),
                TradingFixtures.SOURCE, TradingFixtures.NOW);
    }

    /**
     * Six discount calls with strike 90 and cap 110 that differ in their term only: 46, 109, 200,
     * 382, 564 and 746 days from the fixture clock, one per remaining-term group.
     */
    public static List<ProductCandidate> ladder() {
        return List.of(
                candidate(discountCall("L030", "90", "110", LocalDate.of(2026, 4, 17)), "0.96", "0.98"),
                candidate(discountCall("L090", "90", "110", LocalDate.of(2026, 6, 19)), "0.94", "0.96"),
                candidate(discountCall("L180", "90", "110", LocalDate.of(2026, 9, 18)), "0.91", "0.93"),
                candidate(discountCall("L365", "90", "110", LocalDate.of(2027, 3, 19)), "0.87", "0.89"),
                candidate(discountCall("L540", "90", "110", LocalDate.of(2027, 9, 17)), "0.85", "0.87"),
                candidate(discountCall("L730", "90", "110", LocalDate.of(2028, 3, 17)), "0.82", "0.84"));
    }

    /** A classic call at the money, 200 days; another product kind than the ladder. */
    public static ProductCandidate classicCandidate() {
        return candidate(classicCall("C180", "100", LocalDate.of(2026, 9, 18)), "0.87", "0.89");
    }

    /** A discount call deep in the money (strike 70, cap 90), 200 days; not comparable with the ladder. */
    public static ProductCandidate deepCandidate() {
        return candidate(discountCall("D180", "70", "90", LocalDate.of(2026, 9, 18)), "1.60", "1.62");
    }

    /** A turbo long with strike and barrier at 97.50: the 3 % dip of the standard scenarios ends it. */
    public static ProductCandidate turboCandidate() {
        return candidate(terms("T001", "Demo Turbo Long T001", ProductType.TURBO_LONG, "97.5", null, "97.5", null), "0.25", "0.26");
    }

    /** Target 108 in 21 days, at least 50 EUR net, 2,000 EUR budget, 14 days buffer, discount and classic calls. */
    public static ValuationProfile profile() {
        return new ValuationProfile(n("108"), 21, Money.eur("50"), Money.eur("2000"), null, 14, TradingFixtures.TARIFF_VERSION,
                Set.of(ProductType.DISCOUNT_CALL, ProductType.CLASSIC_CALL));
    }

    /** A path that first falls 12 % within five days and stands 5 % above the start on day 21. */
    public static Scenario dipBelowBarrier() {
        return new Scenario("demo-dip-12pct-recover", "12 % Rückgang, danach Erholung",
                List.of(new Scenario.Point(0, BigDecimal.ZERO), new Scenario.Point(5, n("-12")), new Scenario.Point(21, n("5"))), null, null);
    }

    /** A master data page of the synthetic USD discount call, with labels and cells as a provider page shows them. */
    public static ProductSheet usdDiscountCallSheet() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Typ", "Discount Call");
        fields.put("Basiswert", "Demo Tech Inc.");
        fields.put("Basispreis", "140,00 USD");
        fields.put("Cap", "165,00 USD");
        fields.put("Bezugsverhältnis", "0,1");
        fields.put("Bewertungstag", "19.06.2026");
        fields.put("Fälligkeit", "26.06.2026");
        fields.put("Währung", "EUR");
        fields.put("Mindestbetrag", "0,001 EUR");
        fields.put("Quanto", "Nein");
        fields.put("Emittent", TradingFixtures.ISSUER);
        return new ProductSheet(TradingFixtures.usdDiscountCall().product(), fields, TradingFixtures.SOURCE, "", TradingFixtures.NOW);
    }

    /** A finder row of a classic call the way the warrant finder lists it. */
    public static DerivativeHit warrantHit() {
        Map<String, String> cells = new LinkedHashMap<>();
        cells.put("WKN", "DEMO05");
        cells.put("Typ", "Call");
        cells.put("Basispreis", "25.000,00 EUR");
        cells.put("Bez.Verh.", "100 : 1");
        cells.put("Fälligkeit", "17.12.27");
        cells.put("Geld", "3,20");
        cells.put("Brief", "3,22");
        cells.put("Emittent", TradingFixtures.ISSUER);
        return new DerivativeHit("DEMO05", "", "", "", cells);
    }
}
