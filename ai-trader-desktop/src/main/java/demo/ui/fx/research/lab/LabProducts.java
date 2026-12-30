package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.desk.TypicalCosts;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductSituation.Level;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * What a warrant, a knock-out or a certificate brings at any price of its share on any later day: the calculation behind
 * the windows as a table, and what the orders cost. Whether the user holds it, and how many, a script never learns.
 */
final class LabProducts {
    /** The prices of the share go from a fifth to three times the one now, in steps of a percent. */
    private static final double LOWEST = 0.2, HIGHEST = 3, STEP = 1.01;
    /** So close to the barrier, but not at it. */
    private static final double BESIDE = 1e-4;
    private static final List<Integer> USUAL_DAYS = List.of(0, 7, 30, 91);
    private static final int MOST_DAYS = 60;
    private static final DateTimeFormatter MADE = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm");

    private final ResearchServices services;
    private final LabNames names;
    private final CostPlanning costs;
    private final Clock clock;

    LabProducts(ResearchServices services, LabNames names, CostPlanning costs, Clock clock) {
        this.services = services;
        this.names = names;
        this.costs = costs;
        this.clock = clock;
    }

    /**
     * @param days    calendar days from now, empty for the usual ones; the last day of the product is always among them
     * @param touched whether the barrier was touched before
     */
    PythonFrame product(String name, List<Integer> days, boolean touched) {
        LabNames.Found found = names.find(name);
        ProductSituations situations = services.find(ProductSituations.class)
                .orElseThrow(() -> new PythonData.Missing("Optionsscheine und Zertifikate kann dieses Programm nicht berechnen."));
        // Nobody holds it: without this the user's own purchase would be in the answer.
        ProductSituation now = situations.now(names.instrument(found), null);
        ProductLink link = now.link();
        if (!link.product()) throw new PythonData.Missing(found.described() + " ist kein Optionsschein, kein Knock-out und kein Zertifikat.");
        ProductCurve curve = now.curve().orElseThrow(() -> new PythonData.Missing(ProductText.title(link) + ": " + now.gap()));

        List<Double> prices = prices(now, curve.start());
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("underlying", prices);
        for (int day : days(days, curve)) columns.put(String.valueOf(day), prices.stream().map(price -> rounded(curve.sale(price, day, 0, touched))).toList());
        Map<String, Object> about = about(now, curve, found);
        about.putAll(fees(now, curve, situations));
        return new PythonFrame(columns, about, ProductText.describe(link) + " (" + (found.wkn().isEmpty() ? found.isin() : found.wkn()) + ")"
                + (now.prices().at() == null ? "" : ": Kurs vom " + MADE.format(now.prices().at().atZone(ZoneId.systemDefault()))));
    }

    /** An endless product has no last day; every other one is paid out then, and later there is nothing to ask. */
    private static List<Integer> days(List<Integer> wanted, ProductCurve curve) {
        int last = curve.days().orElse(Integer.MAX_VALUE);
        TreeSet<Integer> days = new TreeSet<>();
        (wanted.isEmpty() ? USUAL_DAYS : wanted).stream().map(day -> Math.clamp(day, 0, last)).forEach(days::add);
        if (days.size() > MOST_DAYS) throw new PythonData.Missing("Höchstens " + MOST_DAYS + " Tage auf einmal, nicht " + days.size() + ".");
        if (curve.days().isPresent()) days.add(last);
        return List.copyOf(days);
    }

    /** Where the line bends there is a price of its own, so that reading between two rows stays right. */
    private static List<Double> prices(ProductSituation now, double start) {
        TreeSet<Double> prices = new TreeSet<>();
        for (double times = LOWEST; times < HIGHEST; times *= STEP) prices.add(rounded(start * times));
        prices.add(rounded(start * HIGHEST));
        Stream<Double> bends = Stream.concat(Stream.of(now.strike(), now.cap()).flatMap(Optional::stream).map(level -> level.price().doubleValue()),
                now.barrier().stream().map(level -> level.price().doubleValue()).flatMap(barrier -> Stream.of(barrier * (1 - BESIDE), barrier, barrier * (1 + BESIDE))));
        Stream.concat(Stream.of(start), bends).filter(price -> price >= start * LOWEST && price <= start * HIGHEST).forEach(prices::add);
        return new ArrayList<>(prices);
    }

