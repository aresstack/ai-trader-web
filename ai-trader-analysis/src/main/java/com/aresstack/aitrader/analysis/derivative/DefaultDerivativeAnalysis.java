package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.derivative.CarrySupply;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The derivative use cases: read terms, pay out, value, run scenarios and compare maturities. */
final class DefaultDerivativeAnalysis implements DerivativeAnalysis {
    private final TradingEnvironment environment;
    private final Valuer valuer;
    private final ScenarioEngine engine;
    private final ProductComparer comparer;

    DefaultDerivativeAnalysis(TradingEnvironment environment, CostPlanning costs, CarrySupply carry) {
        this.environment = environment;
        this.valuer = new Valuer(environment.clock().getZone(), carry);
        this.engine = new ScenarioEngine(valuer, costs);
        this.comparer = new ProductComparer(valuer, engine, environment.clock().getZone());
    }

    @Override public String modelVersion() {
        return PricingModel.VERSION;
    }

    @Override public DerivativeTerms terms(ProductSheet sheet) {
        return TermsReader.read(sheet);
    }

    @Override public Optional<DerivativeTerms> terms(FinderKind kind, DerivativeHit hit) {
        return TermsReader.read(kind, hit, environment.clock().instant());
    }

    @Override public List<Finding> modelGaps(DerivativeTerms terms) {
        return PricingModel.gaps(terms).stream().filter(Finding::blocks).toList();
    }

    @Override public Optional<Money> payoutAtMaturity(DerivativeTerms terms, BigDecimal underlyingAtMaturity, BigDecimal fxRate) {
        if (Finding.anyBlocks(PricingModel.gaps(terms)) || terms.settlementCurrency().isBlank()) return Optional.empty();
        return PricingModel.payout(terms, underlyingAtMaturity, fxRate).map(amount -> new Money(amount, terms.settlementCurrency()));
    }

    @Override public Valuation value(DerivativeTerms terms, MarketInputs inputs, QuoteSnapshot observed) {
        return valuer.value(terms, inputs, observed);
    }

    @Override public List<Scenario> standardScenarios(ValuationProfile profile, MarketInputs inputs) {
        return ScenarioEngine.standard(profile, inputs);
    }

    @Override public ScenarioResult run(ProductCandidate candidate, MarketInputs inputs, Scenario scenario, BigDecimal quantity) {
        List<Finding> findings = new ArrayList<>();
        return engine.piecePath(candidate, inputs, scenario, findings)
                .map(path -> engine.settle(candidate, inputs, path, quantity))
                .orElseGet(() -> new ScenarioResult(scenario, quantity, null, null, null, null, null, null, false, ScenarioEngine.distinct(findings)));
    }

    @Override public ProductComparison compare(ValuationProfile profile, List<ProductCandidate> candidates, MarketInputs inputs) {
        return comparer.compare(profile, candidates == null ? List.of() : candidates, inputs);
    }
}
