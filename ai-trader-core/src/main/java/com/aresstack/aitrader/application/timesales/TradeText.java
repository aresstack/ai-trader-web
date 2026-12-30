package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Single trades in words, the same in the window and in the answers of the advisors. */
public final class TradeText {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss"), DAY_TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm:ss"),
            DAY = DateTimeFormatter.ofPattern("EEEE, dd.MM.", Locale.GERMANY), WEEKDAY = DateTimeFormatter.ofPattern("EEEE", Locale.GERMANY),
            DATE = DateTimeFormatter.ofPattern("dd.MM.");
    /** From here on it is worth a word. */
    private static final double REMARKABLE = 1.8;

    private TradeText() {
    }

    /** When a trade was; its day is named only when it was another one than today. */
    public static String time(Instant time, Instant now, ZoneId zone) {
        return (LocalDate.ofInstant(time, zone).equals(LocalDate.ofInstant(now, zone)) ? TIME : DAY_TIME).format(time.atZone(zone));
    }

    /** What a sum is about, e.g. "Letzte 5 Minuten", "Heute", "Gestern" or "Freitag, 27.02."; "Seit 14:40" where older trades are missing. */
    public static String span(TradeFlow flow, TimeAndSalesWindow window, Instant now, ZoneId zone) {
        return switch (flow.span()) {
            case FIVE_MINUTES, QUARTER -> "Letzte " + flow.span().minutes() + " Minuten";
            case HOUR -> "Letzte Stunde";
            case DAY -> {
                if (!flow.whole()) yield "Seit " + QuoteText.moment(flow.from(), now, zone);
                LocalDate day = LocalDate.ofInstant(flow.last(), zone);
                if (!day.equals(LocalDate.ofInstant(now, zone))) yield day(flow.last(), now, zone);
                yield window == TimeAndSalesWindow.TEN_MINUTES ? "Letzte 10 Minuten" : window == TimeAndSalesWindow.SIXTY_MINUTES ? "Letzte Stunde" : "Heute";
            }
        };
    }

    /** The day of a moment that is not today: "Gestern" or "Freitag, 27.02." */
    public static String day(Instant moment, Instant now, ZoneId zone) {
        LocalDate day = LocalDate.ofInstant(moment, zone);
        return ChronoUnit.DAYS.between(day, LocalDate.ofInstant(now, zone)) == 1 ? "Gestern" : DAY.format(day);
    }

    public static String pieces(BigDecimal pieces) {
        return QuoteText.volume(pieces) + " Stück";
    }

    public static String trades(int count) {
        return count == 1 ? "1 Umsatz" : QuoteText.pieces(BigDecimal.valueOf(count)) + " Umsätze";
    }

    /** What changed hands, without cents: "126.048 €", "3,2 Mio. €". */
    public static String worth(BigDecimal value, String currency) {
        return QuoteText.volume(value) + " " + QuoteText.currency(currency);
    }

    /** That much more is traded than before on this day, e.g. "doppelt so viel wie sonst heute"; empty when it is nothing special. */
    public static Optional<String> pace(TradeFlow flow) {
        if (flow.pace() < REMARKABLE) return Optional.empty();
        return Optional.of(QuoteText.times(Math.min(10, flow.pace())) + " so viel wie sonst heute");
    }

    /** Who was in a hurry, as one word for a list. */
    public static String side(TradeSide side) {
        return side == TradeSide.UNKNOWN ? QuoteText.MISSING : side.label();
    }

    /** How the side of a trade is known, for its tooltip. */
    public static String explained(TradeSide side) {
        return switch (side) {
            case BUYER -> "Kauf: Jemand hat wohl den Briefkurs bezahlt, um sofort zu kaufen.";
            case SELLER -> "Verkauf: Jemand hat wohl den Geldkurs genommen, um sofort zu verkaufen.";
            case UNKNOWN -> "Ob ein Käufer oder ein Verkäufer es eilig hatte, lässt sich hier nicht sagen.";
        };
    }

    /** One trade in full: "500 Stück zu 101,62 €, zusammen 50.810,00 €". */
    public static String trade(TimeAndSalesView.Row row, String currency) {
        String price = QuoteText.price(row.price()) + " " + QuoteText.currency(currency);
        return row.size() == null ? price : QuoteText.pieces(row.size()) + " Stück zu " + price + ", zusammen "
                + QuoteText.money(new Money(row.value().setScale(2, RoundingMode.HALF_UP), currency));
    }

    /** The same with time and side, as one line of an advisor: "11:31:05, Kauf: 500 Stück zu 101,62 €, zusammen 50.810,00 €". */
    public static String told(TimeAndSalesView.Row row, String currency, Instant now, ZoneId zone) {
        return time(row.time(), now, zone) + (row.side() == TradeSide.UNKNOWN ? "" : ", " + row.side().label()) + ": " + trade(row, currency);
    }

    /**
     * What the user has chosen, as the choice names it: "Heute", or the trading day that is meant before the opening and on
     * days without trading, such as "Gestern" or "Freitag".
     *
     * @param first the trading day with which the chosen time begins, see {@link TimeAndSales#day}
     */
    public static String period(TimeAndSalesWindow window, LocalDate first, Instant now, ZoneId zone) {
        long days = ChronoUnit.DAYS.between(first, LocalDate.ofInstant(now, zone));
        String day = days <= 0 ? "Heute" : days == 1 ? "Gestern" : (days < 7 ? WEEKDAY : DATE).format(first);
        return switch (window) {
            case TEN_MINUTES -> "10 Minuten";
            case SIXTY_MINUTES -> "1 Stunde";
            case TODAY -> days < 7 ? day : "Am " + day;
            case SINCE_YESTERDAY -> "Seit " + (days <= 1 ? day.toLowerCase(Locale.GERMANY) : days < 7 ? day : "dem " + day);
        };
    }

    /**
     * What the list holds, for the line beside the choices: "1.211 Umsätze, 99.751 Stück", "9 von 1.211 Umsätzen".
     *
     * @param shown  how many of them are on screen
     * @param chosen the time the user has chosen, see {@link #period}
     * @param from   when it begins; where nobody has traded since, the list reaches further back
     */
    public static String count(TimeAndSalesView view, int shown, String chosen, Instant from, Instant now, ZoneId zone) {
        int all = view.rows().size();
        String what = shown < all ? QuoteText.pieces(BigDecimal.valueOf(shown)) + " von " + trades(all) + (all == 1 ? "" : "n")
                : trades(all) + (view.volume().signum() > 0 ? ", " + pieces(view.volume()) : "");
        if (view.lastTrade().filter(last -> last.isBefore(from)).isPresent()) return chosen + (chosen.equals("Heute") ? " noch" : "") + " keine, davor " + what;
        return view.cutOff() ? "Seit " + QuoteText.moment(view.rows().getLast().time(), now, zone) + ": " + what : what;
    }

    /** Why the trades with an issuer or a partner of the bank are not known. */
    public static String unpublished(boolean product, String venue) {
        return product ? "Was der Emittent verkauft, veröffentlicht er nicht." : "Geschäfte mit " + venue + " werden nicht veröffentlicht.";
    }

    /**
     * Why there is nothing to list, even further back than was asked.
     *
     * @param lastTrade when somebody traded here for the last time by the quote of the venue, or null. If that trade should be
     *                  in the list, nobody reports the trades of this venue.
     */
    public static String nothing(TimeAndSalesWindow window, Instant lastTrade, Instant now) {
        Duration asked = switch (window) {
            case TEN_MINUTES -> Duration.ofMinutes(10);
            case SIXTY_MINUTES -> Duration.ofHours(1);
            case TODAY, SINCE_YESTERDAY -> Duration.ofDays(7);
        };
        if (lastTrade != null && lastTrade.isAfter(now.minus(asked))) return "Einzelne Umsätze liefert der Broker für diesen Handelsplatz nicht.";
        return switch (window) {
            case TEN_MINUTES -> "In den letzten 10 Minuten wurde hier nichts gehandelt.";
            case SIXTY_MINUTES -> "In der letzten Stunde wurde hier nichts gehandelt.";
            case TODAY, SINCE_YESTERDAY -> "In der letzten Woche wurde hier nichts gehandelt.";
        };
    }

    /** When somebody traded here for the last time: "Zuletzt gehandelt: 1,24 € am 17.12. um 14:03". */
    public static String lastTrade(BigDecimal price, String currency, Instant time, Instant now, ZoneId zone) {
        return "Zuletzt gehandelt: " + QuoteText.price(price) + " " + QuoteText.currency(currency) + " " + QuoteText.when(time, now, zone);
    }

    /** What stands at the price of a trade in a chart: "Umsatz 17:28 · 500 Stück". */
    public static String mark(TimeAndSalesView.Row row, Instant now, ZoneId zone) {
        return "Umsatz " + QuoteText.moment(row.time(), now, zone) + (row.size() == null ? "" : " · " + QuoteText.pieces(row.size()) + " Stück");
    }

    /** From when on a trade stands out here: "Groß heißt hier: ab 340 Stück. Üblich sind 67." */
    public static Optional<String> large(TimeAndSalesView view) {
        return view.largeFrom().map(from -> "Groß heißt hier: ab " + QuoteText.pieces(from) + " Stück. Üblich sind " + QuoteText.pieces(view.usual().orElseThrow()) + ".");
    }

    /** The trades that stand out, together: "9 Umsätze waren auffällig groß, 6 Käufe und 3 Verkäufe: zusammen 5.400 Stück für 548.748 €." */
    public static String largeOnes(List<TimeAndSalesView.Row> large, String currency) {
        if (large.isEmpty()) return "Kein Umsatz war auffällig groß.";
        BigDecimal pieces = large.stream().map(TimeAndSalesView.Row::size).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal value = large.stream().map(TimeAndSalesView.Row::value).reduce(BigDecimal.ZERO, BigDecimal::add);
        String sum = pieces(pieces) + " für " + worth(value, currency) + ".";
        long bought = large.stream().filter(row -> row.side() == TradeSide.BUYER).count(), sold = large.stream().filter(row -> row.side() == TradeSide.SELLER).count();
        if (large.size() == 1) return "1 Umsatz war auffällig groß" + (bought > 0 ? ", ein Kauf" : sold > 0 ? ", ein Verkauf" : "") + ": " + sum;
        String sides = bought + sold == 0 ? "" : ", " + (bought == 1 ? "1 Kauf" : bought + " Käufe") + " und " + (sold == 1 ? "1 Verkauf" : sold + " Verkäufe");
        return trades(large.size()) + " waren auffällig groß" + sides + ": zusammen " + sum;
    }

    /** What was traded last, as an advisor says it: "Letzte 5 Minuten: 12 Umsätze mit 1.240 Stück für 126.048 €, 62 % davon Käufe, doppelt so viel wie sonst heute." */
    public static String told(TradeFlow flow, TimeAndSalesWindow window, String currency, Instant now, ZoneId zone) {
        String side = flow.buyers().isEmpty() ? "" : ", " + Math.round(flow.buyers().getAsDouble() * 100) + " % davon Käufe";
        return span(flow, window, now, zone) + ": " + trades(flow.trades()) + " mit " + pieces(flow.pieces()) + " für " + worth(flow.value(), currency)
                + side + pace(flow).map(more -> ", " + more).orElse("") + ".";
    }
}
