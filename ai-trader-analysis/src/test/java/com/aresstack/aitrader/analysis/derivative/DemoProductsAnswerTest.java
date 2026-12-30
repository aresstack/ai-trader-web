package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Finder row in, answer out: the invented products of every kind go the whole way the program goes with real ones. */
class DemoProductsAnswerTest {
    private final DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()));
    private final DerivativeAnalysis analysis = DerivativeModule.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()),
            new FixtureCosts(TradingFixtures.tariff()));

    @AfterEach void close() {
        broker.shutdown();
    }

    @ParameterizedTest(name = "{0} {1} {2}")
    @CsvSource({"WARRANTS,,CALL,CLASSIC_CALL", "WARRANTS,,PUT,CLASSIC_PUT", "WARRANTS,,DISCOUNT_CALL,DISCOUNT_CALL", "WARRANTS,,DISCOUNT_PUT,DISCOUNT_PUT",
            "CERTIFICATES,HEBEL,BULL,TURBO_LONG", "CERTIFICATES,HEBEL,BEAR,TURBO_SHORT", "CERTIFICATES,DISCOUNT,,DISCOUNT_CERTIFICATE",
            "CERTIFICATES,AKTIENANLEIHEN,,REVERSE_CONVERTIBLE", "CERTIFICATES,OUTPERFORMANCE,,OUTPERFORMANCE_CERTIFICATE", "CERTIFICATES,EXPRESS,,EXPRESS_CERTIFICATE",
            "CERTIFICATES,BONUS,,BONUS_CERTIFICATE", "CERTIFICATES,KAPITALSCHUTZ,,CAPITAL_PROTECTION", "CERTIFICATES,BANDBREITE,,RANGE_CERTIFICATE"})
    void everyRowOfAFinderPageIsAnswered(FinderKind kind, String type, String side, ProductType searched) {
        broker.connect();
        for (String underlying : List.of("DEMOA1", "DMARVX")) {
            Map<String, String> values = new HashMap<>();
            values.put("ID_NOTATION_UNDERLYING", underlying);
            if (side != null) values.put("PRESELECTION", side);
            List<DerivativeHit> hits = broker.derivativeFinderPort().search(new FinderQuery(kind, type, values, 1, "")).hits();
            assertFalse(hits.isEmpty());
            Instrument share = broker.instrumentSearchPort().search(underlying).getFirst();
            MarketInputs inputs = inputs(share, underlying);
            BigDecimal price = inputs.underlyingPrice().value();
            boolean rising = searched.gainsWhenUnderlyingRises();
            Expectation expectation = new Expectation(rising ? View.RISES : View.FALLS, price.multiply(new BigDecimal(rising ? "1.1" : "0.9")), 60,
                    Money.eur("2000"), Money.eur("200"));
            for (DerivativeHit hit : hits) {
                BigDecimal bid = cell(hit, "Geld");
                BigDecimal ask = cell(hit, "Brief");
                DerivativeTerms terms = analysis.terms(kind, hit, searched).orElseThrow(() -> new AssertionError("nicht gelesen: " + hit));
                terms = analysis.complete(terms, bid.add(ask).divide(BigDecimal.TWO, 6, RoundingMode.HALF_UP), inputs);
                List<Finding> findings = new ArrayList<>();
                ProductAnswer answer = analysis.answer(terms, bid, ask, inputs, expectation, findings).orElseThrow(() -> new AssertionError(hit + " " + findings));
                assertTrue(answer.quantity().signum() > 0);
                assertEquals(0, ask.compareTo(answer.ask()));
                // Paid back early, an express certificate earns no further coupon; close to that level a rise may cost a little.
                double delta = answer.greeks().orElseThrow().delta().doubleValue() * (answer.terms().type().gainsWhenUnderlyingRises() ? 1 : -1);
                assertTrue(delta > (searched == ProductType.EXPRESS_CERTIFICATE ? -0.2 : -0.02), hit + " " + answer.greeks());
                answer.barrierDistance().ifPresent(distance -> {
                    if (!hit.cell("Abstand zum K.O.").isEmpty()) assertEquals(cell(hit, "Abstand zum K.O.").doubleValue(), distance.doubleValue() * 100, 0.02, hit.toString());
                });
                // Two volatilities may explain a spread; a plain warrant has only one.
                if (searched == ProductType.CLASSIC_CALL || searched == ProductType.CLASSIC_PUT) {
                    double fitted = answer.impliedVolatility().orElseThrow().doubleValue() * 100;
                    assertEquals(cell(hit, "Impl. Vola").doubleValue(), fitted, 1.5, hit.toString());
                }
            }
        }
    }

    private static BigDecimal cell(DerivativeHit hit, String column) {
        return GermanCells.number(hit.cell(column)).orElseThrow(() -> new AssertionError("ohne " + column + ": " + hit));
    }

    /** The volatility is what the warrants on the same share cost, as the program takes it. */
    private MarketInputs inputs(Instrument share, String underlying) {
        List<Double> implied = broker.derivativeFinderPort().search(new FinderQuery(FinderKind.WARRANTS, "", Map.of("ID_NOTATION_UNDERLYING", underlying,
                "PRESELECTION", "CALL"), 1, "")).hits().stream().map(hit -> cell(hit, "Impl. Vola").doubleValue()).sorted().toList();
        BigDecimal volatility = BigDecimal.valueOf(implied.get(implied.size() / 2) / 100);
        BigDecimal price = broker.marketDataPort().load(broker.listingPort().findListings(share).getFirst()).last().orElseThrow().price();
        boolean dollar = share.currency().equals("USD");
        return new MarketInputs(known(price), known(volatility), known(new BigDecimal(dollar ? "0.04" : "0.02")), known(dollar ? new BigDecimal(TradingFixtures.USD_PER_EUR) : BigDecimal.ONE),
                TradingFixtures.NOW);
    }

    private static Sourced<BigDecimal> known(BigDecimal value) {
        return Sourced.of(value, TradingFixtures.NOW, "Demo", DataQuality.LIVE);
    }

    @Test void theFixturesAreProductsOfTheCatalogueToo() {
        broker.connect();
        for (String wkn : List.of("DEMO01", "DEMO04")) {
            Instrument product = broker.instrumentSearchPort().search(wkn).getFirst();
            DerivativeTerms terms = analysis.terms(broker.tradingData().productSheet(InstrumentRef.of(product)).orElseThrow());
            assertTrue(terms.type() == ProductType.DISCOUNT_CALL || terms.type() == ProductType.TURBO_LONG, product.name());
            assertTrue(analysis.modelGaps(terms).isEmpty(), product.name() + " " + analysis.modelGaps(terms));
        }
    }
}
