package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.trading.history.RunProgress;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Replays an entry strategy with its exits bar by bar. At the close of each bar the rules see
 * the series cut at that moment and the plan as it stood then; what they decide is executed on
 * the next bar at the earliest. Long positions only, one at a time: a signal while capital is
 * bound is counted as skipped and never opens a second position on the same money.
 *
 * <p>The replay can stop and continue: everything up to the progress it is handed is frozen, so
 * bars or news that arrive later never change an earlier decision.
 */
final class SignalReplay {
    static final String CAPITAL_BOUND = "CAPITAL_BOUND";
    static final String SIGNAL_DISPLACED = "SIGNAL_DISPLACED";
    static final String LONG_ONLY = "LONG_ONLY";
    static final String NO_CAPITAL = "NO_CAPITAL_SET";
    static final String EXECUTION_IN_PRODUCT = "EXECUTION_IN_PRODUCT";
    static final String PRODUCT_NOT_CHOSEN = "PRODUCT_NOT_CHOSEN";
    static final String TARGET_IN_UNDERLYING = "TARGET_IN_UNDERLYING";
    /** A position was bought inside the bar of the underlying that touched the product's barrier. */
    static final String ENTRY_IN_KNOCK_OUT_BAR = "ENTRY_IN_KNOCK_OUT_BAR";
    static final String FULL_INSTEAD_OF_PARTIAL = "FULL_INSTEAD_OF_PARTIAL";
    private static final int MISSED_MOVE_BARS = 20;
    private static final String ENTRY_SLOT = "entry";

    /**
     * @param bars     signal bars with warm-up before {@code from}
     * @param daily    daily bars for higher-level filters; empty when the signal bars are daily
     * @param plan     plan with all its versions; the replay cuts it at each decision
     * @param from     first moment a bar may start to be traded; {@code null} for the whole series
     * @param until    newest moment the run may see
     * @param finish   whether the run ends here: an order still waiting then counts as not executed
     * @param execution where orders fill when that is not the listing the signals come from; empty to trade the signal listing
     * @param accounting the currency the run counts in
     */
    record Input(RunSpec spec, Listing listing, BarSeries bars, Optional<BarSeries> daily, Optional<TradePlan> plan,
                 TradingCalendar calendar, Instant from, Instant until, boolean finish, Optional<Execution> execution, Accounting accounting) {
    }

    /**
     * The currency a run counts in. Prices, signals and limits stay as the venue quotes them; capital, results and
     * the comparison are in the currency of the capital.
     *
     * @param books     converts what is bought and sold
     * @param benchmark converts the prices of the signal listing for the comparison with buying and holding it
     * @param note      what the run says about its currency; {@code null} when there is nothing to say
     */
    record Accounting(Books books, Books benchmark, Finding note) {
    }

    /**
     * The product a run trades while its entry signals come from the underlying. Orders fill on
     * the product's own bars and pay the product's fees, and the exit rules read the product's
     * bars, because the entry price they compare with is the product's. A level of the underlying
     * never becomes a limit in the product.
     *
     * @param daily    the product's daily bars for exit rules that want them; empty when {@code bars} are daily
     * @param terms    the product's terms from its master data page, for its valuation date and barrier; empty when they are not known
     * @param planTerms terms the plan froze for this product, oldest first; a position keeps the ones known at its entry
     * @param underlyingIsSignal whether the data supply confirms that the signal listing is the product's underlying
     * @param fromPlan whether the plan named the product: then no entry happens before the plan did
     */
    record Execution(Listing listing, BarSeries bars, Optional<BarSeries> daily, boolean fromPlan, Optional<DerivativeTerms> terms,
                     List<FrozenTerms> planTerms, boolean underlyingIsSignal) {
        /** The terms as they were known at a moment: the newest the plan had frozen by then, else the master data page's. */
        DerivativeTerms termsAt(Instant at) {
            DerivativeTerms known = null;
            for (FrozenTerms frozen : planTerms) {
                if (at != null && !frozen.since().isAfter(at)) known = frozen.terms();
            }
            return known != null ? known : terms.orElse(null);
        }
    }

    /** Terms a plan version froze, with the moment that version was written. */
    record FrozenTerms(Instant since, DerivativeTerms terms) {
    }

    record Output(List<SimulatedTrade> trades, RunProgress progress, boolean cancelled) {
    }

    private final StrategyAnalysis strategies;
    private final ReplayMarket market;
    private final ProductLife life;

    SignalReplay(StrategyAnalysis strategies, ReplayMarket market, ProductLife life) {
        this.strategies = strategies;
        this.market = market;
        this.life = life;
    }

