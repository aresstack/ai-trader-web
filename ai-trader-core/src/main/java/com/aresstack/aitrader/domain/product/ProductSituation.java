package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.function.DoublePredicate;
import java.util.function.DoubleUnaryOperator;

/**
 * How a product stands at this moment: what it is worth, what a passing day costs, how far strike, barrier and
 * break-even are away, and what becomes of it when its underlying moves. For a holding in its own size, otherwise
 * for one piece bought now. Fees are left out.
 *
 * <p>Days left and distances need no more than the terms and a price of the underlying; everything else comes from
 * the {@link ProductCurve} and is a model value. Whatever cannot be told is empty, and {@link #gap} says why.
 */
public final class ProductSituation {
    /**
     * A price of the underlying that matters.
     *
     * @param move how far the underlying has to move to get there, as a fraction of its price now
     */
    public record Level(BigDecimal price, BigDecimal move) {
    }

    /** What a sale brings after a move of the underlying, one amount for each of the {@link #outlookDays}. */
    public record Outlook(int percent, BigDecimal underlying, List<Money> values) {
    }

    /**
     * What the markets say. Every price may be missing, that is null.
     *
     * @param bid        what a sale of one piece brings
     * @param ask        what one piece costs
     * @param underlying price of the underlying in the currency of the strike
     * @param at         when these prices were made, the oldest one counts
     */
    public record Prices(BigDecimal bid, BigDecimal ask, BigDecimal underlying, Instant at) {
        public static final Prices NONE = new Prices(null, null, null, null);
    }

    private static final List<Integer> MOVES = List.of(-10, -5, 0, 5, 10);
    private static final int SOON = 14;
    /** A passing day's cost is averaged over a week, so a weekend does not matter. */
    private static final int DECAY_DAYS = 7;
    private static final double LOWEST = 0.2;
    private static final double HIGHEST = 3;
    private static final int SEARCH_STEPS = 480;

    private final ProductLink link;
    private final Holding holding;
    private final Prices prices;
    private final ProductCurve curve;
    private final String gap;
    private final boolean loading;
    private final LocalDate today;

    /**
     * @param holding null when nobody holds it: the situation is that of a purchase now
     * @param curve   null when the product cannot be valued
     * @param gap     why it cannot be valued, for the user; empty when it can
     */
    public ProductSituation(ProductLink link, Holding holding, Prices prices, ProductCurve curve, String gap, LocalDate today) {
        this(link, holding, prices, curve, gap, false, today);
    }

    private ProductSituation(ProductLink link, Holding holding, Prices prices, ProductCurve curve, String gap, boolean loading, LocalDate today) {
        this.link = Objects.requireNonNull(link, "link");
        this.holding = holding;
        this.prices = Objects.requireNonNull(prices, "prices");
        this.curve = curve;
        this.gap = gap == null ? "" : gap;
        this.loading = loading;
        this.today = Objects.requireNonNull(today, "today");
    }

    /** What can be told while the prices are still on their way: the terms and the days left. */
    public static ProductSituation loading(ProductLink link, Holding holding, LocalDate today) {
        return new ProductSituation(link, holding, Prices.NONE, null, "Die Kurse werden geladen.", true, today);
    }

    /** The same product for another holding of it; {@code null} for one piece bought now. */
    public ProductSituation of(Holding other) {
        return new ProductSituation(link, other, prices, curve, gap, loading, today);
    }

    public ProductLink link() {
        return link;
    }

    public Optional<Holding> holding() {
        return Optional.ofNullable(holding);
    }

    public LocalDate today() {
        return today;
    }

    /** Why the product cannot be valued; empty when it can. */
    public String gap() {
        return gap;
    }

    /** Whether the prices are still on their way, so that the rest is told in a moment. */
    public boolean isLoading() {
        return loading;
    }

    /** What everything here is worked out with, for a calculation of one's own; empty when it cannot be valued. */
    public Optional<ProductCurve> curve() {
        return Optional.ofNullable(curve);
    }

    // ── Now ─────────────────────────────────────────────────────

    /** The prices everything is worked out with; each may be missing. */
    public Prices prices() {
        return prices;
    }

