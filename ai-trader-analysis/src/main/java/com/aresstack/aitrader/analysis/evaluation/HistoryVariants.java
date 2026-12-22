package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the imported real positions would have yielded had they been sized or sold differently.
 * Each position group becomes one simulated position: the purchases follow the size rule of the
 * run, the sales follow its exit variant. Real fills keep the amounts the file states; a moved or
 * invented sale takes its price from the product's bars and its fee from the tariff, and stays
 * indeterminate where no tradable price is on record. Nothing is ever valued at an intrinsic value.
 *
 * <p>Exit variants (label of {@code RunSpec.variant}): {@code original}, {@code full-sale} (the
 * whole position at the first sale instead of a part), {@code sell+Nd} (every sale N trading days
 * later), {@code maturity} (held to the valuation date). With exit strategies in the spec the
 * position is sold on their first signal instead.
 */
final class HistoryVariants {
    static final String SIZE_ASSUMPTIONS = "SIZE_ASSUMPTIONS";
    static final String COSTS_NOT_STATED = "COSTS_NOT_STATED";
    static final String NO_EXIT_SIGNAL = "NO_EXIT_SIGNAL";
    static final String NOT_DUE = "NOT_DUE";
    static final String VARIANT_UNKNOWN = "VARIANT_UNKNOWN";

    static final String ORIGINAL = "original";
    static final String FULL_SALE = "full-sale";
    static final String MATURITY = "maturity";
    private static final Pattern LATER = Pattern.compile("sell\\+(\\d+)d");

    private final ReplayMarket market;
    private final StrategyAnalysis strategies;
    private final DerivativeAnalysis derivatives;

    HistoryVariants(ReplayMarket market, StrategyAnalysis strategies, DerivativeAnalysis derivatives) {
        this.market = market;
        this.strategies = strategies;
        this.derivatives = derivatives;
    }

    /** The label of a variant text such as "sell+3d;plan=P-1". */
    static String label(String variant) {
        for (String part : variant.split(";")) {
            if (!part.contains("=") && !part.isBlank()) return part.strip().toLowerCase(java.util.Locale.ROOT);
        }
        return ORIGINAL;
    }

    /** The value of a "key=value" part of a variant text. */
    static Optional<String> option(String variant, String key) {
        for (String part : variant.split(";")) {
            String[] pair = part.split("=", 2);
            if (pair.length == 2 && pair[0].strip().equalsIgnoreCase(key)) return Optional.of(pair[1].strip());
        }
        return Optional.empty();
    }

    /** One purchase as the size rule keeps it. */
    private record Buy(ImportedTrade trade, BigDecimal quantity, BigDecimal cost) {
    }

    /** One sale of the variant: a real one with the file's amounts or a virtual one. */
    private record Sale(VirtualFill fill, BigDecimal proceeds, BigDecimal costs, boolean costsKnown) {
    }

