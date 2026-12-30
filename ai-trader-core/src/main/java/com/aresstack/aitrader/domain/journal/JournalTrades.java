package com.aresstack.aitrader.domain.journal;

import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns executions into trades: account by account and paper by paper, from the first piece until none is left. The oldest
 * pieces are sold first.
 *
 * @param trades    the latest first
 * @param unmatched sales whose purchase nobody knows, e.g. because it lies before the first import; they are in no trade
 */
public record JournalTrades(List<JournalTrade> trades, List<JournalExecution> unmatched) {
    /** The days of the journal are those of the exchanges in Germany. */
    public static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    public JournalTrades {
        trades = List.copyOf(trades);
        unmatched = List.copyOf(unmatched);
    }

    private static final class Paper {
        private final String book;
        private InstrumentRef instrument;
        private final List<JournalExecution> executions = new ArrayList<>();

        private Paper(String book, InstrumentRef instrument) {
            this.book = book;
            this.instrument = instrument;
        }
    }

    public static JournalTrades of(Collection<JournalExecution> executions) {
        List<Paper> papers = new ArrayList<>();
        for (JournalExecution execution : executions) {
            Paper paper = papers.stream().filter(known -> known.book.equals(execution.book()) && known.instrument.sameInstrument(execution.instrument()))
                    .findFirst().orElse(null);
            if (paper == null) papers.add(paper = new Paper(execution.book(), execution.instrument()));
            paper.instrument = fuller(paper.instrument, execution.instrument());
            paper.executions.add(execution);
        }
        List<JournalTrade> trades = new ArrayList<>();
        List<JournalExecution> unmatched = new ArrayList<>();
        for (Paper paper : papers) follow(paper, trades, unmatched);
        trades.sort(Comparator.comparing((JournalTrade trade) -> trade.last().time()).reversed().thenComparing(JournalTrade::id));
        return new JournalTrades(trades, unmatched);
    }

    private static InstrumentRef fuller(InstrumentRef one, InstrumentRef other) {
        return new InstrumentRef(first(one.instrumentId(), other.instrumentId()), first(one.wkn(), other.wkn()), first(one.isin(), other.isin()),
                first(one.name(), other.name()));
    }

    private static String first(String one, String other) {
        return one.isEmpty() ? other : one;
    }

    private static LocalDate day(JournalExecution execution) {
        return LocalDate.ofInstant(execution.time(), ZONE);
    }

    /** By day; within a day by time when both have one, else purchases first, because nothing can be sold before. */
    private static List<JournalExecution> inOrder(List<JournalExecution> executions) {
        Map<LocalDate, List<JournalExecution>> days = new java.util.TreeMap<>();
        executions.forEach(execution -> days.computeIfAbsent(day(execution), key -> new ArrayList<>()).add(execution));
        List<JournalExecution> all = new ArrayList<>();
        for (List<JournalExecution> day : days.values()) {
            boolean timed = day.stream().allMatch(JournalExecution::timeKnown);
            day.sort(timed ? Comparator.comparing(JournalExecution::time) : Comparator.comparing((JournalExecution execution) -> !execution.purchase()));
            all.addAll(day);
        }
        return all;
    }

    private static void follow(Paper paper, List<JournalTrade> trades, List<JournalExecution> unmatched) {
        Map<String, Integer> rounds = new LinkedHashMap<>();
        FifoLots lots = new FifoLots();
        List<JournalExecution> round = new ArrayList<>();
        BigDecimal result = BigDecimal.ZERO, cost = BigDecimal.ZERO;
        boolean valued = true;
        for (JournalExecution execution : inOrder(paper.executions)) {
            if (execution.quantity().signum() <= 0) continue;
            BigDecimal fee = execution.fee() == null ? BigDecimal.ZERO : execution.fee();
            if (execution.purchase()) {
                valued &= execution.euros() != null;
                lots.buy(execution.id(), execution.time(), execution.quantity(), execution.euros() == null ? BigDecimal.ZERO : execution.euros().add(fee));
                round.add(execution);
                continue;
            }
            BigDecimal pieces = execution.quantity().min(lots.openQuantity());
            if (pieces.compareTo(execution.quantity()) < 0) unmatched.add(execution);
            if (pieces.signum() == 0) continue;
            // Of a sale with more pieces than are known, only the known ones belong to this trade.
            BigDecimal share = pieces.divide(execution.quantity(), MathContext.DECIMAL64);
            JournalExecution sale = share.compareTo(BigDecimal.ONE) == 0 ? execution : part(execution, pieces, share);
            BigDecimal basis = lots.sell(execution.id(), pieces).costBasis();
            valued &= sale.euros() != null;
            if (valued) {
                cost = cost.add(basis);
                result = result.add(sale.euros()).subtract(sale.fee() == null ? BigDecimal.ZERO : sale.fee()).subtract(basis);
            }
            round.add(sale);
            if (!lots.isEmpty()) continue;
            trades.add(trade(paper, rounds, round, BigDecimal.ZERO, valued ? result : null, valued ? cost : null));
            round = new ArrayList<>();
            result = cost = BigDecimal.ZERO;
            valued = true;
        }
        if (round.isEmpty()) return;
        boolean sold = valued && round.stream().anyMatch(execution -> !execution.purchase());
        trades.add(trade(paper, rounds, round, lots.openQuantity(), sold ? result : null, sold ? cost : null));
    }

    private static JournalExecution part(JournalExecution whole, BigDecimal pieces, BigDecimal share) {
        return new JournalExecution(whole.id(), whole.book(), whole.instrument(), whole.product(), whole.kind(), whole.time(), whole.timeKnown(), pieces,
                whole.price(), whole.currency(), whole.euros() == null ? null : whole.euros().multiply(share), whole.fee() == null ? null : whole.fee().multiply(share),
                whole.origin(), whole.stop(), whole.target());
    }

    private static JournalTrade trade(Paper paper, Map<String, Integer> rounds, List<JournalExecution> round, BigDecimal open, BigDecimal result, BigDecimal cost) {
        JournalExecution first = round.getFirst();
        String key = first(paper.instrument.wkn(), first(paper.instrument.isin(), paper.instrument.instrumentId()));
        String id = paper.book + "/" + key + "/" + day(first);
        int number = rounds.merge(id, 1, Integer::sum);
        JournalProduct product = round.stream().map(JournalExecution::product).filter(kind -> kind != JournalProduct.OTHER).findFirst().orElse(JournalProduct.OTHER);
        BigDecimal stop = round.stream().map(JournalExecution::stop).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        BigDecimal target = round.stream().map(JournalExecution::target).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        return new JournalTrade(number == 1 ? id : id + "/" + number, paper.book, paper.instrument, product, round, open, cents(result), cents(cost),
                JournalNote.EMPTY.planned(stop, target));
    }

    private static BigDecimal cents(BigDecimal amount) {
        return amount == null ? null : amount.setScale(2, RoundingMode.HALF_UP);
    }
}
