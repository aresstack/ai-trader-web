package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.currency.CurrencyEffect;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The books of a simulated investor. Prices stay as the venue quotes them; whatever is added up is in the
 * currency of the account. Every purchase and every sale is converted at the rate of its own day and booked in
 * cents, as a bank does it. Books in the currency of the prices convert nothing.
 *
 * <p>For one run or one report on one thread.
 */
final class Books {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private final CurrencyRates rates;
    private final String traded;
    private final String account;
    private final String foreign;
    private final Map<LocalDate, ExchangeRate> known = new HashMap<>();

    /**
     * @param traded  currency or price unit the prices are in
     * @param account currency of the books
     * @param foreign the other currency the investment depends on, for {@link #split}; empty when there is none
     */
    Books(CurrencyRates rates, String traded, String account, String foreign) {
        this.rates = rates;
        this.traded = traded;
        this.account = account;
        this.foreign = foreign == null ? "" : foreign;
    }

    /** Books in the currency of the prices, without a question about another one. */
    static Books plain(String currency) {
        return new Books(CurrencyRates.none(), currency, currency, "");
    }

    /** Whether amounts can be converted on all these days. */
    static boolean possible(CurrencyRates rates, String traded, String account, LocalDate... days) {
        for (LocalDate day : days) {
            if (rates.rateOn(traded, account, day).isEmpty()) return false;
        }
        return true;
    }

    static LocalDate day(Instant at) {
        return at.atZone(ZONE).toLocalDate();
    }

    String currency() {
        return account;
    }

    boolean converts() {
        return !CurrencyUnit.same(traded, account) && !traded.equals(account);
    }

    /** A day without an exchange rate: nothing is guessed, whoever counts has to wait or to stop. */
    static final class RateMissing extends IllegalStateException {
        RateMissing(String message) {
            super(message);
        }
    }

    private ExchangeRate rate(Instant at) {
        return known.computeIfAbsent(day(at), day -> rates.rateOn(traded, account, day).orElseThrow(() ->
                new RateMissing("Für den " + day + " gibt es keinen Wechselkurs von " + traded + " nach " + account + ".")));
    }

    /** A price of the venue in the currency of the books, unrounded. */
    BigDecimal price(BigDecimal price, Instant at) {
        return converts() ? rate(at).convert(price) : price;
    }

    /** An amount in the currency of the prices as it is booked. */
    BigDecimal value(BigDecimal amount, Instant at) {
        return converts() ? cents(rate(at).convert(amount)) : amount;
    }

    /** Volume of the filled orders, each booked at its own day. */
    BigDecimal volume(List<VirtualFill> fills) {
        return fills.stream().filter(TradeDraft::filled).map(fill -> value(fill.quantity().multiply(fill.price()), fill.time()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Fees of the filled orders; empty as soon as one of them is unknown. */
    Optional<BigDecimal> fees(List<VirtualFill> fills) {
        BigDecimal sum = BigDecimal.ZERO;
        for (VirtualFill fill : fills) {
            if (!TradeDraft.filled(fill)) continue;
            Optional<Money> total = fill.fee() == null ? Optional.empty() : fill.fee().total();
            if (total.isEmpty()) return Optional.empty();
            sum = sum.add(value(total.get().amount(), fill.time()));
        }
        return Optional.of(sum);
    }

    /** Purchase volume plus purchase fees; without known fees the volume alone. */
    BigDecimal stake(List<VirtualFill> entries) {
        return volume(entries).add(fees(entries).orElse(BigDecimal.ZERO));
    }

    /** Result of what was sold so far, costs deducted; empty while a fee is unknown. */
    Optional<BigDecimal> net(List<VirtualFill> entries, List<VirtualFill> exits) {
        Optional<BigDecimal> in = fees(entries);
        Optional<BigDecimal> out = fees(exits);
        if (in.isEmpty() || out.isEmpty()) return Optional.empty();
        return Optional.of(volume(exits).subtract(volume(entries)).subtract(in.get()).subtract(out.get()));
    }

    /** A result in two parts that add up to it: what the prices did and what the exchange rate did. */
    record Split(BigDecimal price, BigDecimal exchange) {
        Split plus(Split other) {
            return new Split(price.add(other.price), exchange.add(other.exchange));
        }
    }

    /** The other currency the investment depends on; empty when there is none. */
    String foreign() {
        return foreign;
    }

    /**
     * The result of a finished position in its two parts.
     *
     * @return empty when it depends on no other currency, or a rate or a fee is missing
     */
    Optional<Split> split(List<VirtualFill> entries, List<VirtualFill> exits) {
        if (foreign.isEmpty()) return Optional.empty();
        List<Deal> bought = entries.stream().filter(TradeDraft::filled).map(fill -> new Deal(day(fill.time()), fill.quantity(), stake(List.of(fill)))).toList();
        List<Deal> sold = exits.stream().filter(TradeDraft::filled).map(fill -> new Deal(day(fill.time()), fill.quantity(), null)).toList();
        return net(entries, exits).flatMap(result -> split(rates, foreign, account, result, bought, sold));
    }

    /**
     * A purchase or a sale as the question about the exchange rate sees it.
     *
     * @param cost what a purchase cost in the currency of the account, fees included; {@code null} for a sale
     */
    record Deal(LocalDate day, BigDecimal quantity, BigDecimal cost) {
    }

    /**
     * Splits a result: every sold piece from the rate of its purchase day to the rate of its sale day, the oldest
     * pieces first. The rest of the result is what the price did.
     *
     * @return empty when a rate is missing or more was sold than bought
     */
    static Optional<Split> split(CurrencyRates rates, String foreign, String account, BigDecimal result, List<Deal> bought, List<Deal> sold) {
        FifoLots lots = new FifoLots();
        for (int i = 0; i < bought.size(); i++) lots.buy(String.valueOf(i), null, bought.get(i).quantity(), bought.get(i).cost());
        BigDecimal exchange = BigDecimal.ZERO;
        for (Deal sale : sold) {
            if (sale.quantity().compareTo(lots.openQuantity()) > 0) return Optional.empty();
            for (FifoLots.Match match : lots.sell("", sale.quantity()).matches()) {
                Money cost = new Money(match.cost(), account);
                LocalDate from = bought.get(Integer.parseInt(match.lotReference())).day();
                Optional<CurrencyEffect> effect = rates.rateOn(foreign, account, from).flatMap(then -> rates.rateOn(foreign, account, sale.day())
                        .flatMap(now -> CurrencyEffect.of(cost, cost, then, now)));
                if (effect.isEmpty()) return Optional.empty();
                exchange = exchange.add(effect.get().exchange().amount());
            }
        }
        exchange = cents(exchange);
        return Optional.of(new Split(result.subtract(exchange), exchange));
    }

    private static BigDecimal cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