    /** What one piece brings now; empty while nobody buys it, whatever it costs. */
    public Optional<BigDecimal> price() {
        return Optional.ofNullable(prices.bid());
    }

    /** What the holding, or one piece, brings now. */
    public Optional<Money> value() {
        return price().map(price -> money(price.multiply(quantity())));
    }

    /** Gain or loss since the purchase; empty without a holding whose cost is known. */
    public Optional<Money> profit() {
        return holding().flatMap(Holding::cost).flatMap(cost -> price().map(price -> money(price.subtract(cost).multiply(quantity()))));
    }

    /** The same as a fraction of the purchase price. */
    public Optional<BigDecimal> profitShare() {
        return holding().flatMap(Holding::cost).flatMap(cost -> price().map(price -> fraction(price.doubleValue() / cost.doubleValue() - 1)));
    }

    /** What a day costs while the underlying does not move; negative when time works for the holder. */
    public Optional<Money> lossPerDay() {
        return decay().map(loss -> money(BigDecimal.valueOf(loss).multiply(quantity())));
    }

    /** The same as a fraction of the value. */
    public Optional<BigDecimal> lossPerDayShare() {
        return decay().filter(loss -> curve.price() > 0).map(loss -> fraction(loss / curve.price()));
    }

    /** How many percent the product moves while the underlying moves by one; negative when it moves against it. */
    public Optional<BigDecimal> leverage() {
        if (curve == null || knockedOut() || curve.price() <= 0) return Optional.empty();
        double change = curve.worth(curve.start() * 1.005, 0) - curve.worth(curve.start() * 0.995, 0);
        return Optional.of(BigDecimal.valueOf(change / curve.price() * 100).setScale(1, RoundingMode.HALF_UP));
    }

    private Optional<Double> decay() {
        if (curve == null || knockedOut()) return Optional.empty();
        int days = Math.min(DECAY_DAYS, curve.days().orElse(DECAY_DAYS));
        return days < 1 ? Optional.empty() : Optional.of((curve.worth(curve.start(), 0) - curve.worth(curve.start(), days)) / days);
    }

    /** The yearly fluctuation the price contains, as a fraction; empty while it cannot be calculated and for a product without. */
    public OptionalDouble expectedVolatility() {
        return curve == null ? OptionalDouble.empty() : curve.volatility();
    }

    /** Whether that fluctuation was worked out from the price of the product, so that everything the markets expect is in it. */
    public boolean volatilityFromPrice() {
        return curve != null && curve.volatilityFitted();
    }

    public Optional<LocalDate> lastDay() {
        return link.lastDay();
    }

    public OptionalLong daysLeft() {
        return link.daysLeft(today);
    }

    // ── Prices of the underlying that matter ────────────────────

    /** Price of the underlying now, in the currency of the strike. */
    public Optional<BigDecimal> underlying() {
        return Optional.ofNullable(prices.underlying());
    }

    public Optional<Level> strike() {
        return term(DerivativeTerms::strike);
    }

    /** Price from which the payout no longer grows. */
    public Optional<Level> cap() {
        return term(DerivativeTerms::cap);
    }

    /** Price at which a knock-out ends, or at which a certificate loses its bonus or its protection. */
    public Optional<Level> barrier() {
        return term(DerivativeTerms::barrier);
    }

    /**
     * Price from which the purchase pays: on the last day, or now for a product without end. Empty when no price
     * does, or when every price does.
     */
    public Optional<Level> breakEven() {
        Optional<BigDecimal> cost = holding().flatMap(Holding::cost).or(() -> Optional.ofNullable(prices.ask()));
        return curve == null ? Optional.empty() : cost.flatMap(paid -> reaching(paid.doubleValue(), curve.days().orElse(0))).map(this::level);
    }

    /** The most one piece can pay on the last day; empty without a limit or a last day. */
    public Optional<BigDecimal> most() {
        if (curve == null || curve.days().isEmpty()) return Optional.empty();
        int last = curve.days().getAsInt();
        double best = 0;
        double before = 0;
        for (int step = 0; step <= SEARCH_STEPS; step++) {
            before = best;
            best = Math.max(best, sale(level(step), last));
        }
        // Still growing at the far end: there is no limit.
        return best > before + 1e-9 ? Optional.empty() : Optional.of(BigDecimal.valueOf(best).setScale(4, RoundingMode.HALF_UP));
    }

