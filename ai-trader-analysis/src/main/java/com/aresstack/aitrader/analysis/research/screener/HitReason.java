package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.Condition.InSector;
import com.aresstack.aitrader.analysis.research.screener.Condition.PatternSeen;
import com.aresstack.aitrader.analysis.research.screener.ConditionText.Place;
import com.aresstack.aitrader.analysis.research.screener.SearchRun.Check;
import com.aresstack.aitrader.analysis.research.screener.SearchRun.Verdict;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Says in one line of real numbers why a share is a hit, and what is missing when it nearly is one. */
final class HitReason {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d.M.", Locale.GERMAN);
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("EEEE, d.M.", Locale.GERMAN);
    private static final int REPORT_NEAR = 7;

    private HitReason() {
    }

    static String of(StockSearch search, MarketFacts market, StockFacts stock, List<Check> checks) {
        List<String> parts = new ArrayList<>();
        switch (search.id()) {
            case "fallen" -> {
                parts.add("Um " + percent(-market.value(stock, Measure.CHANGE, 0)) + " gefallen");
                sector(parts, market, stock);
                losses(parts, market, stock);
            }
            case "pullback" -> {
                parts.add(percent(-market.value(stock, Measure.FROM_HIGH, 0)) + " unter dem Hoch vom " + DAY.format(highDay(market, stock)));
                parts.add("der Trend steigt weiter");
                parts.add("RSI " + whole(rsi(market, stock)));
            }
            case "oversold" -> {
                parts.add("RSI " + whole(rsi(market, stock)));
                known(parts, market.value(stock, Measure.CHANGE_MONTH, 0), " in einem Monat");
                losses(parts, market, stock);
            }
            case "year-low" -> {
                double off = market.value(stock, Measure.FROM_YEAR_LOW, 0);
                int back = (int) market.value(stock, Measure.DAYS_SINCE_YEAR_LOW, 0);
                parts.add(back == 0 ? "Heute so billig wie seit einem Jahr nicht" : percent(off) + " über dem Tief vom " + DAY.format(day(market, stock, back)));
                known(parts, market.value(stock, Measure.FROM_YEAR_HIGH, 0), " seit dem Jahreshoch");
            }
            case "new-high" -> {
                int back = (int) market.value(stock, Measure.DAYS_SINCE_YEAR_HIGH, 0);
                parts.add(back == 0 ? "So teuer wie seit einem Jahr nicht" : "Jahreshoch am " + DAY.format(day(market, stock, back)));
                known(parts, market.value(stock, Measure.CHANGE_MONTH, 0), " in einem Monat");
            }
            case "busy" -> {
                parts.add(BriefingText.number(market.value(stock, Measure.VOLUME_RATIO, 0), 1) + "-mal so viel Umsatz wie üblich");
                parts.add("Kurs " + BriefingText.signed(market.value(stock, Measure.CHANGE, 0)));
            }
            case "earnings" -> market.reports(stock).ifPresent(day -> parts.add("Quartalszahlen " + when(day, market.today())));
            case "dividend" -> {
                parts.add(percent(market.value(stock, Measure.DIVIDEND_YIELD, 0)) + " Dividende im Jahr");
                double earnings = market.value(stock, Measure.PE, 0);
                if (!Double.isNaN(earnings)) parts.add("KGV " + whole(earnings));
                known(parts, market.value(stock, Measure.CHANGE_YEAR, 0), " in einem Jahr");
            }
            default -> checks.forEach(check -> met(parts, check, stock));
        }
        if (parts.isEmpty()) parts.add("Erfüllt alle Bedingungen");
        if (!search.id().equals("earnings")) {
            market.reports(stock).filter(day -> ChronoUnit.DAYS.between(market.today(), day) <= REPORT_NEAR)
                    .ifPresent(day -> parts.add("Zahlen " + BriefingText.until(day, market.today())));
        }
        return String.join(", ", parts);
    }