    private Map<String, Object> about(ProductSituation now, ProductCurve curve, LabNames.Found found) {
        ProductLink link = now.link();
        Instrument share = link.subject();
        DerivativeTerms terms = curve.terms();
        boolean falling = !link.type().gainsWhenUnderlyingRises();
        BigDecimal factor = terms.certificate().factor();
        String called = names.called(share);
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("name", link.type().label() + " auf " + (share.isIndex() ? "den " : "") + called);
        about.put("isin", found.isin());
        about.put("wkn", found.wkn());
        about.put("kind", link.type().label());
        about.put("rises", !falling);
        about.put("underlying", QuestionSubject.key(share));
        about.put("underlying_name", called);
        about.put("price", rounded(curve.start()));
        about.put("price_currency", share.isIndex() ? "" : now.underlyingCurrency());
        about.put("bid", number(now.prices().bid()));
        about.put("ask", number(now.prices().ask()));
        about.put("currency", now.currency());
        about.put("strike", level(now.strike()));
        about.put("cap", level(now.cap()));
        about.put("barrier", level(now.barrier()));
        about.put("watched", terms.barrier() != null && link.type() != ProductType.EXPRESS_CERTIFICATE && !terms.certificate().barrierAtEnd());
        about.put("factor", factor == null ? null : falling ? factor.negate().doubleValue() : factor.doubleValue());
        about.put("break_even", level(now.breakEven()));
        about.put("last_day", link.lastDay().map(Object::toString).orElse(""));
        about.put("days", curve.days().isPresent() ? curve.days().getAsInt() : null);
        about.put("volatility", curve.volatility().isPresent() ? rounded(curve.volatility().getAsDouble() * 100) : null);
        return about;
    }

    /**
     * What one order costs in euro when it is as large as the user's usually are; without that size nothing is known. The
     * share is there to compare with, for an index a fund on it. Blocks.
     */
    private Map<String, Object> fees(ProductSituation now, ProductCurve curve, ProductSituations situations) {
        Map<String, Object> about = new LinkedHashMap<>();
        for (String none : List.of("stake", "fee_buy", "fee_sell", "fee_share", "fees_assumed")) about.put(none, null);
        Optional<Money> usual = services.find(TraderProfiles.class).map(profiles -> profiles.current().stakePerTrade());
        if (usual.isEmpty()) return about;
        Money stake = usual.get();
        ProductLink link = now.link();
        String issuer = curve.terms().issuer(), group = link.type().tariffGroup();
        String venue = DirectTrading.names(situations.venue(link).orElse(null), issuer);
        BigDecimal price = now.prices().ask() == null ? now.prices().bid() : now.prices().ask();
        TypicalCosts.Fee buy = fee(venue, issuer, group, OrderDraft.Side.BUY, stake, price);
        TypicalCosts.Fee sell = fee(venue, issuer, group, OrderDraft.Side.SELL, stake, price);
        boolean index = link.subject().isIndex();
        TypicalCosts.Fee share = fee(index ? "" : DirectTrading.names(link.listing().orElse(null), ""), "", index ? "ETF" : TypicalCosts.SHARE,
                OrderDraft.Side.BUY, stake, BigDecimal.valueOf(curve.start()));
        about.put("stake", number(stake.amount()));
        about.put("fee_buy", number(buy.amount().amount()));
        about.put("fee_sell", number(sell.amount().amount()));
        about.put("fee_share", number(share.amount().amount()));
        about.put("fees_assumed", buy.assumed() || sell.assumed());
        return about;
    }

    private TypicalCosts.Fee fee(String venue, String issuer, String group, OrderDraft.Side side, Money stake, BigDecimal price) {
        BigDecimal pieces = price == null || price.signum() <= 0 ? BigDecimal.ONE : stake.amount().divide(price, 0, RoundingMode.DOWN).max(BigDecimal.ONE);
        return TypicalCosts.fee(costs, venue, issuer, group, side, pieces, stake, clock.instant());
    }

    private static Double level(Optional<Level> level) {
        return level.map(one -> one.price().doubleValue()).orElse(null);
    }

    private static Double number(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    /** Six digits behind the point: enough for a warrant of a tenth of a cent. */
    private static double rounded(double value) {
        return Double.isFinite(value) ? Math.round(value * 1e6) / 1e6 : value;
    }
}
