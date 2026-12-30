package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.SaleLeg;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Price the sales of one position against one tariff: executed and planned sales in order, the
 * remainder at the bid and at a stress price, the wanted result and whether a split keeps both
 * sales above the volume threshold. Adds no sale on its own and never tops up a position.
 *
 * <p>Legs of the result: the executed and the planned sales, then, when a stress price is set and
 * pieces remain, one {@link SaleLeg.State#STRESS} leg that values exactly those pieces. The totals
 * include it, so with a stress price they state the result of the whole exit in that scenario.
 */
final class ExitPlanner {
    private static final BigDecimal EPSILON = new BigDecimal("0.000000001");
    private static final int MAX_STEPS_DOWN = 100_000;

    private final TariffFees fees;

    ExitPlanner(TariffFees fees) {
        this.fees = fees;
    }

    SalePlan plan(SalePlanRequest wanted) {
        String currency = currency(wanted);
        List<Finding> findings = new ArrayList<>();
        SalePlanRequest request = targetIn(currency, wanted, findings);
        FifoLots lots = lots(request.lots());
        List<SaleLeg> legs = new ArrayList<>();

        for (SalePlanRequest.Leg leg : request.executed()) legs.add(leg(SaleLeg.State.EXECUTED, leg, lots, request, currency));
        List<FifoLots.Lot> openAfterExecuted = lots.openLots();
        BigDecimal available = lots.openQuantity();
        SaleLeg firstPlanned = null;
        for (SalePlanRequest.Leg leg : request.planned()) {
            SaleLeg priced = leg(SaleLeg.State.PLANNED, leg, lots, request, currency);
            if (firstPlanned == null) firstPlanned = priced;
            legs.add(priced);
        }
        BigDecimal remaining = lots.openQuantity();
        Optional<Money> atBid = request.bid().fresh().map(bid -> new Money(remaining.multiply(bid), currency));
        if (remaining.signum() > 0 && atBid.isEmpty()) {
            findings.add(Finding.info(request.bid().available() ? Finding.Codes.DATA_STALE : Finding.Codes.DATA_MISSING,
                    "Kein frischer Geldkurs; der Restbestand ist nicht zum Markt bewertet."));
        }
        Optional<Money> atStress = Optional.empty();
        if (request.stressPrice() != null) {
            atStress = Optional.of(new Money(remaining.multiply(request.stressPrice()), currency));
            if (remaining.signum() > 0) {
                legs.add(leg(SaleLeg.State.STRESS, new SalePlanRequest.Leg(remaining, request.stressPrice(), null), lots, request, currency));
            }
        }

        Money realised = Money.zero(currency);
        Money totalGross = Money.zero(currency);
        Money totalNet = Money.zero(currency);
        boolean netKnown = true;
        for (SaleLeg leg : legs) {
            realised = realised.plus(leg.realisedGross());
            totalGross = totalGross.plus(leg.grossResult());
            if (leg.netResult().isPresent()) totalNet = totalNet.plus(leg.netResult().get());
            else netKnown = false;
        }
        if (!netKnown) {
            findings.add(Finding.warning(Finding.Codes.FEE_UNKNOWN, "Mindestens eine Gebühr ist unbekannt; das Nettoergebnis bleibt offen und gilt nicht als kostenfrei."));
        }

        Optional<Money> targetGap = Optional.empty();
        if (request.netTarget() != null) {
            Optional<Money> achieved = firstPlanned != null ? firstPlanned.netResult() : netKnown ? Optional.of(totalNet) : Optional.empty();
            if (achieved.isPresent() && achieved.get().compareTo(request.netTarget()) < 0) {
                Money gap = request.netTarget().minus(achieved.get());
                targetGap = Optional.of(gap);
                findings.add(Finding.warning(CostCodes.TARGET_MISSED, (firstPlanned != null ? "Der erste Verkauf" : "Der Ausstieg")
                        + " verfehlt das Ziel von " + Text.money(request.netTarget()) + " um " + Text.money(gap) + "."));
            }
        }

        BigDecimal missing = BigDecimal.ZERO;
        List<SalePlan.Alternative> alternatives = new ArrayList<>();
        Optional<TariffFees.Threshold> threshold = planningThreshold(request, currency);
        if (request.stressPrice() != null && !request.planned().isEmpty() && threshold.isPresent() && available.signum() > 0) {
            BigDecimal limit = request.planned().get(0).price();
            Split split = split(request, openAfterExecuted, available, limit, threshold.get(), currency);
            missing = split.missing();
            if (missing.signum() > 0) {
                findings.add(Finding.warning(Finding.Codes.SPLIT_IMPOSSIBLE, split.message()));
                alternatives.add(alternative("Gesamtverkauf zum Limit " + Text.price(limit), SaleLeg.State.PLANNED,
                        available, limit, openAfterExecuted, request, currency));
                alternatives.add(alternative("Position behalten, bewertet zum Stresskurs " + Text.price(request.stressPrice()),
                        SaleLeg.State.STRESS, available, request.stressPrice(), openAfterExecuted, request, currency));
            }
        }
        return new SalePlan(legs, remaining, atBid, atStress, realised, totalGross, netKnown ? Optional.of(totalNet) : Optional.empty(),
                targetGap, missing, alternatives, findings, fees.tariff().version());
    }

    /** The request with its target in the currency of the prices; without an exchange rate it goes unchecked. */
    private SalePlanRequest targetIn(String currency, SalePlanRequest request, List<Finding> findings) {
        Money target = request.netTarget();
        if (target == null || target.currency().equals(currency)) return request;
        LocalDate day = fees.day(request.at());
        Optional<ExchangeRate> rate = fees.exchange().rate(target.currency(), currency, day);
        findings.add(rate.map(CurrencyNotes::converted).orElseGet(() -> CurrencyNotes.missing("Das Ziel von " + Text.money(target)
                + " ist nicht geprüft. " + fees.exchange().missing(target.currency(), currency, day))));
        return new SalePlanRequest(request.listing(), request.issuer(), request.productGroup(), request.lots(), request.executed(),
                request.planned(), request.stressPrice(), request.bid(), request.personalThreshold(), request.personalOperator(),
                request.safetyBuffer(), rate.map(found -> found.convert(target).toCents()).orElse(null), request.venue(), request.grid(), request.at());
    }

    // ── One leg ─────────────────────────────────────────────────

    private SaleLeg leg(SaleLeg.State state, SalePlanRequest.Leg leg, FifoLots lots, SalePlanRequest request, String currency) {
        List<Finding> findings = new ArrayList<>();
        BigDecimal volume = leg.quantity().multiply(leg.price());
        BigDecimal basis;
        try {
            basis = lots.sell("leg", leg.quantity()).costBasis();
        } catch (FifoLots.InsufficientLotsException oversold) {
            // Value what is there and extend with the average cost, so the figures stay readable; the finding blocks.
            BigDecimal open = lots.openQuantity();
            BigDecimal unit = open.signum() > 0 ? lots.openCost().divide(open, MathContext.DECIMAL64) : BigDecimal.ZERO;
            basis = (open.signum() > 0 ? lots.sell("leg", open).costBasis() : BigDecimal.ZERO).add(unit.multiply(oversold.missing()));
            findings.add(Finding.blocking(Finding.Codes.OVERSELL, "Der Verkauf übersteigt die offenen Stücke um "
                    + Text.pieces(oversold.missing()) + " Stück."));
        }
        FeeRequest feeRequest = feeRequest(request, state == SaleLeg.State.PLANNED ? OrderDraft.Type.LIMIT : null, leg.quantity(), volume, currency);
        FeeQuote fee = fees.quote(feeRequest);
        findings.addAll(fee.notes());
        boolean risk = leg.intent().riskReducing();
        boolean open = state != SaleLeg.State.EXECUTED;

        Optional<TariffFees.Threshold> tariffThreshold = fees.threshold(feeRequest);
        Optional<Money> distance = tariffThreshold.map(threshold -> new Money(volume.subtract(threshold.volume()), currency));
        Optional<Boolean> meetsTariff = tariffThreshold.map(threshold -> threshold.operator().satisfied(volume, threshold.volume()));
        if (open && meetsTariff.isPresent() && !meetsTariff.get()) {
            findings.add(volumeFinding(risk, "die Tarifschwelle", tariffThreshold.get().operator(), tariffThreshold.get().volume(), volume, currency));
        }
        Optional<Boolean> meetsPersonal = Optional.empty();
        if (request.personalThreshold() != null) {
            boolean met = request.personalOperator().satisfied(volume, request.personalThreshold());
            meetsPersonal = Optional.of(met);
            if (open && !met && meetsTariff.orElse(true)) {
                findings.add(volumeFinding(risk, "die eigene Vorgabe", request.personalOperator(), request.personalThreshold(), volume, currency));
            }
            if (open && met && request.safetyBuffer() != null && request.safetyBuffer().signum() > 0) {
                BigDecimal buffered = request.personalThreshold().add(request.safetyBuffer());
                if (!request.personalOperator().satisfied(volume, buffered)) {
                    findings.add(Finding.info(CostCodes.SAFETY_BUFFER, "Vorgabe erfüllt, der freiwillige Sicherheitspuffer von "
                            + Text.amount(request.safetyBuffer()) + " " + currency + " wird um " + Text.amount(buffered.subtract(volume))
                            + " " + currency + " unterschritten."));
                }
            }
        }
        if (state == SaleLeg.State.PLANNED) findings.addAll(checkLimit(leg.price(), request.grid()));

        Money gross = new Money(volume.subtract(basis), currency);
        Optional<Money> net = fee.total().map(gross::minus);
        return new SaleLeg(state, leg.quantity(), leg.price(), new Money(volume, currency), distance, meetsTariff, meetsPersonal, fee,
                new Money(basis, currency), gross, net, findings);
    }

    /** A hint about a missed volume threshold. For a risk-reducing sale it is information only and never advises waiting. */
    private static Finding volumeFinding(boolean risk, String what, VolumeOperator operator, BigDecimal threshold, BigDecimal volume, String currency) {
        BigDecimal gap = threshold.subtract(volume);
        String text = "Volumen " + Text.amount(volume) + " " + currency + " verfehlt " + what + " (" + operator.label() + " "
                + Text.amount(threshold) + " " + currency + ")" + (gap.signum() > 0 ? " um " + Text.amount(gap) + " " + currency + "." : ": genau erreicht, verlangt ist mehr.");
        return risk ? Finding.info(Finding.Codes.BELOW_VOLUME_TARGET, text + " Nur ein Kostenhinweis; der Verkauf bleibt ohne Einschränkung möglich.")
                : Finding.warning(Finding.Codes.BELOW_VOLUME_TARGET, text);
    }

    static List<Finding> checkLimit(BigDecimal limit, PriceGrid grid) {
        if (limit == null || limit.signum() <= 0) return List.of(Finding.warning(CostCodes.LIMIT_INVALID, "Das Limit muss größer als null sein."));
        if (grid == null || !grid.known()) {
            return List.of(Finding.info(Finding.Codes.PRICE_GRID_UNKNOWN, "Preisraster unbekannt; das Limit " + Text.price(limit) + " ist ungeprüft."));
        }
        if (grid.valid(limit).orElse(false)) return List.of();
        String below = grid.atMost(limit).map(Text::price).orElse("–");
        String above = grid.atLeast(limit).map(Text::price).orElse("–");
        String tick = grid.tickAt(limit).map(Text::price).orElse("?");
        return List.of(Finding.warning(CostCodes.LIMIT_OFF_GRID, "Das Limit " + Text.price(limit) + " liegt nicht auf dem Preisraster (Schritt "
                + tick + "). Nächste gültige Preise: " + below + " und " + above + ". Das Limit bleibt unverändert."));
    }

    // ── Split into two sales ────────────────────────────────────

    private record Split(BigDecimal missing, String message) {
    }

    /** The user's own threshold when set, else the tariff's for a planned sale. */
    private Optional<TariffFees.Threshold> planningThreshold(SalePlanRequest request, String currency) {
        if (request.personalThreshold() != null) {
            return Optional.of(new TariffFees.Threshold(request.personalThreshold(), request.personalOperator()));
        }
        return fees.threshold(feeRequest(request, OrderDraft.Type.LIMIT, BigDecimal.ONE, BigDecimal.ONE, currency));
    }

    private Split split(SalePlanRequest request, List<FifoLots.Lot> open, BigDecimal available, BigDecimal limit,
                        TariffFees.Threshold threshold, String currency) {
        BigDecimal stress = request.stressPrice();
        BigDecimal forVolume = threshold.operator().minimumQuantity(threshold.volume(), limit);
        BigDecimal forTarget = request.netTarget() == null ? BigDecimal.ZERO
                : quantityForTarget(request, open, limit, request.netTarget().amount(), currency).orElse(null);
        BigDecimal restMinimum = threshold.operator().minimumQuantity(threshold.volume(), stress);
        String rule = threshold.operator().label() + " " + Text.amount(threshold.volume()) + " " + currency;
        // A target the limit cannot reach is reported on its own; the volume rule still decides the split.
        boolean unreachable = forTarget == null;
        BigDecimal firstMinimum = unreachable ? forVolume : forVolume.max(forTarget);
        BigDecimal missing = firstMinimum.add(restMinimum).subtract(available).max(BigDecimal.ZERO);
        if (missing.signum() == 0) return new Split(BigDecimal.ZERO, "");
        StringBuilder text = new StringBuilder("Keine Zweiteilung möglich: der erste Verkauf zu ").append(Text.price(limit)).append(" braucht mindestens ")
                .append(Text.pieces(firstMinimum)).append(" Stück, ein Rest ").append(rule).append(" zum Stresskurs ").append(Text.price(stress))
                .append(" mindestens ").append(Text.pieces(restMinimum)).append(". Bei ").append(Text.pieces(available)).append(" Stück fehlen ")
                .append(Text.pieces(missing)).append(". Es wird nichts zugekauft.");
        if (unreachable) {
            text.append(" Das Ziel von ").append(Text.money(request.netTarget())).append(" ist zum Limit ").append(Text.price(limit))
                    .append(" mit keiner Stückzahl erreichbar, weil das Limit den Einstand nicht übersteigt.");
        }
        BigDecimal restIfFirstKept = available.subtract(firstMinimum);
        if (restIfFirstKept.signum() > 0) {
            BigDecimal restVolume = restIfFirstKept.multiply(stress);
            text.append(" Bleibt der erste Verkauf bei ").append(Text.pieces(firstMinimum)).append(" Stück, hat der Rest zum Stresskurs ")
                    .append(Text.amount(restVolume)).append(" ").append(currency).append(" Volumen und liegt ")
                    .append(Text.amount(threshold.volume().subtract(restVolume).max(BigDecimal.ZERO))).append(" ").append(currency)
                    .append(" unter der Schwelle");
            FeeQuote fee = fees.quote(feeRequest(request, null, restIfFirstKept, restVolume, currency));
            text.append(fee.total().map(total -> " (Gebühr " + Text.money(total) + ").").orElse(" (Gebühr unbekannt)."));
        }
        BigDecimal firstIfRestKept = available.subtract(restMinimum);
        if (request.netTarget() != null && !unreachable && firstIfRestKept.signum() > 0) {
            BigDecimal volume = firstIfRestKept.multiply(limit);
            BigDecimal gross = volume.subtract(basis(open, firstIfRestKept));
            Optional<Money> total = fees.quote(feeRequest(request, OrderDraft.Type.LIMIT, firstIfRestKept, volume, currency)).total();
            BigDecimal result = total.map(fee -> gross.subtract(fee.amount())).orElse(gross);
            text.append(" Bleibt der Rest bei ").append(Text.pieces(restMinimum)).append(" Stück, bringt der erste Verkauf mit ")
                    .append(Text.pieces(firstIfRestKept)).append(" Stück ").append(Text.amount(result)).append(" ").append(currency)
                    .append(total.isPresent() ? "" : " vor Kosten").append(" und verfehlt das Ziel um ")
                    .append(Text.amount(request.netTarget().amount().subtract(result).max(BigDecimal.ZERO))).append(" ").append(currency).append(".");
        }
        return new Split(missing, text.toString());
    }

    /**
     * Smallest whole quantity whose sale at {@code limit} yields at least {@code target} after the
     * fee (before the fee while it is unknown); empty when the limit does not exceed the cost.
     * Pieces beyond the open lots are valued at the average cost.
     */
    private Optional<BigDecimal> quantityForTarget(SalePlanRequest request, List<FifoLots.Lot> open, BigDecimal limit,
                                                   BigDecimal target, String currency) {
        if (target.signum() <= 0) return Optional.of(BigDecimal.ZERO);
        BigDecimal need = target;
        BigDecimal quantity = null;
        for (int round = 0; round < 40; round++) {
            Optional<BigDecimal> candidate = quantityForGross(open, limit, need);
            if (candidate.isEmpty()) return Optional.empty();
            quantity = candidate.get();
            BigDecimal volume = quantity.multiply(limit);
            BigDecimal fee = fees.quote(feeRequest(request, OrderDraft.Type.LIMIT, quantity, volume, currency)).total()
                    .map(Money::amount).orElse(BigDecimal.ZERO);
            if (volume.subtract(basis(open, quantity)).subtract(fee).compareTo(target) >= 0) return Optional.of(quantity);
            BigDecimal next = target.add(fee);
            need = next.compareTo(need) > 0 ? next : need.add(limit);
        }
        return Optional.ofNullable(quantity);
    }

    private static Optional<BigDecimal> quantityForGross(List<FifoLots.Lot> open, BigDecimal limit, BigDecimal need) {
        BigDecimal sold = BigDecimal.ZERO;
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal cost = BigDecimal.ZERO;
        for (FifoLots.Lot lot : open) {
            BigDecimal margin = limit.subtract(lot.unitCost());
            if (margin.signum() > 0) {
                BigDecimal pieces = need.subtract(gross).divide(margin, 0, RoundingMode.CEILING).max(BigDecimal.ONE);
                if (pieces.compareTo(lot.quantity()) <= 0) return Optional.of(sold.add(pieces));
            }
            sold = sold.add(lot.quantity());
            cost = cost.add(lot.cost());
            gross = sold.multiply(limit).subtract(cost);
            if (gross.compareTo(need) >= 0) return Optional.of(sold);
        }
        if (sold.signum() == 0) return Optional.empty();
        BigDecimal margin = limit.subtract(cost.divide(sold, MathContext.DECIMAL64));
        if (margin.signum() <= 0) return Optional.empty();
        return Optional.of(sold.add(need.subtract(gross).divide(margin, 0, RoundingMode.CEILING).max(BigDecimal.ONE)));
    }

    /** FIFO cost of the first {@code quantity} open pieces; pieces beyond the lots at the average cost. */
    private static BigDecimal basis(List<FifoLots.Lot> open, BigDecimal quantity) {
        FifoLots lots = lots(open);
        BigDecimal held = lots.openQuantity();
        if (held.signum() == 0) return BigDecimal.ZERO;
        if (quantity.compareTo(held) <= 0) return quantity.signum() == 0 ? BigDecimal.ZERO : lots.sell("basis", quantity).costBasis();
        return lots.openCost().add(lots.openCost().divide(held, MathContext.DECIMAL64).multiply(quantity.subtract(held)));
    }

    private SalePlan.Alternative alternative(String label, SaleLeg.State state, BigDecimal quantity, BigDecimal price,
                                             List<FifoLots.Lot> open, SalePlanRequest request, String currency) {
        SaleLeg leg = leg(state, new SalePlanRequest.Leg(quantity, price, null), lots(open), request, currency);
        return new SalePlan.Alternative(label, List.of(leg), leg.grossResult(), leg.netResult());
    }

    // ── Break-even ──────────────────────────────────────────────

    BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost) {
        if (quantity == null || quantity.signum() <= 0) throw new IllegalArgumentException("Quantity must be positive.");
        String currency = openCost.currency();
        List<Finding> findings = new ArrayList<>();
        boolean verified = request.grid().known();
        PriceGrid grid = verified ? request.grid() : PriceGrid.uniform("0.001");
        if (!verified) {
            findings.add(Finding.info(Finding.Codes.PRICE_GRID_UNKNOWN, "Preisraster unbekannt; mit Schritten von 0,001 gerechnet, der Kurs ist ungeprüft."));
        }
        BigDecimal cost = openCost.amount();
        BigDecimal grossRoot = cost.signum() <= 0 ? BigDecimal.ZERO : cost.divide(quantity, 12, RoundingMode.CEILING);
        BigDecimal grossPrice = grid.atLeast(grossRoot).orElseThrow();
        FeeRequest template = feeRequest(request, OrderDraft.Type.LIMIT, quantity, quantity.multiply(grossPrice), currency);
        FeeQuote atGross = fees.quote(template);
        TreeSet<BigDecimal> candidates = new TreeSet<>();
        addCandidate(candidates, grid, BigDecimal.ZERO);
        addCandidate(candidates, grid, grossRoot);
        for (FeeRule rule : fees.rulesInForce(template)) {
            BigDecimal extra = rule.thirdPartyCosts() == null ? BigDecimal.ZERO : rule.thirdPartyCosts();
            BigDecimal fixed = rule.feeSchedule().fixed() == null ? BigDecimal.ZERO : rule.feeSchedule().fixed();
            BigDecimal share = rule.feeSchedule().percent() == null ? BigDecimal.ZERO : rule.feeSchedule().percent().movePointLeft(2);
            if (share.compareTo(BigDecimal.ONE) < 0) {
                BigDecimal volume = cost.add(extra).add(fixed).divide(BigDecimal.ONE.subtract(share), 12, RoundingMode.CEILING);
                addCandidate(candidates, grid, volume.divide(quantity, 12, RoundingMode.FLOOR));
            }
            if (rule.feeSchedule().minimum() != null) addCandidate(candidates, grid, cost.add(extra).add(rule.feeSchedule().minimum()).divide(quantity, 12, RoundingMode.FLOOR));
            if (rule.feeSchedule().maximum() != null) addCandidate(candidates, grid, cost.add(extra).add(rule.feeSchedule().maximum()).divide(quantity, 12, RoundingMode.FLOOR));
            if (rule.minVolume() != null) addCandidate(candidates, grid, rule.minVolume().divide(quantity, 12, RoundingMode.FLOOR));
        }

        // A fee that is unknown at one price says nothing about higher prices: a rule may start at a threshold.
        BigDecimal price = null;
        boolean unknownBelow = false;
        for (BigDecimal candidate : candidates) {
            Optional<BigDecimal> net = net(request, quantity, candidate, cost, currency);
            if (net.isEmpty()) unknownBelow = true;
            if (net.isPresent() && net.get().signum() >= 0) {
                price = candidate;
                break;
            }
        }
        if (price == null && unknownBelow) {
            findings.addAll(atGross.status() == FeeStatus.UNKNOWN ? atGross.notes()
                    : List.of(Finding.warning(Finding.Codes.FEE_UNKNOWN, "Die Gebühr ist im entscheidenden Kursbereich unbekannt.")));
            findings.add(Finding.info(CostCodes.BREAK_EVEN_GROSS, "Vor Kosten ist der Einstand ab " + Text.price(grossPrice)
                    + " gedeckt. Mit unbekannter Gebühr gibt es keinen Nettowert."));
            return new BreakEven(Optional.empty(), Optional.empty(), Optional.empty(), atGross, verified, findings);
        }
        if (price == null) {
            findings.add(Finding.warning(CostCodes.NO_BREAK_EVEN, "Kein Kurs deckt Einstand und Verkaufskosten."));
            return new BreakEven(Optional.empty(), Optional.empty(), Optional.empty(), atGross, verified, findings);
        }
        if (unknownBelow) {
            findings.add(Finding.warning(Finding.Codes.FEE_UNKNOWN, "Unterhalb von " + Text.price(price)
                    + " ist die Gebühr unbekannt; ob schon ein kleinerer Kurs deckt, bleibt offen."));
        }
        // Check the tariff again below the found price: with an unusual tariff an earlier price may cover too.
        Optional<BigDecimal> below = below(grid, price);
        for (int step = 0; step < MAX_STEPS_DOWN && below.isPresent(); step++) {
            Optional<BigDecimal> net = net(request, quantity, below.get(), cost, currency);
            if (net.isEmpty() || net.get().signum() < 0) break;
            price = below.get();
            below = below(grid, price);
        }
        BigDecimal found = price;
        FeeQuote fee = fees.quote(feeRequest(request, OrderDraft.Type.LIMIT, quantity, quantity.multiply(found), currency));
        Optional<Money> surplus = net(request, quantity, found, cost, currency).map(amount -> new Money(amount, currency));
        Optional<Money> shortfall = below.flatMap(lower -> net(request, quantity, lower, cost, currency)).map(amount -> new Money(amount, currency));
        findings.addAll(fee.notes());
        return new BreakEven(Optional.of(found), surplus, shortfall, fee, verified, findings);
    }

    private static void addCandidate(TreeSet<BigDecimal> candidates, PriceGrid grid, BigDecimal price) {
        grid.atLeast(price).ifPresent(first -> {
            candidates.add(first.stripTrailingZeros());
            grid.above(first).ifPresent(next -> candidates.add(next.stripTrailingZeros()));
        });
    }

    private static Optional<BigDecimal> below(PriceGrid grid, BigDecimal price) {
        return grid.atMost(price.subtract(EPSILON));
    }

    /** Proceeds minus fee minus open cost at one price; empty while the fee at that price is unknown. */
    private Optional<BigDecimal> net(SalePlanRequest request, BigDecimal quantity, BigDecimal price, BigDecimal cost, String currency) {
        BigDecimal volume = quantity.multiply(price);
        return fees.quote(feeRequest(request, OrderDraft.Type.LIMIT, quantity, volume, currency)).total()
                .map(fee -> volume.subtract(fee.amount()).subtract(cost));
    }

    // ── Shared ──────────────────────────────────────────────────

    static FeeRequest feeRequest(SalePlanRequest request, OrderDraft.Type type, BigDecimal quantity, BigDecimal volume, String currency) {
        // Name the venue by id and by name, so a rule may use either.
        String id = request.listing().exchangeId();
        String name = request.listing().venue();
        String venue = request.venue().equals(id) && name != null && !name.equals(id) ? id + "|" + name : request.venue();
        return new FeeRequest("", "", venue, request.issuer(), request.productGroup(), OrderDraft.Side.SELL, type, quantity,
                new Money(volume, currency), request.at(), 1);
    }

    /** The currency of the prices, which every amount of the plan is in. */
    static String currency(SalePlanRequest request) {
        String listed = request.listing().currency();
        return request.netTarget() != null && (listed == null || listed.isBlank()) ? request.netTarget().currency() : Exchange.unit(request.listing());
    }

    private static FifoLots lots(List<FifoLots.Lot> open) {
        FifoLots lots = new FifoLots();
        for (FifoLots.Lot lot : open) lots.buy(lot.reference(), lot.time(), lot.quantity(), lot.cost());
        return lots;
    }
}
