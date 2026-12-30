package com.aresstack.aitrader.analysis.known;

import com.aresstack.aitrader.analysis.TestRates;
import com.aresstack.aitrader.analysis.contribution.ContributionMatrix;
import com.aresstack.aitrader.analysis.contribution.IndexContributionCalculator;
import com.aresstack.aitrader.analysis.contribution.IndexSeries;
import com.aresstack.aitrader.analysis.contribution.IndexWeights;
import com.aresstack.aitrader.analysis.contribution.MemberSeries;
import com.aresstack.aitrader.analysis.evaluation.TradeFigures;
import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.analysis.statistics.BetaMeasure;
import com.aresstack.aitrader.analysis.statistics.VolatilityMeasure;
import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.CurrencySplit;
import com.aresstack.aitrader.application.currency.OneCurrency;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.SplitRepair;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.PortfolioSummary;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.currency.CurrencyEffect;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeLedger;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** What the program says about pieces, results, risk and indices. */
final class DepotAnswers {
    static final Map<String, Function<KnownCase, Map<String, ? extends Number>>> ALL = Map.ofEntries(Map.entry("ledger", DepotAnswers::ledger),
            Map.entry("currencyHeld", DepotAnswers::currencyHeld), Map.entry("currencySold", DepotAnswers::currencySold),
            Map.entry("depotValue", DepotAnswers::depotValue), Map.entry("performance", DepotAnswers::performance),
            Map.entry("volatility", DepotAnswers::volatility), Map.entry("volatilityCompared", DepotAnswers::volatilityCompared),
            Map.entry("beta", DepotAnswers::beta), Map.entry("split", DepotAnswers::split),
            Map.entry("contributions", DepotAnswers::contributions), Map.entry("weights", DepotAnswers::weights));

    private DepotAnswers() {
    }

    // ── Pieces and money ────────────────────────────────────────

    private static Map<String, BigDecimal> ledger(KnownCase known) {
        PracticeLedger ledger = PracticeLedger.of(List.of(PracticeBooking.start("start", CostAnswers.NOW, known.number("start"))));
        List<BigDecimal> results = new ArrayList<>();
        for (String[] entry : known.entries("bookings")) {
            boolean buy = entry[0].equals("buy");
            BigDecimal volume = new BigDecimal(entry[1]).multiply(new BigDecimal(entry[2])), fee = new BigDecimal(entry[3]);
            String id = "booking-" + ledger.fees() + "-" + ledger.cash();
            ledger.add(new PracticeBooking(id, buy ? PracticeBooking.Kind.BUY : PracticeBooking.Kind.SELL, CostAnswers.NOW, "DEMO-1", "",
                    new BigDecimal(entry[1]), new BigDecimal(entry[2]), "EUR", null, buy ? volume.add(fee).negate() : volume.subtract(fee), fee, false, false, ""));
            if (!buy) results.add(ledger.resultOf(id));
        }
        PracticeLedger.Holding held = ledger.holdings().get("DEMO-1");
        return Map.of("firstResult", results.get(0), "secondResult", results.get(1), "realised", ledger.realised(), "cash", ledger.cash(),
                "pieces", held.quantity(), "cost", held.cost());
    }

    private static CurrencyRates rates(KnownCase known) {
        Map<LocalDate, Double> dollars = known.entries("dollarsPerEuro").stream()
                .collect(Collectors.toMap(day -> LocalDate.parse(day[0]), day -> Double.valueOf(day[1])));
        return TestRates.stepped(CostAnswers.CLOCK, "USD", dollars);
    }

    private static List<CurrencySplit.Purchase> purchases(KnownCase known) {
        return known.entries("purchases").stream()
                .map(bought -> new CurrencySplit.Purchase(LocalDate.parse(bought[0]), new BigDecimal(bought[1]), new BigDecimal(bought[2]))).toList();
    }

