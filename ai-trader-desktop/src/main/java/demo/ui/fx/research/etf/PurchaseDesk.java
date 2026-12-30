package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.EtfOrderCostPreview;
import com.aresstack.aitrader.analysis.research.etf.EtfTradeCosts;
import com.aresstack.aitrader.analysis.research.etf.EtfVariants.Plan;
import com.aresstack.aitrader.analysis.research.etf.EtfVariants.Variant;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * What a purchase of a fund costs at each venue: the quotes, priced with the tariff or, where none is known, with the broker's
 * non-binding cost preview, asked venue by venue. An answer counts as long as the number of pieces stays the same and the price
 * hardly moves, so that the quotes can be read again and again without asking for costs each time. Places no order.
 */
final class PurchaseDesk {
    /** A venue that gave no answer is asked again after this time. */
    private static final Duration AGAIN = Duration.ofMinutes(5);
    /** With the costs known a piece less may fit the amount, whose costs are then asked once more. */
    private static final int ROUNDS = 2;

    private record Asked(BigDecimal quantity, BigDecimal ask, EtfOrderCostPreview.Answer answer) {
        boolean fits(EtfCostComparison order, Instant now) {
            // One percent more or less in the price moves the costs of an order by cents.
            boolean alike = order.ask().subtract(ask).abs().movePointRight(2).compareTo(ask) <= 0;
            return alike && order.quantity().compareTo(quantity) == 0 && (answer.available() || answer.at().plus(AGAIN).isAfter(now));
        }
    }

    private final EtfWorkbench bench;
    /** The last answer for each venue of any fund. */
    private final Map<String, Asked> asked = new ConcurrentHashMap<>();

    PurchaseDesk(EtfWorkbench bench) {
        this.bench = bench;
    }

    /**
     * Reads the quotes of all venues; blocking.
     *
     * @param told   gets all venues, again whenever more is known about them
     * @param wanted false as soon as nobody waits for it any more
     */
    void read(EtfProduct product, Plan plan, Consumer<List<Variant>> told, BooleanSupplier wanted) {
        price(product, bench.variants().load(product, plan), plan, told, wanted);
    }

    /** The same with quotes that are there already, e.g. for another amount. */
    void price(EtfProduct product, List<Variant> quotes, Plan plan, Consumer<List<Variant>> told, BooleanSupplier wanted) {
        List<Variant> rows = priced(product, quotes, plan);
        told.accept(rows);
        for (int at = 0; at < rows.size(); at++) {
            for (int round = 0; round < ROUNDS && wanted.getAsBoolean() && unknown(rows.get(at)); round++) {
                Variant row = rows.get(at);
                EtfCostComparison order = row.costs().orElseThrow();
                asked.put(row.listing().id().value(), new Asked(order.quantity(), order.ask(), bench.preview().purchase(row.listing(), order.quantity(), order.ask())));
                rows = priced(product, quotes, plan);
                told.accept(rows);
            }
        }
    }

    /** Priced with what the broker has said so far. */
    private List<Variant> priced(EtfProduct product, List<Variant> quotes, Plan plan) {
        List<Variant> rows = bench.variants().reprice(product, quotes, plan);
        Map<String, EtfOrderCostPreview.Answer> answers = new HashMap<>();
        for (Variant row : rows) {
            String id = row.listing().id().value();
            Asked before = asked.get(id);
            if (before != null && before.answer().available()) answers.put(id, before.answer());
        }
        return answers.isEmpty() ? rows : bench.variants().reprice(product, quotes, plan, answers);
    }

    /** Whether neither the tariff nor the broker has said yet what this order costs. */
    private boolean unknown(Variant row) {
        EtfCostComparison order = row.costs().orElse(null);
        if (order == null || order.quantity().signum() <= 0) return false;
        boolean tariff = order.purchaseFee().status() != FeeStatus.UNKNOWN && !previewed(order);
        Asked before = asked.get(row.listing().id().value());
        return !tariff && (before == null || !before.fits(order, bench.clock().instant()));
    }

    /** Whether the costs come from the broker's preview. */
    static boolean previewed(EtfCostComparison order) {
        return order.purchaseFee().ruleId().equals(EtfTradeCosts.BROKER_PREVIEW);
    }

    /** Why the broker has named no costs at a venue; empty while it has not been asked, or has named them. */
    String reason(Variant row) {
        Asked before = asked.get(row.listing().id().value());
        return before == null ? "" : before.answer().note();
    }

    /** The venue where the price has to rise the least until the purchase has paid off; null when that cannot be told. */
    static Variant best(List<Variant> rows) {
        Variant best = null;
        for (Variant row : rows) {
            BigDecimal rise = rise(row);
            if (rise != null && (best == null || rise.compareTo(rise(best)) < 0)) best = row;
        }
        return best;
    }

    private static BigDecimal rise(Variant row) {
        return row.costs().flatMap(costs -> costs.breakEven().moveFromBid()).orElse(null);
    }
}
