package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.cost.SaleLeg;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A small stand-in for the cost planning, so the views can be tested on their own: one tariff,
 * FIFO cost, fee per sale, remainder and break-even. It follows the contract's rules (unknown
 * stays unknown, nothing is topped up) but is no reference for the arithmetic; that is the cost
 * package's own test suite.
 */
final class FixtureCostPlanning implements CostPlanning {
    private final FeeTariff tariff;
    int planned;

    FixtureCostPlanning(FeeTariff tariff) {
        this.tariff = tariff;
    }

    @Override public FeeTariff tariff() {
        return tariff;
    }

    @Override public FeeQuote fee(FeeRequest request) {
        if (!tariff.verified()) return FeeQuote.unknown(tariff.version(), "Die Preisliste ist nicht bestätigt.");
        FeeRule fallback = null;
        for (FeeRule rule : tariff.rules()) {
            if (rule.side() != request.side() || !rule.validOn(request.at().atZone(tariff.zone()).toLocalDate())) continue;
            if (rule.minVolume() == null) fallback = fallback == null ? rule : fallback;
            else if (rule.volumeMatches(request.volume().amount())) return quote(rule, request);
        }
        return fallback == null ? FeeQuote.unknown(tariff.version(), "Keine Regel der Preisliste passt.") : quote(fallback, request);
    }

    private FeeQuote quote(FeeRule rule, FeeRequest request) {
        return new FeeQuote(com.aresstack.aitrader.domain.trading.cost.FeeStatus.ESTIMATED,
                Optional.of(new Money(rule.feeSchedule().feeFor(request.volume().amount()), rule.currency())),
                Optional.of(Money.zero(rule.currency())), tariff.version(), rule.id(), List.of());
    }

    private BigDecimal threshold() {
        return tariff.rules().stream().filter(rule -> rule.minVolume() != null).map(FeeRule::minVolume).findFirst().orElse(null);
    }

    @Override public SalePlan planExit(SalePlanRequest request) {
        planned++;
        String currency = request.listing().currency();
        FifoLots lots = new FifoLots();
        request.lots().forEach(lot -> lots.buy(lot.reference(), lot.time(), lot.quantity(), lot.cost()));
        List<SaleLeg> legs = new ArrayList<>();
        for (SalePlanRequest.Leg leg : request.executed()) legs.add(leg(request, lots, leg.quantity(), leg.price(), SaleLeg.State.EXECUTED));
        for (SalePlanRequest.Leg leg : request.planned()) legs.add(leg(request, lots, leg.quantity(), leg.price(), SaleLeg.State.PLANNED));
        BigDecimal remaining = lots.openQuantity();
        Optional<Money> atBid = request.bid().fresh().map(bid -> new Money(bid.multiply(remaining), currency));
        Optional<Money> atStress = Optional.empty();
        BigDecimal missing = BigDecimal.ZERO;
        if (request.stressPrice() != null && remaining.signum() > 0) {
            atStress = Optional.of(new Money(request.stressPrice().multiply(remaining), currency));
            if (request.personalThreshold() != null) {
                BigDecimal need = request.personalOperator().minimumQuantity(request.personalThreshold(), request.stressPrice());
                for (SalePlanRequest.Leg leg : request.planned()) {
                    need = need.add(request.personalOperator().minimumQuantity(request.personalThreshold(), leg.price()));
                }
                BigDecimal available = remaining.add(request.planned().stream().map(SalePlanRequest.Leg::quantity).reduce(BigDecimal.ZERO, BigDecimal::add));
                missing = need.subtract(available).max(BigDecimal.ZERO);
            }
            legs.add(leg(request, lots, remaining, request.stressPrice(), SaleLeg.State.STRESS));
        }
        Money realised = Money.zero(currency);
        Money gross = Money.zero(currency);
        Optional<Money> net = Optional.of(Money.zero(currency));
        for (SaleLeg leg : legs) {
            realised = realised.plus(leg.realisedGross());
            gross = gross.plus(leg.grossResult());
            net = net.isPresent() && leg.netResult().isPresent() ? Optional.of(net.get().plus(leg.netResult().get())) : Optional.empty();
        }
        Optional<Money> gap = Optional.empty();
        if (request.netTarget() != null && net.isPresent() && net.get().compareTo(request.netTarget()) < 0) {
            gap = Optional.of(request.netTarget().minus(net.get()));
        }
        List<Finding> findings = missing.signum() > 0
                ? List.of(Finding.warning(Finding.Codes.SPLIT_IMPOSSIBLE, "Für zwei Verkäufe über der Schwelle fehlen " + missing.toPlainString() + " Stück."))
                : List.of();
        return new SalePlan(legs, request.stressPrice() == null ? remaining : remaining, atBid, atStress, realised, gross, net, gap, missing,
                List.of(), findings, tariff.version());
    }