    /** What a share that is no hit misses, e.g. "RSI 14 bei 33, gesucht höchstens 30". */
    static String missing(StockFacts stock, List<Check> checks) {
        List<String> parts = new ArrayList<>();
        for (Check check : checks) {
            if (check.verdict() != Verdict.FAIL) continue;
            if (check.condition() instanceof PatternSeen) {
                parts.add(check.pattern().kind().label() + ", aber schon am " + DAY.format(check.day()));
            } else if (check.condition() instanceof Comparison one) {
                String now = ConditionText.value(one.left(), check.value(), stock.currency());
                String wanted = ConditionText.describe(one).substring(ConditionText.describe(one.left()).length()).strip();
                parts.add(ConditionText.describe(one.left()) + (one.left() instanceof Operand.OfIndicator ? " bei " : " ") + now + ", gesucht: " + wanted);
            }
        }
        return String.join("; ", parts);
    }

    private static void met(List<String> parts, Check check, StockFacts stock) {
        switch (check.condition()) {
            case InSector ignored -> stock.sector().map(Sector::label).ifPresent(parts::add);
            case PatternSeen ignored -> parts.add(check.pattern().kind().label()
                    + (check.pattern().kind().category() == PatternCategory.CHART ? " bestätigt am " : " am ") + DAY.format(check.day()));
            case Comparison one -> {
                String left = ConditionText.describe(one.left());
                parts.add(switch (one.relation()) {
                    case RISING -> left + " steigt";
                    case FALLING -> left + " fällt";
                    case CROSSED_ABOVE -> left + " kreuzte " + ConditionText.right(one, one.right(), Place.AFTER_CROSSES) + " am " + DAY.format(check.day()) + " nach oben";
                    case CROSSED_BELOW -> left + " kreuzte " + ConditionText.right(one, one.right(), Place.AFTER_CROSSES) + " am " + DAY.format(check.day()) + " nach unten";
                    case ABOVE, BELOW, BETWEEN -> {
                        if (one.right() instanceof Operand.Fixed || check.target() <= 0) {
                            yield left + (one.left() instanceof Operand.OfIndicator ? " bei " : " ")
                                    + ConditionText.value(one.left(), check.value(), stock.currency());
                        }
                        double apart = (check.value() / check.target() - 1) * 100;
                        yield left + " " + percent(Math.abs(apart)) + (apart >= 0 ? " über " : " unter ") + ConditionText.right(one, one.right(), Place.AFTER_OVER);
                    }
                });
            }
        }
    }

    private static void sector(List<String> parts, MarketFacts market, StockFacts stock) {
        double change = market.sectorChange(stock, 1, 0);
        if (!Double.isNaN(change)) parts.add("Branche " + BriefingText.signed(change));
    }

    private static void losses(List<String> parts, MarketFacts market, StockFacts stock) {
        double days = market.value(stock, Measure.FALLING_DAYS, 0);
        if (days >= 3) parts.add(whole(days) + " Verlusttage in Folge");
    }

    private static void known(List<String> parts, double change, String since) {
        if (!Double.isNaN(change)) parts.add(BriefingText.signed(change) + since);
    }

    private static double rsi(MarketFacts market, StockFacts stock) {
        return SearchRun.value(Operand.of(ReadySearches.RSI), market, stock, 0);
    }

    private static LocalDate highDay(MarketFacts market, StockFacts stock) {
        int best = 0;
        int from = market.ahead(stock);
        for (int i = 0; i < StockFacts.QUARTER; i++) if (stock.close(from + i) > stock.close(from + best)) best = i;
        return stock.day(from + best);
    }

    private static LocalDate day(MarketFacts market, StockFacts stock, int back) {
        return stock.day(market.ahead(stock) + back);
    }

    private static String when(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, day);
        return days <= 1 ? BriefingText.until(day, today) : "am " + WEEKDAY.format(day);
    }

    private static String percent(double value) {
        return BriefingText.percent(value);
    }

    private static String whole(double value) {
        return BriefingText.number(value, 0);
    }
}
