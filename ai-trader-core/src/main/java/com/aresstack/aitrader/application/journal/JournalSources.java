package com.aresstack.aitrader.application.journal;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.search.HitKind;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalExecution.Kind;
import com.aresstack.aitrader.domain.journal.JournalProduct;
import com.aresstack.aitrader.domain.journal.JournalTrades;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Reads executions out of the practice accounts, the orders of the bank and its files, all in the form of the journal. */
public final class JournalSources {
    /** What an execution at the bank costs; empty when the tariff does not tell. */
    public interface BankFees {
        Optional<BigDecimal> euros(BrokerOrder order, Instrument instrument, OrderExecution execution, int number);
    }

    private JournalSources() {
    }

    public static JournalProduct product(Instrument instrument, ProductType known) {
        String group = ProductType.tariffGroupOf(known, instrument == null ? "" : instrument.type());
        if (group.equals("WARRANT")) return JournalProduct.WARRANT;
        if (group.equals("CERTIFICATE")) return JournalProduct.CERTIFICATE;
        if (group.equals("SHARE")) return JournalProduct.SHARE;
        if (instrument == null) return JournalProduct.OTHER;
        return switch (HitKind.of(instrument)) {
            case SHARE -> JournalProduct.SHARE;
            case PRODUCT -> JournalProduct.CERTIFICATE;
            case FUND -> JournalProduct.FUND;
            default -> JournalProduct.OTHER;
        };
    }

    // ── Practice ────────────────────────────────────────────────

    /** The book of a practice account; one that was started over is another book. Empty for an account that is gone. */
    public static Optional<JournalBook> practiceBook(PracticeBroker broker, AccountId account) {
        return broker.bookings(account).stream().findFirst().map(start -> new JournalBook(account.value() + "@" + start.time().getEpochSecond(),
                broker.name(account), true, false));
    }

    public static List<JournalExecution> practice(PracticeBroker broker, AccountId account) {
        String book = practiceBook(broker, account).map(JournalBook::id).orElse(account.value());
        List<PracticeBooking> bookings = broker.bookings(account);
        List<PracticeOrder> all = broker.practiceOrders(account);
        Map<String, PracticeOrder> orders = all.stream().collect(Collectors.toMap(PracticeOrder::id, Function.identity(), (one, other) -> one));
        List<JournalExecution> executions = new ArrayList<>();
        for (PracticeBooking booking : bookings) {
            if (booking.kind() != PracticeBooking.Kind.BUY && !booking.kind().removesPieces()) continue;
            boolean purchase = booking.kind() == PracticeBooking.Kind.BUY;
            PracticeInstrument known = broker.instrument(account, booking.instrumentId()).orElse(null);
            Instrument instrument = known == null ? null : known.instrument();
            PracticeOrder order = orders.get(booking.orderId());
            PracticeOrder exit = purchase ? exit(booking, bookings, all) : null;
            BigDecimal factor = known == null ? BigDecimal.ONE : known.factor();
            executions.add(new JournalExecution(booking.id(), book, instrument == null ? new InstrumentRef(booking.instrumentId(), "", "", "") : InstrumentRef.of(instrument),
                    product(instrument, known == null || known.terms() == null ? null : known.terms().type()), kind(booking, order), booking.time(), true, booking.quantity(),
                    times(booking.price(), factor), booking.currency(), purchase ? booking.cash().negate().subtract(booking.fee()) : booking.cash().add(booking.fee()), booking.fee(),
                    order == null ? "" : order.origin(), exit == null ? null : times(exit.terms().stop() == null ? exit.trailingStop() : exit.terms().stop(), factor),
                    exit == null ? null : times(exit.terms().limit(), factor)));
        }
        return executions;
    }

    private static BigDecimal times(BigDecimal price, BigDecimal factor) {
        return price == null || factor.compareTo(BigDecimal.ONE) == 0 ? price : price.multiply(factor);
    }

    /** The sale planned with a purchase: the order that waited for it, else one with a stop set while the pieces were held. */
    private static PracticeOrder exit(PracticeBooking purchase, List<PracticeBooking> bookings, List<PracticeOrder> orders) {
        for (PracticeOrder order : orders) if (!order.parentId().isEmpty() && order.parentId().equals(purchase.orderId())) return order;
        Instant sold = bookings.stream().filter(booking -> booking.kind().removesPieces() && booking.instrumentId().equals(purchase.instrumentId())
                && booking.time().isAfter(purchase.time())).map(PracticeBooking::time).findFirst().orElse(Instant.MAX);
        return orders.stream().filter(order -> order.terms().side() == OrderDraft.Side.SELL && order.terms().listing().instrumentId().equals(purchase.instrumentId())
                && (order.terms().stop() != null || order.trailingStop() != null) && !order.created().isBefore(purchase.time())
                && order.created().isBefore(sold)).findFirst().orElse(null);
    }