    private SaleLeg leg(SalePlanRequest request, FifoLots lots, BigDecimal quantity, BigDecimal price, SaleLeg.State state) {
        String currency = request.listing().currency();
        Money volume = new Money(quantity.multiply(price), currency);
        FeeQuote fee = fee(new FeeRequest("demo-broker", "", request.venue(), request.issuer(), request.productGroup(), OrderDraft.Side.SELL,
                OrderDraft.Type.LIMIT, quantity, volume, request.at(), 1));
        BigDecimal threshold = threshold();
        Money basis = new Money(state == SaleLeg.State.STRESS ? lots.openCost() : lots.sell("sale", quantity).costBasis(), currency);
        Money gross = volume.minus(basis);
        List<Finding> findings = fee.notes();
        return new SaleLeg(state, quantity, price, volume,
                threshold == null ? Optional.empty() : Optional.of(new Money(volume.amount().subtract(threshold), currency)),
                threshold == null ? Optional.empty() : Optional.of(volume.amount().compareTo(threshold) >= 0),
                request.personalThreshold() == null ? Optional.empty()
                        : Optional.of(request.personalOperator().satisfied(volume.amount(), request.personalThreshold())),
                fee, basis, gross, fee.total().map(gross::minus), findings);
    }

    @Override public BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost) {
        PriceGrid grid = request.grid();
        Optional<BigDecimal> price = grid.atLeast(new BigDecimal("0.0001"));
        for (int i = 0; i < 200_000 && price.isPresent(); i++) {
            Money volume = new Money(price.get().multiply(quantity), openCost.currency());
            FeeQuote fee = fee(new FeeRequest("demo-broker", "", request.venue(), request.issuer(), request.productGroup(), OrderDraft.Side.SELL,
                    OrderDraft.Type.LIMIT, quantity, volume, request.at(), 1));
            if (fee.total().isEmpty()) return new BreakEven(Optional.empty(), Optional.empty(), Optional.empty(), fee, true, fee.notes());
            Money result = volume.minus(fee.total().get()).minus(openCost);
            if (result.signum() >= 0) return new BreakEven(price, Optional.of(result), Optional.empty(), fee, true, List.of());
            price = grid.above(price.get());
        }
        return new BreakEven(Optional.empty(), Optional.empty(), Optional.empty(), FeeQuote.unknown(tariff.version(), "Kein Kursraster."), false, List.of());
    }

    @Override public EntrySizing sizeEntry(Listing listing, FeeRequest purchase, BigDecimal ask, Money budget, BigDecimal minimumQuantity,
                                           BigDecimal quantityStep, SalePlanRequest exits) {
        throw new UnsupportedOperationException("Nicht Teil des Stellvertreters.");
    }

    @Override public Holdings holdings(AccountState account, String instrumentId) {
        if (account == null || !account.reconciled()) {
            return Holdings.unavailable(account == null ? null : account.account(), instrumentId, "Depot nicht abgeglichen.");
        }
        BigDecimal total = account.positions().stream().filter(position -> position.instrumentId().equals(instrumentId))
                .map(AccountPosition::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal reserved = account.orders().stream().filter(order -> order.instrumentId().equals(instrumentId))
                .map(BrokerOrderState::reserved).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Holdings(account.account(), instrumentId, Holdings.Status.RECONCILED, total, reserved, account.asOf(), "");
    }

    @Override public Exposure check(PlannedOrder draft, AccountState account, List<UnderlyingLink> links, RiskLimits limits) {
        throw new UnsupportedOperationException("Nicht Teil des Stellvertreters.");
    }

    @Override public List<Finding> checkLimit(BigDecimal limit, PriceGrid grid) {
        return List.of();
    }
}
