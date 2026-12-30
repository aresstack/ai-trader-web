package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeLedger;
import com.aresstack.aitrader.domain.trading.DataQuality;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** The purchases of the practice accounts, from their bookings: the day, the money and the rate it was changed at. */
public final class PracticePurchases implements DepotCurrency.Purchases {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    /** What the books said up to a line; asked for every row of a table, so it is only worked out after a new line. */
    private record Read(String last, Map<String, List<CurrencySplit.Purchase>> held) {
    }

    private final PracticeBroker broker;
    private final Map<AccountId, Read> known = new ConcurrentHashMap<>();

    public PracticePurchases(PracticeBroker broker) {
        this.broker = Objects.requireNonNull(broker, "broker");
    }

    @Override public List<CurrencySplit.Purchase> of(AccountId account, PositionValuation position) {
        if (!broker.accounts().contains(account)) return List.of();
        List<PracticeBooking> bookings = broker.bookings(account);
        String last = bookings.isEmpty() ? "" : bookings.getLast().id();
        Read read = known.compute(account, (key, before) -> before != null && before.last().equals(last) ? before : read(last, bookings));
        return read.held().getOrDefault(position.position().instrumentId(), List.of());
    }

    private static Read read(String last, List<PracticeBooking> bookings) {
        PracticeLedger ledger = PracticeLedger.of(bookings);
        Map<String, List<CurrencySplit.Purchase>> held = new HashMap<>();
        for (String instrument : ledger.holdings().keySet()) {
            Map<String, BigDecimal> open = ledger.openPieces(instrument);
            held.put(instrument, bookings.stream().filter(booking -> open.containsKey(booking.id()))
                    .map(booking -> purchase(booking, open.get(booking.id()))).toList());
        }
        return new Read(last, held);
    }

    /** The part of a purchase whose pieces are still there. */
    private static CurrencySplit.Purchase purchase(PracticeBooking booking, BigDecimal open) {
        LocalDate day = booking.time().atZone(ZONE).toLocalDate();
        BigDecimal cost = booking.cash().negate().multiply(open).divide(booking.quantity(), ExchangeRate.PRECISION);
        ExchangeRate exchanged = booking.currency().equals("EUR") ? null : new ExchangeRate("EUR", booking.currency(), booking.perEuro(),
                ExchangeRate.Kind.QUOTED, day, booking.time(), "Übungskonto", DataQuality.LIVE).inverse();
        return new CurrencySplit.Purchase(day, open, cost, exchanged);
    }
}