    Output run(Input in, List<SimulatedTrade> frozen, RunProgress previous, BooleanSupplier cancelled) {
        Session session = new Session(in, frozen, previous);
        BarSeries known = in.bars().until(in.until());
        List<Candle> candles = known.closedCandles();
        boolean stopped = false;
        for (int i = 0; i < candles.size(); i++) {
            Instant close = ReplayMarket.closeTime(known, i);
            if (session.asOf != null && !close.isAfter(session.asOf)) continue;
            Candle bar = candles.get(i);
            if (in.from() != null && bar.time().isBefore(in.from())) continue;
            if (cancelled.getAsBoolean()) {
                stopped = true;
                break;
            }
            session.settleIfDue(bar.time());
            session.fill(bar, close);
            session.knockOut(bar);
            session.decide(known.until(close), close);
            session.asOf = close;
            session.benchmark(bar);
        }
        if (!stopped) session.settleIfDue(in.until());
        return new Output(session.trades(in.finish() && !stopped), session.progress(), stopped);
    }

    /** The mutable state of one pass over the bars. */
    private final class Session {
        private final Input in;
        /** Currency or price unit of the prices the orders fill at. */
        private final String currency;
        private final Books books;
        /** Listing and bars the orders fill on: the product's, or the signal listing's own. */
        private final Listing traded;
        private final BarSeries tradedBars;
        private final List<Candle> tradedCandles;
        private final StrategySpec.PriceKind tradedKind;
        private final boolean fullInsteadOfPartial;
        private final List<SimulatedTrade> done = new ArrayList<>();
        private final Map<String, List<Observation>> observations = new LinkedHashMap<>();
        private final List<RunProgress.PendingOrder> pending = new ArrayList<>();
        private final Set<String> recorded = new LinkedHashSet<>();
        private final Map<String, Finding> findings = new LinkedHashMap<>();
        private TradeDraft open;
        private BigDecimal freeCapital;
        private BigDecimal benchmarkStart;
        private BigDecimal benchmark;
        private Instant asOf;
        private int sequence;

        Session(Input in, List<SimulatedTrade> frozen, RunProgress previous) {
            this.in = in;
            this.traded = in.execution().map(Execution::listing).orElse(in.listing());
            this.tradedBars = in.execution().map(execution -> execution.bars().until(in.until())).orElse(in.bars().until(in.until()));
            this.tradedCandles = tradedBars.closedCandles();
            // What kind of price the product's bars hold is not stated: they never count as a proven ask or bid.
            this.tradedKind = in.execution().isPresent() ? StrategySpec.PriceKind.LAST : in.spec().entry().priceKind();
            this.fullInsteadOfPartial = HistoryVariants.option(in.spec().variant(), "partial").filter("full"::equalsIgnoreCase).isPresent();
            this.currency = ReplayMarket.currency(traded);
            this.books = in.accounting().books();
            for (SimulatedTrade trade : frozen) {
                if (trade.outcome() == SimulatedTrade.Outcome.OPEN) open = TradeDraft.of(trade);
                else done.add(trade);
            }
            observations.putAll(previous.observations());
            pending.addAll(previous.pending());
            frozen.forEach(trade -> sequence = Math.max(sequence, number(trade.id())));
            pending.forEach(order -> sequence = Math.max(sequence, number(order.tradeId())));
            recorded.addAll(previous.recorded());
            previous.findings().forEach(finding -> findings.put(finding.code(), finding));
            asOf = previous.asOf();
            freeCapital = previous.asOf() != null ? previous.freeCapital()
                    : in.spec().initialCapital() == null ? null : in.spec().initialCapital().amount();
            if (in.spec().initialCapital() == null) {
                findings.put(NO_CAPITAL, Finding.info(NO_CAPITAL, "Ohne Anfangskapital rechnet der Lauf je Signal mit einem Stück."));
            }
            if (in.accounting().note() != null) findings.put(in.accounting().note().code(), in.accounting().note());
            if (in.execution().isPresent()) {
                findings.put(EXECUTION_IN_PRODUCT, Finding.info(EXECUTION_IN_PRODUCT, "Signale aus " + in.listing().id().value()
                        + ", Ausführung in " + traded.id().value() + " zu dessen Kursen und Gebühren."));
                if (tradedCandles.isEmpty()) {
                    findings.put(Finding.Codes.DATA_MISSING, Finding.warning(Finding.Codes.DATA_MISSING,
                            "Für das Produkt " + traded.id().value() + " liegen keine Kerzen vor: kein Signal kann ausgeführt werden."));
                }
            }
        }

        private static int number(String tradeId) {
            return Integer.parseInt(tradeId.substring(1));
        }

        private String nextId() {
            return String.format("T%04d", ++sequence);
        }

        // ── Orders waiting for this bar ─────────────────────────

        // ── The end of the product ──────────────────────────────

        /** Terms of the traded product as known at a moment; {@code null} when it has none or they are unknown. */
        private DerivativeTerms termsAt(Instant at) {
            return in.execution().map(execution -> execution.termsAt(at)).orElse(null);
        }