    /** Whether the underlying has reached the barrier that ends the product; not as long as its price is missing. */
    public boolean knockedOut() {
        if (!link.type().hasBarrier()) return false;
        Optional<BigDecimal> way = barrier().map(Level::move);
        return way.isPresent() && (link.type().gainsWhenUnderlyingRises() ? way.get().signum() >= 0 : way.get().signum() <= 0);
    }

    private Optional<Level> term(java.util.function.Function<DerivativeTerms, BigDecimal> term) {
        return link.terms().map(term).filter(price -> price.signum() > 0).map(this::level);
    }

    /** A level without a price of the underlying to compare it with has no distance. */
    private Level level(BigDecimal price) {
        double now = prices.underlying() == null ? 0 : prices.underlying().doubleValue();
        return new Level(price, now <= 0 ? null : fraction(price.doubleValue() / now - 1));
    }

    // ── What if ─────────────────────────────────────────────────

    /** The days the outlook tells of: today, in two weeks and the last one, as far as they differ. */
    public List<LocalDate> outlookDays() {
        List<LocalDate> days = new ArrayList<>(List.of(today));
        int last = curve == null ? 0 : curve.days().orElse(Integer.MAX_VALUE);
        if (last > SOON) days.add(today.plusDays(SOON));
        if (last > 0 && last < Integer.MAX_VALUE) days.add(today.plusDays(last));
        return List.copyOf(days);
    }

    /** What a sale brings after the underlying moved by 10 or 5 percent down or up, or not at all; empty when it cannot be valued. */
    public List<Outlook> outlook() {
        if (curve == null) return List.of();
        List<Outlook> rows = new ArrayList<>();
        for (int percent : MOVES) {
            // Without a move it is worth what it is worth, to the last digit.
            BigDecimal moved = percent == 0 ? BigDecimal.valueOf(curve.start()) : rounded(curve.start() * (1 + percent / 100.0));
            rows.add(new Outlook(percent, moved, outlookDays().stream().map(day -> valueAt(moved, day).orElseThrow()).toList()));
        }
        return List.copyOf(rows);
    }

    /** What the holding, or one piece, brings on a day when the underlying stands at a price. */
    public Optional<Money> valueAt(BigDecimal underlying, LocalDate day) {
        return valueAt(underlying, day, 0);
    }

    /**
     * The same once the markets expect another fluctuation than now.
     *
     * @param volatilityShift how much the yearly fluctuation changes, as a fraction: -0.05 for five points less
     */
    public Optional<Money> valueAt(BigDecimal underlying, LocalDate day, double volatilityShift) {
        return priceAt(underlying, day, volatilityShift).map(price -> money(price.multiply(quantity())));
    }

    /** What one piece brings on a day when the underlying stands at a price. */
    public Optional<BigDecimal> priceAt(BigDecimal underlying, LocalDate day) {
        return priceAt(underlying, day, 0);
    }

    private Optional<BigDecimal> priceAt(BigDecimal underlying, LocalDate day, double volatilityShift) {
        if (curve == null || underlying == null || underlying.signum() <= 0) return Optional.empty();
        return Optional.of(BigDecimal.valueOf(sale(underlying.doubleValue(), offset(day), volatilityShift)).setScale(4, RoundingMode.HALF_UP));
    }

    /** Where the underlying has to stand on a day for one piece to bring a price; empty when that happens at no price, or at any. */
    public Optional<BigDecimal> underlyingAt(BigDecimal price, LocalDate day) {
        return underlyingAt(price, day, 0);
    }

    /** The same once the markets expect another fluctuation than now, see {@link #valueAt(BigDecimal, LocalDate, double)}. */
    public Optional<BigDecimal> underlyingAt(BigDecimal price, LocalDate day, double volatilityShift) {
        if (curve == null || price == null || price.signum() <= 0) return Optional.empty();
        int then = offset(day);
        return reaching(price.doubleValue(), level -> sale(level, then, volatilityShift));
    }

