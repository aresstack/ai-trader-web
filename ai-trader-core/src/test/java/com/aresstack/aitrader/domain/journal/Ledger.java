package com.aresstack.aitrader.domain.journal;

import com.aresstack.aitrader.domain.journal.JournalExecution.Kind;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Writes invented executions for tests; every line is one purchase or sale at a price in euros. */
public final class Ledger {
    private final List<JournalExecution> lines = new ArrayList<>();
    private JournalProduct product = JournalProduct.SHARE;
    private String fee = "0", origin = "", stop, target;

    public Ledger product(JournalProduct value) {
        product = value;
        return this;
    }

    public Ledger fee(String value) {
        fee = value;
        return this;
    }

    public Ledger origin(String value) {
        origin = value;
        return this;
    }

    public Ledger plan(String newStop, String newTarget) {
        stop = newStop;
        target = newTarget;
        return this;
    }

    public static Instant at(String time) {
        return LocalDateTime.parse(time).atZone(JournalTrades.ZONE).toInstant();
    }

    public Ledger buy(String wkn, String time, int pieces, String price) {
        return line(Kind.BUY, wkn, time, pieces, price);
    }

    public Ledger sell(String wkn, String time, int pieces, String price) {
        return line(Kind.SALE, wkn, time, pieces, price);
    }

    /** @param time a day, or a day with a time */
    public Ledger line(Kind kind, String wkn, String time, int pieces, String price) {
        boolean timed = time.contains("T");
        Instant moment = timed ? at(time) : LocalDate.parse(time).atTime(12, 0).atZone(JournalTrades.ZONE).toInstant();
        BigDecimal quantity = BigDecimal.valueOf(pieces), each = new BigDecimal(price);
        boolean purchase = kind == Kind.BUY;
        lines.add(new JournalExecution("line-" + lines.size(), "book", InstrumentRef.ofWkn(wkn, "Wert " + wkn), product, kind, moment, timed, quantity, each, "EUR",
                each.multiply(quantity), fee == null ? null : new BigDecimal(fee), purchase ? origin : "", purchase && stop != null ? new BigDecimal(stop) : null,
                purchase && target != null ? new BigDecimal(target) : null));
        return this;
    }

    /** One finished trade of a hundred pieces bought at 10, with this result, begun on the given day and held for some days. */
    public Ledger round(String day, int days, int result) {
        String wkn = "DEMO" + lines.size();
        BigDecimal exit = BigDecimal.TEN.add(BigDecimal.valueOf(result).movePointLeft(2));
        return buy(wkn, day + "T10:00", 100, "10").sell(wkn, LocalDate.parse(day).plusDays(days) + "T10:00", 100, exit.toPlainString());
    }

    public List<JournalExecution> lines() {
        return List.copyOf(lines);
    }

    public List<JournalTrade> trades() {
        return JournalTrades.of(lines).trades();
    }
}