        /** A position keeps the terms that were known when it was bought; later corrections of the plan do not reach back. */
        private DerivativeTerms heldTerms() {
            return open == null ? null : termsAt(open.entryTime());
        }

        private boolean expiredOn(Instant at) {
            DerivativeTerms terms = termsAt(at);
            return terms != null && terms.valuationDate() != null && !in.calendar().dayOf(at).isBefore(terms.valuationDate());
        }

        private boolean knockedOutBefore() {
            return findings.containsKey(ProductLife.KNOCKED_OUT);
        }

        /**
         * A product still held after its valuation date is paid out by its terms. Orders that were
         * waiting for a price of it have nothing left to wait for.
         */
        void settleIfDue(Instant at) {
            DerivativeTerms now = termsAt(at);
            DerivativeTerms terms = open != null ? heldTerms() : now;
            if (now != null && ProductLife.due(now, at)) dropPurchases(Finding.info(ProductLife.PRODUCT_EXPIRED, "Bis zum Bewertungstag "
                    + now.valuationDate() + " gab es keinen Kurs des Produkts mehr: kein Einstieg."));
            if (open == null || terms == null || !ProductLife.due(terms, at)) return;
            settle(terms, at);
        }

        /** Purchases that still wait for a price of a product that has ended. */
        private void dropPurchases(Finding why) {
            for (RunProgress.PendingOrder order : List.copyOf(pending)) {
                if (order.side() != OrderDraft.Side.BUY) continue;
                pending.remove(order);
                TradeDraft unfilled = new TradeDraft(order.tradeId(), order.observation().isEmpty() ? null : new ObservationId(order.observation()),
                        in.plan().map(TradePlan::id).orElse(null));
                unfilled.note(why);
                done.add(unfilled.toTrade(tradedBars, asOf, books));
            }
        }

        private void settle(DerivativeTerms terms, Instant at) {
            TradeDraft held = open;
            pending.removeIf(order -> order.tradeId().equals(held.id));
            ProductLife.Settlement settlement = life.settle(held.id + "-X" + (held.exits.size() + 1), new InstrumentRef(traded.instrumentId(), "", "", ""), terms, held.openQuantity(), at, in.until(),
                    in.listing(), currency);
            settlement.notes().forEach(held::note);
            if (settlement.paid()) {
                sold(settlement.fill());
                return;
            }
            // Ended, but what it paid is not known: the position is neither a win nor a loss, and its capital is not handed back.
            held.exits.add(settlement.fill());
            held.note(Finding.warning(ProductLife.ENDED_UNVALUED, "Das Produkt ist am " + terms.valuationDate()
                    + " ausgelaufen, seine Auszahlung ist nicht belegt. Das gebundene Kapital wird im Lauf nicht wieder freigegeben."));
            done.add(held.toTrade(tradedBars, at, books));
            open = null;
        }

        /**
         * A knock-out product ends in the bar of the underlying that touches its barrier, whether a
         * position is held or not. From then on the product no longer exists for this run: the run
         * remembers it with its progress and buys nothing more.
         */
        void knockOut(Candle bar) {
            if (in.execution().isEmpty() || !in.execution().get().underlyingIsSignal() || knockedOutBefore()) return;
            // A position bought inside this very bar: whether the purchase or the touch came first is not known.
            boolean boughtInBar = open != null && open.entryTime() != null && bar.time().isBefore(open.entryTime());
            boolean held = open != null && !boughtInBar;
            DerivativeTerms terms = open != null ? heldTerms() : termsAt(bar.time());
            Optional<VirtualFill> ended = ProductLife.knockedOut(held ? open.id + "-X" + (open.exits.size() + 1) : "", terms, bar,
                    held ? open.openQuantity() : BigDecimal.ZERO, currency);
            if (ended.isEmpty()) return;
            Finding touch = ended.get().findings().get(0);
            findings.put(ProductLife.KNOCKED_OUT, Finding.warning(ProductLife.KNOCKED_OUT, "Am " + in.calendar().dayOf(bar.time())
                    + " berührte der Basiswert die Barriere " + terms.barrier().toPlainString() + ": das Produkt endet, der Lauf kauft es nicht mehr."));
            dropPurchases(Finding.info(ProductLife.KNOCKED_OUT, "Das Produkt endete an seiner Barriere, bevor die Order einen Kurs fand: kein Einstieg."));
            if (open == null) return;
            TradeDraft position = open;
            pending.removeIf(order -> order.tradeId().equals(position.id));
            position.note(touch);
            if (boughtInBar) {
                // Either the product was already gone when the order would have filled, or it ended right after: no
                // result is claimed for either, and the capital is not handed back.
                String why = "Der Einstieg fällt in die Kerze des Basiswerts, in der die Barriere " + terms.barrier().toPlainString()
                        + " berührt wurde; ob der Kauf vor oder nach der Berührung lag, ist nicht belegt.";
                position.exits.add(new VirtualFill(position.id + "-X" + (position.exits.size() + 1), OrderDraft.Side.SELL, OrderIntent.PRODUCT_TERMINATION,
                        VirtualFill.Certainty.INDETERMINATE, position.openQuantity(), null, null, null,
                        List.of(Finding.warning(Finding.Codes.FILL_INDETERMINATE, why + " Der Ausgang bleibt unbestimmt."))));
                position.note(Finding.warning(ENTRY_IN_KNOCK_OUT_BAR, why));
                position.note(Finding.warning(ProductLife.ENDED_UNVALUED, "Das Produkt endete an seiner Barriere, der Ausgang dieser Position ist nicht belegt. "
                        + "Das gebundene Kapital wird im Lauf nicht wieder freigegeben."));
                done.add(position.toTrade(tradedBars, bar.time().plus(BarSeries.nominal(in.bars().period())), books));
                open = null;
                return;
            }
            sold(ended.get());
        }