    /**
     * What one piece costs on a day when the underlying stands at a price: more than a sale brings, by the difference
     * between ask and bid. Empty when there is nothing left to buy.
     */
    public Optional<BigDecimal> costAt(BigDecimal underlying, LocalDate day) {
        if (curve == null || underlying == null || underlying.signum() <= 0) return Optional.empty();
        double cost = cost(underlying.doubleValue(), offset(day));
        return cost <= 0 ? Optional.empty() : Optional.of(BigDecimal.valueOf(cost).setScale(4, RoundingMode.HALF_UP));
    }

    /** Where the underlying has to stand on a day for one piece to cost a price; empty when that happens at no price, or at any. */
    public Optional<BigDecimal> underlyingForCost(BigDecimal price, LocalDate day) {
        int then = offset(day);
        return curve == null || price == null || price.signum() <= 0 ? Optional.empty() : reaching(price.doubleValue(), level -> cost(level, then));
    }

    private int offset(LocalDate day) {
        return (int) Math.max(0, ChronoUnit.DAYS.between(today, day));
    }

    private double sale(double underlying, int day) {
        return sale(underlying, day, 0);
    }

    private double sale(double underlying, int day, double volatilityShift) {
        return curve.sale(underlying, day, volatilityShift, touched(underlying));
    }

    /** Zero once the product is paid out or knocked out. */
    private double cost(double underlying, int day) {
        boolean gone = curve.settled(day) || curve.terms().type().hasBarrier() && touched(underlying);
        return gone ? 0 : sale(underlying, day) + curve.spread();
    }

    /** Whether going straight there touches a barrier that counts on the way and not only on the last day. */
    private boolean touched(double underlying) {
        DerivativeTerms terms = curve.terms();
        return terms.barrier() != null && terms.type() != ProductType.EXPRESS_CERTIFICATE && !terms.certificate().barrierAtEnd()
                && (curve.beyondBarrier(underlying) || curve.beyondBarrier(curve.start()));
    }

    /** The first price of the underlying, seen from the losing side, at which one piece brings enough on a day. */
    private Optional<BigDecimal> reaching(double price, int day) {
        return reaching(price, level -> sale(level, day));
    }

    private Optional<BigDecimal> reaching(double price, DoubleUnaryOperator piece) {
        // A cent's fraction lost in the model must not hide the level.
        DoublePredicate enough = level -> piece.applyAsDouble(level) >= price - 1e-9;
        double before = level(0);
        if (enough.test(before)) return Optional.empty();
        for (int step = 1; step <= SEARCH_STEPS; step++) {
            double level = level(step);
            if (enough.test(level)) {
                double fails = before;
                double holds = level;
                for (int round = 0; round < 40; round++) {
                    double middle = (fails + holds) / 2;
                    if (enough.test(middle)) holds = middle;
                    else fails = middle;
                }
                return Optional.of(rounded(holds));
            }
            before = level;
        }
        return Optional.empty();
    }

    /** Prices of the underlying from the losing side to the winning one. */
    private double level(int step) {
        boolean rising = curve.terms().type().gainsWhenUnderlyingRises();
        double from = rising ? LOWEST : HIGHEST;
        double to = rising ? HIGHEST : LOWEST;
        return curve.start() * from * Math.pow(to / from, step / (double) SEARCH_STEPS);
    }

    // ── Amounts ─────────────────────────────────────────────────

    /** The currency the product trades in. */
    public String currency() {
        return link.terms().map(DerivativeTerms::settlementCurrency).filter(code -> !code.isBlank()).orElse("EUR");
    }

    /** The currency strike and barrier are stated in; points for an index. */
    public String underlyingCurrency() {
        if (link.subject().isIndex()) return "PKT";
        return link.terms().map(DerivativeTerms::underlyingCurrency).filter(code -> !code.isBlank())
                .or(() -> link.listing().map(listing -> listing.currency())).orElse("");
    }

    private BigDecimal quantity() {
        return holding == null ? BigDecimal.ONE : holding.quantity();
    }

    private Money money(BigDecimal amount) {
        return new Money(amount.setScale(holding == null ? 4 : 2, RoundingMode.HALF_UP), currency());
    }

    private static BigDecimal fraction(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }

    private static BigDecimal rounded(double price) {
        return BigDecimal.valueOf(price).setScale(price < 0.01 ? 8 : price < 10 ? 4 : 2, RoundingMode.HALF_UP);
    }
}