    private static Kind kind(PracticeBooking booking, PracticeOrder order) {
        return switch (booking.kind()) {
            case BUY -> Kind.BUY;
            case EXPIRY -> Kind.EXPIRY;
            case KNOCK_OUT -> Kind.KNOCK_OUT;
            default -> order == null ? Kind.SALE : sale(order.terms().type(), order.terms().limit(), booking.price(), !order.parentId().isEmpty());
        };
    }

    private static Kind sale(OrderDraft.Type type, BigDecimal limit, BigDecimal price, boolean planned) {
        return switch (type) {
            case STOP, STOP_LIMIT, TRAILING_STOP -> Kind.STOP;
            case OCO -> limit != null && price != null && price.compareTo(limit) >= 0 ? Kind.TARGET : Kind.STOP;
            case LIMIT -> planned ? Kind.TARGET : Kind.SALE;
            default -> Kind.SALE;
        };
    }

    // ── The bank ────────────────────────────────────────────────

    /**
     * @param instruments the paper of an order; may ask the bank, so not for the JavaFX thread
     * @param currencies  the currency an order's prices are in
     */
    public static List<JournalExecution> bank(String book, List<BrokerOrder> orders, Function<String, Optional<Instrument>> instruments,
                                              Function<BrokerOrder, String> currencies, BankFees fees) {
        List<JournalExecution> executions = new ArrayList<>();
        for (BrokerOrder order : orders) {
            if (order.side() == null || order.instrumentId() == null || order.executions().isEmpty()) continue;
            Instrument instrument = instruments.apply(order.instrumentId()).orElse(null);
            BigDecimal factor = instrument == null || instrument.priceFactor() == null || instrument.priceFactor().signum() <= 0 ? BigDecimal.ONE : instrument.priceFactor();
            int number = 0;
            for (OrderExecution execution : order.executions()) {
                number++;
                Instant time = execution.time() != null ? execution.time() : order.lastChange();
                if (time == null) continue;
                boolean purchase = order.side() == OrderDraft.Side.BUY;
                boolean stopped = !purchase && order.stop() != null && (order.limit() == null || execution.price().compareTo(order.limit()) < 0);
                executions.add(new JournalExecution(order.id() + "#" + number, book, instrument == null ? new InstrumentRef(order.instrumentId(), "", "", "")
                        : InstrumentRef.of(instrument), product(instrument, null), purchase ? Kind.BUY : stopped ? Kind.STOP : Kind.SALE, time, execution.time() != null,
                        execution.quantity(), times(execution.price(), factor), currencies.apply(order), null,
                        fees.euros(order, instrument, execution, number).orElse(null), "", purchase ? stop(order, orders, factor) : null, null));
            }
        }
        return executions;
    }

    /** A stop placed for the pieces after they were bought. */
    private static BigDecimal stop(BrokerOrder purchase, List<BrokerOrder> orders, BigDecimal factor) {
        Instant bought = purchase.lastChange();
        return orders.stream().filter(order -> order.side() == OrderDraft.Side.SELL && order.stop() != null && purchase.instrumentId().equals(order.instrumentId())
                        && bought != null && order.created() != null && !order.created().isBefore(bought))
                .min(java.util.Comparator.comparing(BrokerOrder::created)).map(order -> times(order.stop(), factor)).orElse(null);
    }

    // ── Files of the bank ───────────────────────────────────────

    public static List<JournalExecution> imported(List<ImportedTrade> trades, Function<InstrumentRef, JournalProduct> products) {
        List<JournalExecution> executions = new ArrayList<>();
        for (ImportedTrade trade : trades) {
            LocalDate day = trade.tradeDate() != null ? trade.tradeDate() : trade.bookingDate();
            if (day == null || trade.quantity().signum() == 0) continue;
            Instant time = trade.executionTime().map(moment -> moment.atZone(JournalTrades.ZONE)).orElse(day.atTime(LocalTime.NOON).atZone(JournalTrades.ZONE)).toInstant();
            BigDecimal pieces = trade.quantity().abs();
            boolean euros = trade.turnover() != null && trade.turnover().currency().equals("EUR");
            String currency = trade.turnover() == null ? "EUR" : trade.turnover().currency();
            BigDecimal price = trade.price() != null && trade.price().signum() > 0 ? trade.price()
                    : trade.turnover() == null ? null : trade.turnover().amount().abs().divide(pieces, 6, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
            executions.add(new JournalExecution(trade.id(), trade.account(), trade.instrument(), products.apply(trade.instrument()),
                    trade.side() == OrderDraft.Side.BUY ? Kind.BUY : Kind.SALE, time, trade.executionTime().isPresent(), pieces, price, currency,
                    euros ? trade.turnover().amount().abs() : null,
                    trade.costs().filter(costs -> costs.currency().equals("EUR")).map(costs -> costs.amount().abs()).orElse(null), "", null, null));
        }
        return executions;
    }
}