        /**
         * @param bar   signal bar that just finished
         * @param close moment it finished
         */
        void fill(Candle bar, Instant close) {
            for (RunProgress.PendingOrder order : List.copyOf(pending)) {
                if (!pending.contains(order)) continue;
                if (order.limit() != null && order.side() == OrderDraft.Side.SELL) {
                    if (in.execution().isPresent()) reachTarget(order, bar, close);
                    else fillLimit(order, bar);
                    continue;
                }
                Candle price = in.execution().isPresent() ? productBar(order.createdAt(), close) : bar;
                // No product price within this bar: the order keeps waiting for the next one.
                if (price == null) continue;
                if (order.side() == OrderDraft.Side.BUY) fillEntry(order, price, bar);
                else fillSale(order, price);
            }
        }

        /** The product's first bar that began after the order was placed and before the signal bar finished. */
        private Candle productBar(Instant placed, Instant before) {
            for (Candle candle : tradedCandles) {
                if (placed != null && candle.time().isBefore(placed)) continue;
                return candle.time().isBefore(before) ? candle : null;
            }
            return null;
        }

        /**
         * A target is a level of the underlying. Once a bar of the underlying has reached it, the
         * product is sold at its next price; the level itself is no limit in the product.
         */
        private void reachTarget(RunProgress.PendingOrder order, Candle bar, Instant close) {
            if (open == null || !open.id.equals(order.tradeId())) {
                pending.remove(order);
                return;
            }
            if (bar.high().compareTo(order.limit()) < 0) return;
            pending.remove(order);
            pending.removeIf(other -> other.tradeId().equals(order.tradeId()) && other.side() == OrderDraft.Side.SELL && other.limit() == null);
            open.note(Finding.info(TARGET_IN_UNDERLYING, "Ziel " + order.limit().toPlainString() + " im Basiswert erreicht (Kerzenhoch "
                    + bar.high().toPlainString() + "); verkauft wird das Produkt zu seinem nächsten Kurs."));
            pending.add(new RunProgress.PendingOrder(order.tradeId(), OrderDraft.Side.SELL, order.intent(), order.quantity(), null, close, order.observation()));
        }