    SimulatedTrade trade(String id, PositionGroup group, RunSpec spec, Instant now) {
        List<Finding> findings = new ArrayList<>();
        List<Buy> buys = sized(group, spec, findings);
        BigDecimal kept = buys.stream().map(Buy::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal bought = group.legs().stream().map(PositionGroup.Leg::trade).filter(trade -> trade.side() == OrderDraft.Side.BUY)
                .map(ImportedTrade::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<VirtualFill> entries = new ArrayList<>();
        BigDecimal cost = BigDecimal.ZERO;
        boolean costsStated = true;
        for (Buy buy : buys) {
            entries.add(realFill(id + "-E" + (entries.size() + 1), buy.trade(), OrderIntent.ENTRY, buy.quantity()));
            cost = cost.add(buy.cost());
            costsStated &= buy.trade().costs().isPresent();
        }
        if (kept.signum() == 0) {
            findings.add(Finding.info(SignalReplay.CAPITAL_BOUND, "Nach der Größenregel bleibt kein Kauf übrig."));
            return new SimulatedTrade(id, null, group.planId(), SimulatedTrade.Outcome.NO_ENTRY, entries, List.of(), null, null, null,
                    null, null, null, findings);
        }
        List<ImportedTrade> sales = group.legs().stream().map(PositionGroup.Leg::trade).filter(trade -> trade.side() == OrderDraft.Side.SELL).toList();
        String label = label(spec.variant());
        Optional<Listing> listing = market.listings(group.instrument()).stream().findFirst();
        BarSeries bars = listing.map(found -> market.bars(found, PositionGrouping.date(buys.get(0).trade()).minusDays(400), AggregationPeriod.ONE_DAY))
                .orElse(null);
        String currency = group.realised().currency();

        List<Sale> chosen;
        List<Sale> other = null;
        Matcher later = LATER.matcher(label);
        if (!spec.exits().isEmpty()) {
            chosen = onSignal(id, spec, listing, bars, buys, kept, cost, findings);
        } else if (label.equals(ORIGINAL)) {
            chosen = scaled(id, sales, kept, bought, true);
            if (kept.compareTo(bought) != 0) other = scaled(id, sales, kept, bought, false);
        } else if (label.equals(FULL_SALE)) {
            chosen = sales.isEmpty() ? List.of() : List.of(real(id + "-X1", sales.get(0), kept));
        } else if (later.matches()) {
            chosen = moved(id, scaled(id, sales, kept, bought, true), Integer.parseInt(later.group(1)), listing, bars, spec, now);
        } else if (label.equals(MATURITY)) {
            chosen = atMaturity(id, group, kept, now, currency, findings);
        } else {
            findings.add(Finding.blocking(VARIANT_UNKNOWN, "Unbekannte Variante \"" + label + "\"."));
            chosen = List.of();
        }
        if (!costsStated || chosen.stream().anyMatch(sale -> Finding.contains(sale.fill().findings(), COSTS_NOT_STATED))) {
            findings.add(Finding.info(COSTS_NOT_STATED, "Die Datei weist für diese Geschäfte keine Kosten aus; gerechnet wird mit den gebuchten Umsätzen."));
        }
        List<VirtualFill> exits = chosen.stream().map(Sale::fill).toList();
        Optional<BigDecimal> result = result(chosen, kept, cost);
        Optional<BigDecimal> alternative = other == null ? Optional.empty() : result(other, kept, cost);
        Optional<BigDecimal[]> excursion = excursion(bars, buys, exits);
        if (excursion.isEmpty()) {
            findings.add(Finding.info(ReplayMarket.COVERAGE_MISSING, "Für die Zeit nach dem Einstieg liegen keine Kurse des Produkts vor: ungünstigste und günstigste Bewegung sind nicht belegt."));
        }
        SimulatedTrade.Outcome outcome;
        boolean indeterminate = exits.stream().anyMatch(fill -> fill.certainty() == VirtualFill.Certainty.INDETERMINATE) || Finding.anyBlocks(findings);
        BigDecimal sold = exits.stream().filter(fill -> fill.certainty() == VirtualFill.Certainty.FILLED).map(VirtualFill::quantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (indeterminate) outcome = SimulatedTrade.Outcome.INDETERMINATE;
        else if (sold.compareTo(kept) < 0) outcome = SimulatedTrade.Outcome.OPEN;
        else if (result.isEmpty()) {
            outcome = SimulatedTrade.Outcome.INDETERMINATE;
            findings.add(Finding.warning(Finding.Codes.FEE_UNKNOWN, "Gebühr eines verlegten Verkaufs unbekannt: kein Nettoergebnis."));
        } else outcome = result.get().signum() > 0 ? SimulatedTrade.Outcome.WIN : result.get().signum() < 0 ? SimulatedTrade.Outcome.LOSS : SimulatedTrade.Outcome.NEUTRAL;
        boolean decided = outcome == SimulatedTrade.Outcome.WIN || outcome == SimulatedTrade.Outcome.LOSS || outcome == SimulatedTrade.Outcome.NEUTRAL;
        Optional<Money> conservative = Optional.empty();
        Optional<Money> favourable = Optional.empty();
        if (decided && alternative.isPresent()) {
            // Fewer pieces than were really bought: which of the real sales they would have gone into is an assumption.
            findings.add(Finding.info(SIZE_ASSUMPTIONS, "Verkauf der verbleibenden Stücke: der Reihe nach " + cents(result.get()) + " " + currency
                    + ", anteilig über alle Verkäufe " + cents(alternative.get()) + " " + currency + ". Ausgewiesen ist die Reihenfolge."));
            conservative = Optional.of(new Money(result.get().min(alternative.get()), currency));
            favourable = Optional.of(new Money(result.get().max(alternative.get()), currency));
        }
        return new SimulatedTrade(id, null, group.planId(), outcome, entries, exits,
                decided ? result.map(amount -> new Money(amount, currency)) : Optional.empty(), conservative, favourable,
                excursion.map(move -> move[0]), excursion.map(move -> move[1]), null, findings);
    }

    private static String cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    // ── Purchases under the size rule ───────────────────────────

    private List<Buy> sized(PositionGroup group, RunSpec spec, List<Finding> findings) {
        List<PositionGroup.Leg> legs = group.legs().stream().filter(leg -> leg.trade().side() == OrderDraft.Side.BUY).toList();
        List<Buy> buys = new ArrayList<>();
        if (legs.isEmpty()) return buys;
        ImportedTrade first = legs.get(0).trade();
        BigDecimal budget = spec.initialCapital() == null ? null : spec.initialCapital().amount();
        BigDecimal spent = BigDecimal.ZERO;
        for (PositionGroup.Leg leg : legs) {
            ImportedTrade trade = leg.trade();
            BigDecimal quantity = trade.quantity();
            BigDecimal amount = PositionGrouping.amount(trade).orElse(BigDecimal.ZERO).add(PositionGrouping.statedCosts(trade));
            boolean keep = switch (spec.sizeRule()) {
                case AS_TRADED, FIXED_BUDGET -> true;
                case FIRST_ORDER_ONLY -> trade == first || (leg.role() == PositionGroup.Role.PARTIAL_FILL_OF_SAME_ORDER
                        && trade.orderId().equals(first.orderId()));
                case FIRST_DAY_ONLY -> PositionGrouping.date(trade).equals(PositionGrouping.date(first));
                case NO_ADDING_AT_LOSS -> leg.role() != PositionGroup.Role.BUY_BELOW_COST;
                case CONSTANT_STRESS_RISK -> true;
            };
            if (!keep) continue;
            if (spec.sizeRule() == RunSpec.SizeRule.NO_ADDING_AT_LOSS && leg.role() == PositionGroup.Role.UNKNOWN) {
                findings.add(Finding.info(PositionGrouping.INTENT_UNKNOWN, "Zeile " + trade.sourceLine() + ": ob dieser Kauf ein Nachkauf im Minus war, steht nicht fest; er bleibt enthalten."));
            }
            if (spec.sizeRule() == RunSpec.SizeRule.FIXED_BUDGET && budget != null) {
                BigDecimal room = budget.subtract(spent);
                if (amount.compareTo(room) > 0) {
                    // Whole pieces only, at this purchase's own price.
                    quantity = room.signum() <= 0 ? BigDecimal.ZERO : room.multiply(trade.quantity()).divide(amount, 0, RoundingMode.DOWN);
                    amount = amount.multiply(quantity).divide(trade.quantity(), MathContext.DECIMAL64);
                }
            }
            if (quantity.signum() <= 0) continue;
            spent = spent.add(amount);
            buys.add(new Buy(trade, quantity, amount));
        }
        if (spec.sizeRule() == RunSpec.SizeRule.FIXED_BUDGET && budget == null) {
            findings.add(Finding.warning(SignalReplay.NO_CAPITAL, "Festes Budget ohne Anfangskapital: gerechnet wird wie gehandelt."));
        }
        if (spec.sizeRule() == RunSpec.SizeRule.CONSTANT_STRESS_RISK) {
            return stressSized(group, spec, buys, findings);
        }
        return buys;
    }

    /**
     * Constant stress risk: the pieces are cut so that the loss at the stress price stays within
     * the capital of the run. The stress price is the lowest low the product's bars show between
     * the first purchase and the last real sale; without bars the rule cannot be applied.
     */
    private List<Buy> stressSized(PositionGroup group, RunSpec spec, List<Buy> buys, List<Finding> findings) {
        if (buys.isEmpty()) return buys;
        if (spec.initialCapital() == null) {
            findings.add(Finding.blocking(SignalReplay.NO_CAPITAL, "Konstantes Stressrisiko braucht das Risikobudget als Anfangskapital des Laufs."));
            return buys;
        }
        Optional<Listing> listing = market.listings(group.instrument()).stream().findFirst();
        LocalDate first = PositionGrouping.date(buys.get(0).trade());
        BarSeries bars = listing.map(found -> market.bars(found, first.minusDays(5), AggregationPeriod.ONE_DAY)).orElse(null);
        Instant from = PositionGrouping.dayStart(buys.get(0).trade());
        Instant to = group.legs().stream().map(leg -> PositionGrouping.dayStart(leg.trade())).max(Instant::compareTo).orElse(from).plusSeconds(86_400);
        BigDecimal low = null;
        if (bars != null) {
            for (Candle candle : bars.closedCandles()) {
                if (candle.time().isBefore(from) || candle.time().isAfter(to)) continue;
                low = low == null ? candle.low() : low.min(candle.low());
            }
        }
        if (low == null) {
            findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Für das Stressrisiko fehlen Kurse des Produkts."));
            return buys;
        }
        BigDecimal quantity = buys.stream().map(Buy::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cost = buys.stream().map(Buy::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal stressLoss = cost.subtract(quantity.multiply(low));
        if (stressLoss.compareTo(spec.initialCapital().amount()) <= 0) return buys;
        BigDecimal allowed = quantity.multiply(spec.initialCapital().amount()).divide(stressLoss, 0, RoundingMode.DOWN);
        List<Buy> cut = new ArrayList<>();
        for (Buy buy : buys) {
            BigDecimal take = buy.quantity().min(allowed);
            if (take.signum() <= 0) break;
            cut.add(new Buy(buy.trade(), take, buy.cost().multiply(take).divide(buy.quantity(), MathContext.DECIMAL64)));
            allowed = allowed.subtract(take);
        }
        findings.add(Finding.info("STRESS_PRICE", "Stresskurs " + low.toPlainString() + " (tiefster Kurs der Haltezeit): Stückzahl auf das Risikobudget begrenzt."));
        return cut;
    }

    // ── Sales ───────────────────────────────────────────────────

    private static VirtualFill realFill(String id, ImportedTrade trade, OrderIntent intent, BigDecimal quantity) {
        BigDecimal price = trade.price() != null ? trade.price()
                : PositionGrouping.amount(trade).map(amount -> amount.divide(trade.quantity(), MathContext.DECIMAL64)).orElse(BigDecimal.ZERO);
        FeeQuote fee = trade.costs().map(costs -> new FeeQuote(FeeStatus.CONFIRMED, Optional.of(costs), Optional.empty(), "", "", List.of()))
                .orElseGet(() -> FeeQuote.unknown("", "In der Datei nicht ausgewiesen."));
        return new VirtualFill(id, trade.side(), intent, VirtualFill.Certainty.FILLED, quantity, price, PositionGrouping.dayStart(trade), fee,
                trade.costs().isPresent() ? List.of() : List.of(Finding.info(COSTS_NOT_STATED, "Kosten in der Datei nicht ausgewiesen.")));
    }

    /** A real sale, possibly of fewer pieces: its booked amounts scale with the quantity. */
    private static Sale real(String id, ImportedTrade trade, BigDecimal quantity) {
        BigDecimal share = quantity.divide(trade.quantity(), MathContext.DECIMAL64);
        BigDecimal proceeds = PositionGrouping.amount(trade).orElse(BigDecimal.ZERO).multiply(share);
        // A flat fee does not shrink with the order; the stated costs are kept in full.
        return new Sale(realFill(id, trade, OrderIntent.MANUAL_EXIT, quantity), proceeds, PositionGrouping.statedCosts(trade), true);
    }

    /** The real sales for {@code kept} of {@code bought} pieces: in order until the pieces are gone, or each sale in proportion. */
    private static List<Sale> scaled(String id, List<ImportedTrade> sales, BigDecimal kept, BigDecimal bought, boolean chronological) {
        List<Sale> result = new ArrayList<>();
        BigDecimal remaining = kept;
        for (ImportedTrade sale : sales) {
            BigDecimal quantity = chronological ? sale.quantity().min(remaining)
                    : sale.quantity().multiply(kept).divide(bought, 4, RoundingMode.DOWN).min(remaining);
            if (quantity.signum() <= 0) continue;
            remaining = remaining.subtract(quantity);
            result.add(real(id + "-X" + (result.size() + 1), sale, quantity));
        }
        return result;
    }

    /** Every sale {@code days} trading days later, at that day's opening price of the product. */
    private List<Sale> moved(String id, List<Sale> sales, int days, Optional<Listing> listing, BarSeries bars, RunSpec spec, Instant now) {
        List<Sale> result = new ArrayList<>();
        for (Sale sale : sales) {
            VirtualFill original = sale.fill();
            String fillId = id + "-X" + (result.size() + 1);
            if (listing.isEmpty() || bars == null) {
                result.add(indeterminate(fillId, original.quantity(), "Für das Produkt liegen keine Kurse vor."));
                continue;
            }
            TradingCalendar calendar = market.calendar(listing.get());
            LocalDate day = calendar.plusTradingDays(calendar.dayOf(original.time()), days);
            Candle bar = bars.until(now).closedCandles().stream().filter(candle -> calendar.dayOf(candle.time()).equals(day)).findFirst().orElse(null);
            if (bar == null) {
                result.add(indeterminate(fillId, original.quantity(), "Am " + day + " liegt kein handelbarer Kurs des Produkts vor."));
                continue;
            }
            VirtualFill probe = ReplayMarket.atOpen(fillId, OrderDraft.Side.SELL, OrderIntent.MANUAL_EXIT, original.quantity(), bar,
                    StrategySpec.PriceKind.LAST, spec.slippagePercent(), null);
            FeeQuote fee = market.fee(listing.get(), OrderDraft.Side.SELL, false, original.quantity(), probe.price(), bar.time());
            VirtualFill fill = new VirtualFill(fillId, OrderDraft.Side.SELL, OrderIntent.MANUAL_EXIT, VirtualFill.Certainty.FILLED, original.quantity(),
                    probe.price(), bar.time(), fee, probe.findings());
            result.add(virtual(fill));
        }
        return result;
    }

    private static Sale virtual(VirtualFill fill) {
        Optional<Money> fee = fill.fee() == null ? Optional.empty() : fill.fee().total();
        return new Sale(fill, fill.quantity().multiply(fill.price()), fee.map(Money::amount).orElse(BigDecimal.ZERO), fee.isPresent());
    }

    private static Sale indeterminate(String id, BigDecimal quantity, String why) {
        return new Sale(new VirtualFill(id, OrderDraft.Side.SELL, OrderIntent.MANUAL_EXIT, VirtualFill.Certainty.INDETERMINATE, quantity, null, null,
                null, List.of(Finding.warning(Finding.Codes.FILL_INDETERMINATE, why + " Der Verkauf bleibt unbestimmt."))), BigDecimal.ZERO, BigDecimal.ZERO, true);
    }

    /** Sold as a whole on the first exit signal of the run's exit strategies, at the next bar's open. */
    private List<Sale> onSignal(String id, RunSpec spec, Optional<Listing> listing, BarSeries bars, List<Buy> buys, BigDecimal kept,
                                BigDecimal cost, List<Finding> findings) {
        if (listing.isEmpty() || bars == null || bars.isEmpty()) {
            findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Für das Produkt liegen keine Kurse vor: die Ausstiegsregeln können nicht laufen."));
            return List.of();
        }
        TradingCalendar calendar = market.calendar(listing.get());
        Instant entry = PositionGrouping.dayStart(buys.get(0).trade());
        StrategyContext.Position position = new StrategyContext.Position(entry, cost.divide(kept, MathContext.DECIMAL64), kept, cost);
        Map<Integer, List<Observation>> known = new LinkedHashMap<>();
        List<Candle> candles = bars.closedCandles();
        StrategySignal pending = null;
        for (int i = 0; i < candles.size(); i++) {
            Candle bar = candles.get(i);
            // A daily bar of the entry day began before the purchase; decisions start with the bars after it.
            if (!bar.time().isAfter(entry)) continue;
            if (pending != null) {
                FeeQuote fee = market.fee(listing.get(), OrderDraft.Side.SELL, false, kept, bar.open(), bar.time());
                return List.of(virtual(ReplayMarket.atOpen(id + "-X1", OrderDraft.Side.SELL, pending.intent(), kept, bar,
                        spec.exits().get(0).priceKind(), spec.slippagePercent(), fee)));
            }
            Instant close = ReplayMarket.closeTime(bars, i);
            BarSeries cut = bars.until(close);
            for (int k = 0; k < spec.exits().size(); k++) {
                StrategyEvaluation evaluation = strategies.evaluate(spec.exits().get(k), new StrategyContext(cut, Optional.empty(), Optional.empty(),
                        Optional.of(position), known.getOrDefault(k, List.of()), calendar, close));
                known.put(k, evaluation.observations());
                for (StrategySignal signal : evaluation.signals()) {
                    if (signal.type() == StrategySignal.Type.WARNING || signal.intent() == null || !signal.intent().sells()) continue;
                    if (pending == null || signal.intent().priority() < pending.intent().priority()) pending = signal;
                }
            }
        }
        findings.add(Finding.info(pending == null ? NO_EXIT_SIGNAL : ReplayMarket.NO_FOLLOWING_PRICE, pending == null
                ? "Bis zum Ende der Kursreihe kein Ausstiegssignal: die Position bliebe offen."
                : "Nach dem Ausstiegssignal liegt kein Kurs mehr vor: die Position bliebe offen."));
        return List.of();
    }

    /** Held to the valuation date and paid out by the terms; needs verified terms, the underlying's close and, where due, a rate. */
    private List<Sale> atMaturity(String id, PositionGroup group, BigDecimal kept, Instant now, String currency, List<Finding> findings) {
        Optional<DerivativeTerms> terms = Optional.empty();
        try {
            terms = market.data().productSheet(group.instrument()).map(derivatives::terms);
        } catch (RuntimeException unavailable) {
            // handled below as missing terms
        }
        if (terms.isEmpty() || terms.get().valuationDate() == null) {
            return List.of(indeterminate(id + "-X1", kept, "Bewertungstag und Bedingungen des Produkts sind nicht bekannt."));
        }
        LocalDate valuation = terms.get().valuationDate();
        if (!valuation.isBefore(now.atZone(java.time.ZoneId.of("Europe/Berlin")).toLocalDate())) {
            findings.add(Finding.info(NOT_DUE, "Bewertungstag " + valuation + " liegt nicht in der Vergangenheit."));
            return List.of(indeterminate(id + "-X1", kept, "Das Produkt ist noch nicht fällig."));
        }
        UnderlyingLink link = market.data().underlying(group.instrument());
        if (link.resolution() != UnderlyingLink.Resolution.UNIQUE) {
            return List.of(indeterminate(id + "-X1", kept, "Der Basiswert ist nicht eindeutig zugeordnet."));
        }
        Optional<Listing> underlying = market.listings(link.candidates().get(0).instrument()).stream().findFirst();
        if (underlying.isEmpty()) return List.of(indeterminate(id + "-X1", kept, "Für den Basiswert liegen keine Kurse vor."));
        TradingCalendar calendar = market.calendar(underlying.get());
        Candle bar = market.bars(underlying.get(), valuation.minusDays(5), AggregationPeriod.ONE_DAY).until(now).closedCandles().stream()
                .filter(candle -> calendar.dayOf(candle.time()).equals(valuation)).findFirst().orElse(null);
        if (bar == null) return List.of(indeterminate(id + "-X1", kept, "Der Schlusskurs des Basiswerts am Bewertungstag fehlt."));
        BigDecimal rate = null;
        if (terms.get().needsFx()) {
            // Only a rate of the valuation day would do; the supply delivers the current one, which says nothing about then.
            Sourced<BigDecimal> current = market.data().fxRate(terms.get().settlementCurrency(), terms.get().underlyingCurrency());
            findings.add(Finding.warning(Finding.Codes.FX_MISSING, "Der Wechselkurs des Bewertungstags liegt nicht vor"
                    + (current.available() ? "; der heutige wurde nicht eingesetzt." : ".")));
            return List.of(indeterminate(id + "-X1", kept, "Wechselkurs des Bewertungstags fehlt."));
        }
        Optional<Money> payout = derivatives.payoutAtMaturity(terms.get(), bar.close(), rate);
        if (payout.isEmpty() || !payout.get().currency().equals(currency)) {
            return List.of(indeterminate(id + "-X1", kept, "Für dieses Produkt gibt es kein geprüftes Auszahlungsmodell."));
        }
        FeeQuote none = new FeeQuote(FeeStatus.ESTIMATED, Optional.of(Money.zero(currency)), Optional.empty(), "", "", List.of());
        VirtualFill fill = new VirtualFill(id + "-X1", OrderDraft.Side.SELL, OrderIntent.PRODUCT_TERMINATION, VirtualFill.Certainty.FILLED, kept,
                payout.get().amount(), bar.time(), none, List.of(Finding.info("PAYOUT_BY_TERMS",
                "Auszahlung laut Bedingungen (Modell " + derivatives.modelVersion() + ") zum Schluss des Basiswerts " + bar.close().toPlainString() + ".")));
        return List.of(virtual(fill));
    }

    // ── Result ──────────────────────────────────────────────────

    /** Proceeds minus sale costs minus the cost of what was bought; empty while pieces are unsold or a virtual fee is unknown. */
    private static Optional<BigDecimal> result(List<Sale> sales, BigDecimal kept, BigDecimal cost) {
        BigDecimal sold = BigDecimal.ZERO;
        BigDecimal net = cost.negate();
        for (Sale sale : sales) {
            if (sale.fill().certainty() != VirtualFill.Certainty.FILLED) return Optional.empty();
            if (!sale.costsKnown()) return Optional.empty();
            sold = sold.add(sale.fill().quantity());
            net = net.add(sale.proceeds()).subtract(sale.costs());
        }
        return sold.compareTo(kept) < 0 ? Optional.empty() : Optional.of(net.setScale(Math.max(2, Math.min(net.scale(), 6)), RoundingMode.HALF_UP));
    }

    private static Optional<BigDecimal[]> excursion(BarSeries bars, List<Buy> buys, List<VirtualFill> exits) {
        if (bars == null || bars.isEmpty()) return Optional.empty();
        ImportedTrade first = buys.get(0).trade();
        // Without an execution time the entry day's bar contains prices from before the purchase: start a day later.
        Instant from = first.executionTime().isPresent() ? PositionGrouping.time(first) : PositionGrouping.dayStart(first).plusSeconds(86_400);
        Instant to = null;
        for (VirtualFill exit : exits) {
            // Real sales carry their day only; include that day's bar.
            if (exit.certainty() == VirtualFill.Certainty.FILLED) to = exit.time().plusSeconds(86_400);
        }
        BigDecimal quantity = buys.stream().map(Buy::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cost = buys.stream().map(Buy::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
        return ReplayMarket.excursion(bars, from, to, cost.divide(quantity, MathContext.DECIMAL64), List.of());
    }
}
