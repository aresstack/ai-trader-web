package com.aresstack.aitrader.analysis.known;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.derivative.CarrySupply;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.DividendOutlook;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.pricing.OptionMath;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** What the program says about warrants, certificates and knock-out products. */
final class ProductAnswers {
    static final Map<String, Function<KnownCase, Map<String, ? extends Number>>> ALL = Map.of("option", ProductAnswers::option,
            "barrierPut", ProductAnswers::barrierPut, "barrierCall", ProductAnswers::barrierCall, "product", ProductAnswers::product,
            "payout", ProductAnswers::payout, "factor", ProductAnswers::factor);

    private static final LocalDate TODAY = TradingFixtures.NOW.atZone(TradingFixtures.ZONE).toLocalDate();

    private ProductAnswers() {
    }

    private static Map<String, Double> option(KnownCase known) {
        double spot = known.real("spot"), strike = known.real("strike"), volatility = known.real("volatility");
        double rate = known.real("rate"), yield = known.real("yield"), years = known.real("years");
        return Map.of("call", OptionMath.call(spot, strike, volatility, rate, yield, years), "put", OptionMath.put(spot, strike, volatility, rate, yield, years));
    }

    private static Map<String, Double> barrierPut(KnownCase known) {
        double spot = known.real("spot"), strike = known.real("strike"), barrier = known.real("barrier"), volatility = known.real("volatility");
        double rate = known.real("rate"), yield = known.real("yield"), years = known.real("years");
        return Map.of("alive", OptionMath.downOutPut(spot, strike, barrier, volatility, rate, yield, years),
                "awake", OptionMath.downInPut(spot, strike, barrier, volatility, rate, yield, years));
    }

    private static Map<String, Double> barrierCall(KnownCase known) {
        return Map.of("alive", OptionMath.upOutCall(known.real("spot"), known.real("strike"), known.real("barrier"), known.real("volatility"),
                known.real("rate"), known.real("yield"), known.real("years")));
    }

    private static DerivativeTerms terms(KnownCase known) {
        LocalDate last = known.has("days") ? TODAY.plusDays(known.whole("days")) : null;
        List<LocalDate> observed = known.has("observed")
                ? known.entries("observed").stream().map(day -> TODAY.plusDays(Long.parseLong(day[0]))).toList() : List.of();
        CertificateTerms certificate = new CertificateTerms(known.number("bonus"), known.number("participation"), null, known.number("nominal"),
                known.number("coupon"), known.number("protection"), null, observed.isEmpty() ? null : TODAY, observed, false, known.has("barrierAtEnd"));
        return new DerivativeTerms(TradingFixtures.PRODUCT, ProductType.valueOf(known.text("kind")), Optional.of(TradingFixtures.UNDERLYING_ID),
                known.has("dollarsPerEuro") ? "USD" : "EUR", "EUR", known.number("strike"), known.number("cap"), known.number("barrier"),
                known.number("ratio"), last, last, known.has("minimum") ? new Money(known.number("minimum"), "EUR") : null, false, false,
                TradingFixtures.ISSUER, Set.of(), TradingFixtures.SOURCE, TradingFixtures.NOW, certificate);
    }

    private static Sourced<BigDecimal> sourced(BigDecimal value) {
        return value == null ? null : Sourced.of(value, TradingFixtures.NOW, TradingFixtures.SOURCE, DataQuality.FIXTURE);
    }

    private static DerivativeAnalysis analysis(KnownCase known) {
        DividendOutlook dividends = !known.has("dividend") ? DividendOutlook.nothingDue("Test", DataQuality.FIXTURE, "")
                : new DividendOutlook(List.of(new DividendOutlook.Payment(TODAY.plusDays(known.whole("dividendInDays")), known.number("dividend"), false)),
                        null, "Test", DataQuality.FIXTURE, "");
        return DerivativeModule.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()), CostPlanning.unavailable("test"),
                new CarrySupply().dividends((underlying, currency, after, until, knownAt) -> dividends));
    }

    private static Map<String, Number> product(KnownCase known) {
        DerivativeAnalysis analysis = analysis(known);
        DerivativeTerms terms = terms(known);
        MarketInputs inputs = new MarketInputs(sourced(known.number("spot")), sourced(known.number("volatility")), sourced(known.number("rate")),
                sourced(known.number("dollarsPerEuro")), TradingFixtures.NOW);
        Valuation valuation = analysis.value(terms, inputs,
                known.has("bid") ? TradingFixtures.quote(TradingFixtures.PRODUCT_LISTING, known.text("bid"), known.text("ask")) : null);
        Map<String, Number> answers = new HashMap<>();
        valuation.modelValue().ifPresent(value -> answers.put("value", value));
        valuation.intrinsic().ifPresent(value -> answers.put("intrinsic", value));
        valuation.timeValue().ifPresent(value -> answers.put("timeValue", value));
        valuation.delta().ifPresent(value -> answers.put("delta", value));
        valuation.omega().ifPresent(value -> answers.put("omega", value));
        valuation.impliedVolatility().ifPresent(value -> answers.put("impliedVolatility", value));
        valuation.breakEvenUnderlying().ifPresent(value -> answers.put("breakEven", value));
        valuation.maxPayout().ifPresent(value -> answers.put("maxPayout", value));
        valuation.greeks().ifPresent(greeks -> {
            answers.put("gamma", greeks.gamma());
            answers.put("theta", greeks.theta());
            answers.put("vega", greeks.vega());
        });
        if (known.has("after")) {
            answers.put("later", analysis.curve(terms, known.number("bid"), known.number("ask"), inputs, new ArrayList<>()).orElseThrow()
                    .worth(known.real("spot"), known.whole("after")));
        }
        return answers;
    }

    private static Map<String, BigDecimal> payout(KnownCase known) {
        return Map.of("payout", analysis(known).payoutAtMaturity(terms(known), known.number("price"), known.number("dollarsPerEuro")).orElseThrow().amount());
    }

    private static Map<String, Double> factor(KnownCase known) {
        return Map.of("growth", ProductPricing.factorGrowth(known.real("factor"), known.real("change"), known.real("volatility"), known.real("rate"),
                known.whole("days") / 365.0));
    }
}