        /**
         * @param bar    bar the order fills on
         * @param signal bar of the signal series that covers the same time
         */
        private void fillEntry(RunProgress.PendingOrder order, Candle bar, Candle signal) {
            pending.remove(order);
            TradeDraft draft = new TradeDraft(order.tradeId(), order.observation().isEmpty() ? null : new ObservationId(order.observation()),
                    in.plan().map(TradePlan::id).orElse(null));
            if (knockedOutBefore()) {
                draft.note(Finding.info(ProductLife.KNOCKED_OUT, "Das Produkt endete zuvor an seiner Barriere: kein Einstieg."));
                done.add(draft.toTrade(tradedBars, asOf, books));
                return;
            }
            if (expiredOn(bar.time())) {
                draft.note(Finding.info(ProductLife.PRODUCT_EXPIRED, "Der nächste Kurs des Produkts liegt am oder nach dem Bewertungstag "
                        + termsAt(bar.time()).valuationDate() + ": kein Einstieg."));
                done.add(draft.toTrade(tradedBars, asOf, books));
                return;
            }
            if (in.bars().gaps() || tradedBars.gaps()) {
                draft.entries.add(new VirtualFill(order.tradeId() + "-E1", OrderDraft.Side.BUY, OrderIntent.ENTRY, VirtualFill.Certainty.INDETERMINATE,
                        null, null, null, null, List.of(Finding.warning(Finding.Codes.FILL_INDETERMINATE,
                        "Die Kursreihe hat bekannte Lücken: der Einstieg ist nicht belegt."))));
                done.add(draft.toTrade(tradedBars, asOf, books));
                return;
            }
            VirtualFill probe = ReplayMarket.atOpen("", OrderDraft.Side.BUY, OrderIntent.ENTRY, BigDecimal.ONE, bar, tradedKind,
                    in.spec().slippagePercent(), null);
            BigDecimal quantity = BigDecimal.ONE;
            if (freeCapital != null) {
                quantity = freeCapital.divide(books.price(probe.price(), bar.time()), 0, RoundingMode.DOWN);
                // The fee must fit into the budget as well; a fee may step with the volume, so check again after each cut.
                while (quantity.signum() > 0) {
                    BigDecimal fee = market.fee(traded, OrderDraft.Side.BUY, false, quantity, probe.price(), bar.time())
                            .total().map(Money::amount).orElse(BigDecimal.ZERO);
                    if (books.value(quantity.multiply(probe.price()), bar.time()).add(books.value(fee, bar.time())).compareTo(freeCapital) <= 0) break;
                    quantity = quantity.subtract(BigDecimal.ONE);
                }
            }
            if (quantity.signum() <= 0) {
                draft.note(Finding.info(CAPITAL_BOUND, "Das freie Kapital reicht für kein Stück zum Kurs " + probe.price().toPlainString() + "."));
                done.add(draft.toTrade(tradedBars, asOf, books));
                return;
            }
            FeeQuote fee = market.fee(traded, OrderDraft.Side.BUY, false, quantity, probe.price(), bar.time());
            draft.entries.add(ReplayMarket.atOpen(order.tradeId() + "-E1", OrderDraft.Side.BUY, OrderIntent.ENTRY, quantity, bar,
                    tradedKind, in.spec().slippagePercent(), fee));
            if (freeCapital != null) freeCapital = freeCapital.subtract(books.stake(draft.entries));
            DerivativeTerms terms = termsAt(bar.time());
            if (terms != null && terms.valuationDate() != null) draft.note(ProductLife.term(terms, in.calendar().dayOf(bar.time()), null));
            open = draft;
            // A buy order carries the target its signal fixed; it becomes a resting sale once the position exists.
            BigDecimal target = order.limit();
            // The target is a level of the signal series: it is compared with that series' price, not with the product's.
            BigDecimal reference = in.execution().isPresent() ? signal.open() : probe.price();
            if (target != null && target.compareTo(reference) > 0) {
                pending.add(new RunProgress.PendingOrder(draft.id, OrderDraft.Side.SELL, OrderIntent.PROFIT_TARGET, quantity, target, bar.time(), order.observation()));
            }
        }

        private void fillSale(RunProgress.PendingOrder order, Candle bar) {
            if (open == null || !open.id.equals(order.tradeId())) {
                pending.remove(order);
                return;
            }
            pending.remove(order);
            BigDecimal quantity = order.quantity().min(open.openQuantity());
            if (quantity.signum() <= 0) return;
            VirtualFill probe = ReplayMarket.atOpen("", OrderDraft.Side.SELL, order.intent(), quantity, bar, tradedKind,
                    in.spec().slippagePercent(), null);
            FeeQuote fee = market.fee(traded, OrderDraft.Side.SELL, false, quantity, probe.price(), bar.time());
            sold(ReplayMarket.atOpen(open.id + "-X" + (open.exits.size() + 1), OrderDraft.Side.SELL, order.intent(), quantity, bar,
                    tradedKind, in.spec().slippagePercent(), fee));
        }

        private void fillLimit(RunProgress.PendingOrder order, Candle bar) {
            if (open == null || !open.id.equals(order.tradeId())) {
                pending.remove(order);
                return;
            }
            BigDecimal quantity = order.quantity().min(open.openQuantity());
            ReplayMarket.LimitTouch touch = ReplayMarket.touch(bar, order.limit(), in.spec().entry().priceKind());
            if (touch == ReplayMarket.LimitTouch.NOT_REACHED || quantity.signum() <= 0) return;
            BigDecimal price = bar.open().max(order.limit());
            FeeQuote fee = market.fee(in.listing(), OrderDraft.Side.SELL, true, quantity, price, bar.time());
            if (touch == ReplayMarket.LimitTouch.PROVEN) {
                pending.remove(order);
                sold(new VirtualFill(open.id + "-X" + (open.exits.size() + 1), OrderDraft.Side.SELL, order.intent(), VirtualFill.Certainty.FILLED,
                        quantity, price, bar.time(), fee, List.of()));
                return;
            }
            if (open.limitUnproven()) return;
            // The bar's high lies above the limit, but no executable bid is proven: neither filled nor missed.
            open.exits.add(new VirtualFill(open.id + "-X" + (open.exits.size() + 1), OrderDraft.Side.SELL, order.intent(),
                    VirtualFill.Certainty.INDETERMINATE, quantity, null, null, fee, List.of(Finding.warning(Finding.Codes.FILL_INDETERMINATE,
                    "Kerzenhoch " + bar.high().toPlainString() + " über dem Limit " + order.limit().toPlainString()
                            + ", aber kein ausführbares Geldvolumen belegt. Weitergerechnet wird ohne Ausführung."))));
            Optional<BigDecimal> soFar = books.net(open.entries, open.exits);
            Optional<BigDecimal> limitFee = fee.total().map(Money::amount);
            if (soFar.isPresent() && limitFee.isPresent()) {
                open.favourable = soFar.get().add(books.value(quantity.multiply(order.limit()), bar.time())).subtract(books.value(limitFee.get(), bar.time()));
            }
        }

