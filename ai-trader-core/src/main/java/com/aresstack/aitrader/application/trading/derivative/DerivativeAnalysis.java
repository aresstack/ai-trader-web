package com.aresstack.aitrader.application.trading.derivative;

import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.derivative.ProductComparison;
import com.aresstack.aitrader.domain.trading.derivative.Scenario;
import com.aresstack.aitrader.domain.trading.derivative.ScenarioResult;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Master data, valuation, payout, stress and maturity comparison of derivatives. Every figure is
 * a model value or a conditional calculation; none is a broker price or a probability.
 */
public interface DerivativeAnalysis {
    /** Version of the valuation models; stored with comparisons, runs and exports. */
    String modelVersion();

    /** Terms read from a provider's master data page; unreadable terms stay empty, unconfirmed ones are marked. */
    DerivativeTerms terms(ProductSheet sheet);

    /** Terms as far as a finder row states them; empty when the row does not identify a product kind. */
    Optional<DerivativeTerms> terms(FinderKind kind, DerivativeHit hit);

    /** Why no verified model can value these terms; empty when one can. */
    List<Finding> modelGaps(DerivativeTerms terms);

    /**
     * Payout per piece at the valuation date for an underlying price, in the settlement currency.
     * Empty when the terms or a needed exchange rate are missing or no verified model applies.
     *
     * @param fxRate units of the underlying currency per unit of the settlement currency; {@code null} when not needed
     */
    Optional<Money> payoutAtMaturity(DerivativeTerms terms, BigDecimal underlyingAtMaturity, BigDecimal fxRate);

    /** Model figures next to the observed quote. */
    Valuation value(DerivativeTerms terms, MarketInputs inputs, QuoteSnapshot observed);

    /** The standard scenarios of a profile: base path to the target and the delayed dip variant, shocks apart and combined. */
    List<Scenario> standardScenarios(ValuationProfile profile, MarketInputs inputs);

    /** One scenario for a position of {@code quantity} pieces bought at the candidate's ask. */
    ScenarioResult run(ProductCandidate candidate, MarketInputs inputs, Scenario scenario, BigDecimal quantity);

    /** Measure frozen candidates against a profile; "no match" is a valid result. */
    ProductComparison compare(ValuationProfile profile, List<ProductCandidate> candidates, MarketInputs inputs);

    static DerivativeAnalysis unavailable(String reason) {
        return new DerivativeAnalysis() {
            @Override public String modelVersion() { return ""; }
            @Override public DerivativeTerms terms(ProductSheet sheet) {
                return new DerivativeTerms(sheet.product(), null, null, null, null, null, null, null, null, null, null, null,
                        false, false, null, null, sheet.source(), sheet.collectedAt());
            }
            @Override public Optional<DerivativeTerms> terms(FinderKind kind, DerivativeHit hit) { return Optional.empty(); }
            @Override public List<Finding> modelGaps(DerivativeTerms terms) {
                return List.of(Finding.blocking(Finding.Codes.NO_VERIFIED_MODEL, reason));
            }
            @Override public Optional<Money> payoutAtMaturity(DerivativeTerms terms, BigDecimal underlyingAtMaturity, BigDecimal fxRate) {
                return Optional.empty();
            }
            @Override public Valuation value(DerivativeTerms terms, MarketInputs inputs, QuoteSnapshot observed) { return Valuation.none(reason); }
            @Override public List<Scenario> standardScenarios(ValuationProfile profile, MarketInputs inputs) { return List.of(); }
            @Override public ScenarioResult run(ProductCandidate candidate, MarketInputs inputs, Scenario scenario, BigDecimal quantity) {
                return new ScenarioResult(scenario, quantity, null, null, null, null, null, null, false,
                        List.of(Finding.blocking(Finding.Codes.NO_VERIFIED_MODEL, reason)));
            }
            @Override public ProductComparison compare(ValuationProfile profile, List<ProductCandidate> candidates, MarketInputs inputs) {
                return new ProductComparison(profile, inputs, inputs.at(), null, null,
                        List.of(Finding.blocking(Finding.Codes.NOT_AVAILABLE, reason)), "");
            }
        };
    }
}