    private static Map<String, BigDecimal> currencyHeld(KnownCase known) {
        List<CurrencySplit.Purchase> purchases = purchases(known);
        BigDecimal cost = purchases.stream().map(CurrencySplit.Purchase::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
        CurrencyEffect effect = new CurrencySplit(rates(known), "EUR")
                .held("USD", purchases, new Money(cost, "EUR"), new Money(known.number("value"), "EUR")).orElseThrow();
        return Map.of("price", effect.price().amount(), "exchange", effect.exchange().amount());
    }

    private static Map<String, BigDecimal> currencySold(KnownCase known) {
        List<CurrencySplit.Sale> sales = known.entries("sales").stream().map(sold -> new CurrencySplit.Sale(LocalDate.parse(sold[0]), new BigDecimal(sold[1]))).toList();
        return Map.of("exchange", new CurrencySplit(rates(known), "EUR").sold("USD", purchases(known), sales).orElseThrow());
    }

    private static Map<String, BigDecimal> depotValue(KnownCase known) {
        CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Testkurs",
                List.of(CostAnswers.NOW.atZone(CostAnswers.ZONE).toLocalDate()), Map.of("USD", new double[] {known.real("dollarsPerEuro")},
                        "GBP", new double[] {known.real("poundsPerEuro")}))), CostAnswers.CLOCK, Runnable::run);
        ValueAccountPositions valuation = new ValueAccountPositions(rates);
        List<PositionValuation> positions = known.entries("positions").stream().map(held -> {
            MarketDataSnapshot quote = new MarketDataSnapshot(CostAnswers.listing(held[0]), "realtime",
                    Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(held[3]), BigDecimal.ONE, CostAnswers.NOW)),
                    null, null, null, null, null, null, null, CostAnswers.NOW);
            return valuation.value(new AccountPosition("DEMO-1", new BigDecimal(held[1]), new BigDecimal(held[2]), null), "EUR", null, null, quote, CostAnswers.NOW);
        }).toList();
        PortfolioSummary sum = valuation.summarize(positions, "EUR");
        return Map.of("euros", positions.get(0).marketValue(), "dollars", positions.get(1).marketValue(), "pence", positions.get(2).marketValue(),
                "cost", sum.costBasis().orElseThrow(), "profit", sum.unrealisedProfit().orElseThrow());
    }

    private static Map<String, BigDecimal> performance(KnownCase known) {
        PerformanceReport report = TradeFigures.of(known.entries("trades"));
        return Map.of("net", report.netProfit().amount(), "hitRate", report.hitRate().orElseThrow(), "profitFactor", report.profitFactor().orElseThrow(),
                "averageWin", report.averageWin().orElseThrow().amount(), "averageLoss", report.averageLoss().orElseThrow().amount(),
                "drawdown", report.maxDrawdown().orElseThrow().amount(), "capital", report.capitalBound().orElseThrow().amount(),
                "costShare", report.costShare().orElseThrow());
    }

    // ── Risk ────────────────────────────────────────────────────

    /** The invented days; the volume counts as the share's, the index has none. */
    private static List<DailyBar> bars(IntFunction<double[]> openHighLowClose) {
        return IntStream.range(0, IndicatorAnswers.DAYS.size()).mapToObj(i -> {
            double[] price = openHighLowClose.apply(i);
            return new DailyBar(LocalDate.parse(IndicatorAnswers.DAYS.get(i)[0]), decimal(price[0]), decimal(price[1]), decimal(price[2]), decimal(price[3]),
                    price.length > 4 ? decimal(price[4]) : null);
        }).toList();
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value);
    }

    private static double[] share(int day) {
        return Arrays.stream(IndicatorAnswers.DAYS.get(day), 1, 6).mapToDouble(Double::parseDouble).toArray();
    }

    private static double[] index(int day) {
        double level = Double.parseDouble(IndicatorAnswers.DAYS.get(day)[6]);
        return new double[] {level, level, level, level};
    }

    private static PriceHistory history(String name, List<DailyBar> bars) {
        return PriceHistory.of(name, name, Situation.Market.US, bars, LocalDate.MAX, List.of());
    }

    private static VolatilityProfile.Span span(VolatilityProfile profile, int sessions) {
        return profile.spans().stream().filter(span -> span.sessions() == sessions).findFirst().orElseThrow();
    }

    private static Map<String, Double> volatility(KnownCase known) {
        VolatilityProfile profile = VolatilityMeasure.of(history("DEMO-1", bars(DepotAnswers::share))).orElseThrow();
        return Map.of("days20", span(profile, 20).recent(), "days60", span(profile, 60).recent(), "days250", span(profile, 250).recent());
    }

    private static Map<String, Double> volatilityCompared(KnownCase known) {
        VolatilityProfile.Span span = span(VolatilityMeasure.of(history("DEMO-1", bars(DepotAnswers::share))).orElseThrow(), known.whole("days"));
        return Map.of("calm", span.calm(), "usual", span.usual(), "wild", span.wild(), "calmerDays", span.rank() * span.compared());
    }

    private static Map<String, Double> beta(KnownCase known) {
        MarketBeta beta = BetaMeasure.of(history("DEMO-1", bars(DepotAnswers::share)), history("Demo-Index", bars(DepotAnswers::index))).orElseThrow();
        return Map.of("beta", beta.beta(), "correlation", beta.correlation());
    }

    /** The days as a source states them that has not worked in the split: old shares before it, at so many times the price. */
    private static Map<String, Double> split(KnownCase known) {
        int first = IndicatorAnswers.DAYS.size() - known.whole("splitBefore"), ratio = known.whole("newShares");
        List<DailyBar> stated = bars(day -> {
            double[] bar = share(day);
            if (day >= first) return bar;
            for (int i = 0; i < 4; i++) bar[i] *= ratio;
            bar[4] /= ratio;
            return bar;
        });
        List<DailyBar> repaired = SplitRepair.of(stated, LocalDate.MAX).bars();
        return Map.of("closeBefore", repaired.get(first - 1).close().doubleValue(),
                "days60", span(VolatilityMeasure.of(history("DEMO-1", repaired)).orElseThrow(), 60).recent());
    }

    // ── Indices ─────────────────────────────────────────────────

    private static Map<String, Double> contributions(KnownCase known) {
        double[] levels = known.reals("index");
        Instant[] times = IntStream.range(0, levels.length).mapToObj(day -> CostAnswers.NOW.plus(Duration.ofDays(day))).toArray(Instant[]::new);
        List<MemberSeries> members = new ArrayList<>();
        Map<String, Double> weights = new LinkedHashMap<>();
        for (String closes : known.text("members").split("\\|")) {
            String id = "member" + (members.size() + 1);
            weights.put(id, known.reals("weights")[members.size()]);
            members.add(new MemberSeries(id, id, Arrays.stream(closes.split(",")).mapToDouble(Double::parseDouble).toArray()));
        }
        ContributionMatrix matrix = IndexContributionCalculator.compute(new IndexSeries(times, levels, Duration.ofDays(1)), members,
                new IndexWeights(weights, -1, IndexWeights.Quality.PUBLISHED, "Test", null));
        Map<String, Double> answers = new HashMap<>();
        for (ContributionMatrix.Row row : matrix.rows()) {
            answers.put(row.member().id(), matrix.cumulative(row, 1, levels.length - 1, ContributionMatrix.Unit.POINTS));
        }
        answers.put("unexplained", IntStream.range(1, levels.length).mapToDouble(matrix::difference).sum());
        return answers;
    }

    private static Map<String, Double> weights(KnownCase known) {
        Map<String, Money> sizes = new LinkedHashMap<>();
        for (String[] size : known.entries("sizes")) sizes.put("member" + (sizes.size() + 1), new Money(new BigDecimal(size[1]), size[0]));
        Map<String, Double> amounts = new LinkedHashMap<>();
        OneCurrency.of(sizes, CostAnswers.rates(known)).amounts().forEach((member, amount) -> amounts.put(member, amount.doubleValue()));
        return IndexWeights.byCapitalisation(amounts, IndexWeights.Quality.ESTIMATED, "Test", null).weights();
    }
}