        private void sold(VirtualFill fill) {
            open.exits.add(fill);
            if (freeCapital != null) {
                freeCapital = freeCapital.add(books.volume(List.of(fill))).subtract(books.fees(List.of(fill)).orElse(BigDecimal.ZERO));
            }
            if (open.closed()) {
                TradeDraft closed = open;
                pending.removeIf(order -> order.tradeId().equals(closed.id));
                done.add(closed.toTrade(tradedBars, fill.time(), books));
                open = null;
            }
        }

        // ── Decisions at the close of a bar ─────────────────────

        void decide(BarSeries known, Instant close) {
            Optional<TradePlan> plan = in.plan().flatMap(full -> cut(full, close));
            Optional<BarSeries> daily = in.daily().map(series -> series.until(close));
            decideEntry(known, daily, plan, close);
            if (open != null && pending.stream().noneMatch(order -> order.side() == OrderDraft.Side.SELL && order.limit() == null)) {
                decideExit(known, daily, plan, close);
            }
        }

        private void decideEntry(BarSeries known, Optional<BarSeries> daily, Optional<TradePlan> plan, Instant close) {
            StrategySpec spec = in.spec().entry();
            StrategyEvaluation evaluation = strategies.evaluate(spec, new StrategyContext(known, daily, plan, Optional.empty(),
                    observations.getOrDefault(ENTRY_SLOT, List.of()), in.calendar(), close));
            observations.put(ENTRY_SLOT, evaluation.observations());
            evaluation.findings().stream().filter(Finding::blocks).forEach(finding -> findings.putIfAbsent(finding.code(), finding));
            for (StrategySignal signal : evaluation.signals()) {
                if (signal.type() != StrategySignal.Type.ENTRY || !recorded.add(signal.observation().value())) continue;
                Finding refusal = refusal(signal, plan, close);
                if (refusal == null) {
                    String id = nextId();
                    pending.add(new RunProgress.PendingOrder(id, OrderDraft.Side.BUY, OrderIntent.ENTRY, null, signal.target(), close, signal.observation().value()));
                    continue;
                }
                TradeDraft skipped = new TradeDraft(nextId(), signal.observation(), plan.map(TradePlan::id).orElse(null));
                skipped.note(refusal);
                done.add(withMissedMove(skipped.toTrade(in.bars(), close, books), close, signal.referencePrice()));
            }
            for (Observation observation : evaluation.observations()) {
                boolean ended = observation.state() == Observation.State.EXPIRED || observation.state() == Observation.State.DISCARDED;
                if (!ended || !recorded.add(observation.id().value())) continue;
                TradeDraft missed = new TradeDraft(nextId(), observation.id(), plan.map(TradePlan::id).orElse(null));
                missed.note(Finding.info("SIGNAL_NOT_CONFIRMED", observation.state() == Observation.State.EXPIRED
                        ? "Beobachtung ohne Bestätigung abgelaufen." : "Beobachtung verworfen."));
                done.add(withMissedMove(missed.toTrade(in.bars(), close, books), close, null));
            }
        }

        /** Why a confirmed entry signal opens no position; {@code null} when it may. */
        private Finding refusal(StrategySignal signal, Optional<TradePlan> plan, Instant close) {
            if (signal.direction() == Direction.SHORT) {
                return Finding.info(LONG_ONLY, "Die Simulation handelt nur Long-Positionen; das Short-Signal wurde nicht ausgeführt.");
            }
            if (open != null || pending.stream().anyMatch(order -> order.side() == OrderDraft.Side.BUY)) {
                return Finding.info(CAPITAL_BOUND, "Signal während einer offenen Position: das Kapital ist gebunden, kein zweiter Einstieg.");
            }
            Optional<PlanVersion> version = plan.map(TradePlan::current);
            if (knockedOutBefore()) {
                return Finding.info(ProductLife.KNOCKED_OUT, "Das Produkt endete zuvor an seiner Barriere: kein Einstieg.");
            }
            if (expiredOn(close)) {
                return Finding.info(ProductLife.PRODUCT_EXPIRED, "Das Produkt ist zum Signalzeitpunkt am oder nach seinem Bewertungstag "
                        + termsAt(close).valuationDate() + ": kein Einstieg.");
            }
            if (in.execution().filter(Execution::fromPlan).isPresent() && version.flatMap(PlanVersion::product).isEmpty()) {
                return Finding.info(PRODUCT_NOT_CHOSEN, "Zum Signalzeitpunkt nennt der Handelsplan noch kein Produkt: kein Einstieg.");
            }
            if (version.isPresent() && version.get().state() != ThesisState.ACTIVE) {
                return Finding.info(Finding.Codes.THESIS_REFUTED, "These zum Signalzeitpunkt " + version.get().state().label() + ": kein Einstieg.");
            }
            if (version.isPresent() && version.get().thesis().deadline() != null
                    && in.calendar().dayOf(close).isAfter(version.get().thesis().deadline())) {
                return Finding.info(Finding.Codes.DEADLINE_PASSED, "Frist der These abgelaufen: kein Einstieg.");
            }
            return null;
        }

