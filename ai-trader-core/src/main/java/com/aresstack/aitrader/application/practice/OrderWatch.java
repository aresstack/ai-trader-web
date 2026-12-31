package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.OrderConditions;
import com.aresstack.aitrader.domain.practice.OrderMatching;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Decides which prices may execute an order at all. A price counts only while the venue is open,
 * only while it is fresh, and never when it is older than the order: a delayed venue therefore
 * executes later than the order was placed, as nobody can buy at a price of the past.
 */
final class OrderWatch {
    /** A delayed source that states no time is trusted only after the usual delay has passed. */
    static final Duration USUAL_DELAY = Duration.ofMinutes(20);
    private static final DateTimeFormatter OPENING = DateTimeFormatter.ofPattern("EEEE, HH:mm", Locale.GERMANY);

    /**
     * @param conditions the order's conditions after this look at the market
     * @param price      execution price; {@code null} while the order waits
     * @param time       moment of the execution
     * @param offered    pieces offered at that price; {@code null} when the venue does not say
     * @param waitingFor what hinders an execution, in German; empty when only the price is not there yet
     * @param watched    whether the market could be judged at all, so the time until now counts as checked
     */
    record Verdict(OrderConditions conditions, BigDecimal price, Instant time, BigDecimal offered, String waitingFor, String note,
                   boolean watched) {
        static Verdict hindered(PracticeOrder order, String reason, boolean watched) {
            return new Verdict(order.conditions(), null, null, null, reason, "", watched);
        }

        boolean filled() {
            return price != null;
        }
    }

    private OrderWatch() {
    }

    static Verdict judge(PracticeOrder order, QuoteSnapshot quote, TradingCalendar calendar, Instant now) {
        if (!calendar.inSession(now)) {
            return Verdict.hindered(order, closed(calendar, now), true);
        }
        if (quote == null) return Verdict.hindered(order, "Wartet auf einen Kurs.", false);
        boolean buy = order.terms().side() == OrderDraft.Side.BUY;
        Sourced<BigDecimal> side = buy ? quote.ask() : quote.bid();
        boolean traded = !side.available() && quote.last().available();
        if (traded) side = quote.last();
        if (!side.available() || side.value().signum() <= 0) return Verdict.hindered(order, "Wartet auf einen Kurs.", false);
        if (!side.quality().fresh()) {
            return Verdict.hindered(order, side.asOf() == null ? "Wartet auf einen frischen Kurs."
                    : "Wartet auf einen frischen Kurs. Der letzte ist von " + PracticeText.moment(side.asOf(), now, calendar.zone()) + ".", false);
        }
        boolean delayed = side.quality() == DataQuality.DELAYED;
        Instant time = now;
        if (delayed && side.asOf() == null) {
            if (now.isBefore(order.since().plus(USUAL_DELAY))) {
                return Verdict.hindered(order, "Dieser Handelsplatz liefert verzögerte Kurse. Es zählt der erste, der nach der Order entstanden ist.", true);
            }
        } else if (delayed || traded) {
            if (side.asOf() == null) return Verdict.hindered(order, "Wartet auf einen Kurs mit Uhrzeit.", false);
            if (side.asOf().isBefore(order.since())) {
                return Verdict.hindered(order, delayed
                        ? "Dieser Handelsplatz liefert verzögerte Kurse. Es zählt der erste von nach "
                                + PracticeText.moment(order.since(), now, calendar.zone()) + "."
                        : "Wartet auf das nächste Geschäft an diesem Handelsplatz.", true);
            }
            if (!calendar.inSession(side.asOf())) return Verdict.hindered(order, "Wartet auf den ersten Kurs nach der Öffnung.", true);
            time = side.asOf();
        }
        OrderMatching.Result result = OrderMatching.onQuote(order.conditions(), buy ? null : side.value(), buy ? side.value() : null);
        if (!result.filled()) return new Verdict(result.conditions(), null, null, null, "", "", true);
        BigDecimal offered = traded ? null : (buy ? quote.askSize() : quote.bidSize()).known().filter(size -> size.signum() > 0).orElse(null);
        String note = traded ? "Der Handelsplatz nennt keinen Geld- und Briefkurs, gerechnet wurde mit dem letzten Kurs." : "";
        return new Verdict(result.conditions(), result.price().orElseThrow(), time, offered, "", note, true);
    }

    /**
     * Go through finished candles in the order of time, as if somebody had watched.
     *
     * @param length length of one candle; a daily one is not checked against the session's hours
     * @return the first execution, or the conditions after the last candle
     */
    static Verdict replay(PracticeOrder order, List<Candle> candles, Duration length, TradingCalendar calendar) {
        OrderConditions conditions = order.conditions();
        for (Candle candle : candles) {
            if (candle.time().isBefore(order.checkedUntil())) continue;
            if (order.expiresAt() != null && !candle.time().isBefore(order.expiresAt())) break;
            if (length.compareTo(Duration.ofDays(1)) < 0 && !calendar.inSession(candle.time())) continue;
            OrderMatching.Result result = OrderMatching.onCandle(conditions, candle);
            conditions = result.conditions();
            if (result.filled()) {
                return new Verdict(conditions, result.price().orElseThrow(), candle.time(), null, "",
                        "Während das Programm keine Kurse hatte, nachträglich anhand der Kerzen ausgeführt.", true);
            }
        }
        return new Verdict(conditions, null, null, null, "", "", true);
    }

    /** Whether the venue was open at any time between two moments. */
    static boolean openBetween(TradingCalendar calendar, Instant from, Instant to) {
        if (!to.isAfter(from)) return false;
        if (calendar.inSession(from)) return true;
        LocalDate last = calendar.dayOf(to);
        for (LocalDate day = calendar.dayOf(from); !day.isAfter(last); day = day.plusDays(1)) {
            if (!calendar.tradingDay(day)) continue;
            Instant open = day.atTime(calendar.sessionOpen(day)).atZone(calendar.zone()).toInstant();
            if (open.isBefore(to) && calendar.sessionEnd(day).isAfter(from)) return true;
        }
        return false;
    }

    /** That a venue is closed and until when, in German; empty while it is open. */
    static String closed(TradingCalendar calendar, Instant now) {
        return calendar.inSession(now) ? "" : "Der Handelsplatz hat geschlossen. Weiter geht es " + opening(calendar, now) + ".";
    }

    private static String opening(TradingCalendar calendar, Instant now) {
        LocalDate today = calendar.dayOf(now);
        Instant open = calendar.tradingDay(today) ? today.atTime(calendar.sessionOpen(today)).atZone(calendar.zone()).toInstant() : null;
        if (open != null && open.isAfter(now)) return "heute um " + PracticeText.moment(open, now, calendar.zone());
        LocalDate next = calendar.plusTradingDays(today.plusDays(1), 0);
        return "am " + OPENING.format(next.atTime(calendar.sessionOpen(next))) + " Uhr";
    }
}