        private void decideExit(BarSeries known, Optional<BarSeries> daily, Optional<TradePlan> plan, Instant close) {
            // Exit rules read the bars of what is held, so their levels refer to the same prices as the entry.
            BarSeries held = in.execution().isPresent() ? tradedBars.until(close) : known;
            Optional<BarSeries> heldDaily = in.execution().isPresent() ? in.execution().get().daily().map(series -> series.until(close)) : daily;
            StrategyContext.Position position = new StrategyContext.Position(open.entryTime(), open.averageEntry(), open.openQuantity(), open.stake());
            StrategySignal chosen = null;
            List<StrategySignal> others = new ArrayList<>();
            List<StrategySpec> exits = in.spec().exits();
            for (int k = 0; k < exits.size(); k++) {
                String slot = "exit" + k + ':' + open.id;
                StrategyEvaluation evaluation = strategies.evaluate(exits.get(k), new StrategyContext(held, heldDaily, plan, Optional.of(position),
                        observations.getOrDefault(slot, List.of()), in.calendar(), close));
                observations.put(slot, evaluation.observations());
                for (StrategySignal signal : evaluation.signals()) {
                    if (!recorded.add(open.id + '/' + signal.observation().value())) continue;
                    if (signal.type() == StrategySignal.Type.WARNING || signal.intent() == null || !signal.intent().sells()) {
                        open.note(Finding.info("EXIT_WARNING", signal.strategyId() + ": Warnung ohne Verkauf."));
                    } else if (chosen == null || signal.intent().priority() < chosen.intent().priority()) {
                        if (chosen != null) others.add(chosen);
                        chosen = signal;
                    } else {
                        others.add(signal);
                    }
                }
            }
            if (chosen == null) return;
            for (StrategySignal other : others) {
                open.note(Finding.info(SIGNAL_DISPLACED, other.intent().label() + " (" + other.strategyId() + ") tritt hinter "
                        + chosen.intent().label() + " zurück: höchstens eine Verkaufsabsicht für dieselben Stücke."));
            }
            BigDecimal quantity = open.openQuantity();
            if (chosen.intent() == OrderIntent.PARTIAL_PROFIT && !open.partialTaken()) {
                if (fullInsteadOfPartial) {
                    open.note(Finding.info(FULL_INSTEAD_OF_PARTIAL, "Variante: das Teilgewinnsignal verkauft die ganze Position."));
                } else {
                    ReplayMarket.Partial partial = market.partial(traded, open.lots(), quantity, fraction(chosen), lastPrice(close), lowestSince(open.entryTime(), close), close);
                    if (partial.note() != null) open.note(partial.note());
                    // No split keeps both sales above the tariff's volume: nothing is sold on this signal, the position stays.
                    if (partial.quantity() == null) return;
                    quantity = partial.quantity();
                }
            }
            pending.add(new RunProgress.PendingOrder(open.id, OrderDraft.Side.SELL, chosen.intent(), quantity, null, close, chosen.observation().value()));
        }

        /** Share of the position a partial profit rule sells, in percent: its own parameter, else its default, else half. */
        private BigDecimal fraction(StrategySignal signal) {
            BigDecimal fifty = BigDecimal.valueOf(50);
            for (StrategySpec exit : in.spec().exits()) {
                if (!exit.strategyId().equals(signal.strategyId())) continue;
                BigDecimal own = exit.parameters().get("fractionPercent");
                if (own == null) own = strategies.defaults(exit.strategyId()).map(spec -> spec.parameters().get("fractionPercent")).orElse(null);
                return own == null || own.signum() <= 0 ? fifty : own.min(BigDecimal.valueOf(100));
            }
            return fifty;
        }

        /** Newest close of the traded series that was known at a moment. */
        private BigDecimal lastPrice(Instant at) {
            BigDecimal price = null;
            for (Candle candle : tradedBars.until(at).closedCandles()) price = candle.close();
            return price;
        }

        /** Lowest low of the traded series between the entry and a moment: the stress price of the remainder. */
        private BigDecimal lowestSince(Instant entry, Instant at) {
            BigDecimal low = null;
            for (Candle candle : tradedBars.until(at).closedCandles()) {
                if (entry != null && candle.time().isBefore(entry)) continue;
                low = low == null ? candle.low() : low.min(candle.low());
            }
            return low;
        }

        /** The plan as it was known at a moment: later versions and their news do not exist yet. */
        private Optional<TradePlan> cut(TradePlan plan, Instant at) {
            List<PlanVersion> versions = plan.versions().stream().filter(version -> !version.createdAt().isAfter(at)).toList();
            return versions.isEmpty() ? Optional.empty()
                    : Optional.of(new TradePlan(plan.id(), plan.underlying(), plan.underlyingInstrument(), plan.mode(), plan.openedFrom(), versions));
        }

        /** The move a skipped signal would have had: highest high of the following bars against the price at the skip. */
        private SimulatedTrade withMissedMove(SimulatedTrade trade, Instant from, BigDecimal reference) {
            BigDecimal start = reference;
            BigDecimal high = null;
            int seen = 0;
            for (Candle candle : in.bars().until(in.until()).closedCandles()) {
                if (candle.time().isBefore(from)) {
                    if (reference == null) start = candle.close();
                    continue;
                }
                if (seen++ >= MISSED_MOVE_BARS) break;
                high = high == null ? candle.high() : high.max(candle.high());
            }
            Optional<BigDecimal> missed = high == null || start == null || start.signum() <= 0 ? Optional.empty()
                    : Optional.of(ReplayMarket.percent(high, start));
            return new SimulatedTrade(trade.id(), trade.observation(), trade.planId(), trade.outcome(), trade.entries(), trade.exits(),
                    trade.result(), trade.conservative(), trade.favourable(), trade.maxAdversePercent(), trade.maxFavourablePercent(),
                    missed, trade.findings());
        }

        // ── Results ─────────────────────────────────────────────

        void benchmark(Candle bar) {
            if (!"buy-and-hold".equals(in.spec().benchmark()) || in.spec().initialCapital() == null) return;
            if (benchmarkStart == null) benchmarkStart = firstOpen();
            if (benchmarkStart == null || benchmarkStart.signum() <= 0) return;
            BigDecimal capital = in.spec().initialCapital().amount();
            BigDecimal worth = in.accounting().benchmark().price(bar.close(), bar.time());
            benchmark = capital.multiply(worth).divide(benchmarkStart, 2, RoundingMode.HALF_UP).subtract(capital);
        }

        private BigDecimal firstOpen() {
            for (Candle candle : in.bars().closedCandles()) {
                if (in.from() == null || !candle.time().isBefore(in.from())) return in.accounting().benchmark().price(candle.open(), candle.time());
            }
            return null;
        }

        List<SimulatedTrade> trades(boolean finished) {
            BarSeries known = tradedBars;
            List<SimulatedTrade> all = new ArrayList<>(done);
            if (open != null) {
                TradeDraft shown = open;
                if (finished && pending.stream().anyMatch(order -> order.side() == OrderDraft.Side.SELL && order.limit() == null
                        && order.tradeId().equals(shown.id))) {
                    shown.note(Finding.info(ReplayMarket.NO_FOLLOWING_PRICE, "Nach dem Verkaufssignal liegt bis zum Ende des Laufs kein Kurs vor: die Position bleibt offen."));
                }
                all.add(open.toTrade(known, asOf, books));
            }
            if (finished) {
                // An entry that found no later bar was never executed; it stays visible as a skipped signal.
                for (RunProgress.PendingOrder order : List.copyOf(pending)) {
                    if (order.side() != OrderDraft.Side.BUY) continue;
                    pending.remove(order);
                    TradeDraft unfilled = new TradeDraft(order.tradeId(), order.observation().isEmpty() ? null : new ObservationId(order.observation()),
                            in.plan().map(TradePlan::id).orElse(null));
                    unfilled.note(Finding.info(ReplayMarket.NO_FOLLOWING_PRICE, "Nach der Bestätigung liegt bis zum Ende des Laufs kein Kurs vor: kein Einstieg."));
                    all.add(unfilled.toTrade(known, asOf, books));
                }
            }
            all.sort(java.util.Comparator.comparing(SimulatedTrade::id));
            return all;
        }

        /** How much of all results so far the prices made and how much the exchange rate. */
        private Optional<Finding> effect() {
            SplitSum sum = new SplitSum(books.currency());
            for (SimulatedTrade trade : done) {
                trade.result().ifPresent(result -> sum.add(result.amount(), books.foreign(), books.split(trade.entries(), trade.exits())));
            }
            return sum.whole();
        }

        RunProgress progress() {
            effect().ifPresent(line -> findings.put(line.code(), line));
            return new RunProgress(asOf, freeCapital, observations, pending, new ArrayList<>(recorded), new ArrayList<>(findings.values()), benchmark);
        }
    }
}
