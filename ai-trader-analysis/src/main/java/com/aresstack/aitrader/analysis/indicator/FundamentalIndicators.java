package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.domain.Candle;

import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Company figures as chart lines. A figure is stated once per fiscal year, so its line holds
 * that year's value flat across every candle of the year and jumps at the turn of the year;
 * a year the provider did not state stays empty. Reported years and the provider's estimates
 * are two lines, so an estimate is never mistaken for a reported value. Nothing is interpolated
 * and nothing is derived from the price.
 */
public final class FundamentalIndicators {
    private FundamentalIndicators() {
    }

    /** The provider's row that answers a figure type; empty when this security has none. */
    public static Optional<FundamentalHistory.Series> series(IndicatorType type, FundamentalHistory history) {
        if (history == null || !type.fundamental()) return Optional.empty();
        Predicate<String> matches = matcher(type);
        return history.series().stream().filter(series -> !series.mixedUnits())
                .filter(series -> matches.test(series.label().toLowerCase(Locale.ROOT))).findFirst();
    }

    /** Whether there is anything to draw for this figure. */
    public static boolean available(IndicatorType type, FundamentalHistory history) {
        return series(type, history).isPresent();
    }

    /**
     * @return the line of reported years ({@code value}) and the line of estimated years
     *         ({@code estimate}), both aligned with the candles
     */
    public static List<IndicatorLine> lines(IndicatorType type, List<Candle> candles, FundamentalHistory history, ZoneId zone) {
        double[] reported = new double[candles.size()];
        double[] estimated = new double[candles.size()];
        Arrays.fill(reported, Double.NaN);
        Arrays.fill(estimated, Double.NaN);
        Optional<FundamentalHistory.Series> series = series(type, history);
        if (series.isPresent()) {
            ZoneId where = zone == null ? ZoneId.systemDefault() : zone;
            for (int i = 0; i < candles.size(); i++) {
                if (candles.get(i).time() == null) continue;
                int year = candles.get(i).time().atZone(where).getYear();
                Optional<FundamentalHistory.Point> point = series.get().point(year);
                if (point.isEmpty()) continue;
                if (point.get().estimate()) estimated[i] = point.get().value().doubleValue();
                else reported[i] = point.get().value().doubleValue();
            }
        }
        String label = series.map(FundamentalHistory.Series::label).orElse(type.shortName());
        String unit = series.map(FundamentalHistory.Series::unit).filter(text -> !text.isEmpty()).map(text -> " " + text).orElse("");
        return List.of(new IndicatorLine("value", label + unit, reported, IndicatorLine.Style.STEP),
                new IndicatorLine("estimate", label + unit + " (Schätzung)", estimated, IndicatorLine.Style.DOTS));
    }

    private static Predicate<String> matcher(IndicatorType type) {
        return switch (type) {
            case FUND_REVENUE -> label -> label.startsWith("umsatz") && !label.contains("rendite") && !label.contains("je aktie");
            case FUND_NET_INCOME -> label -> label.contains("jahresüberschuss") || label.contains("konzernergebnis")
                    || label.equals("ergebnis") || label.equals("gewinn") || label.contains("ergebnis nach steuern");
            case FUND_EPS -> label -> label.contains("je aktie") && (label.contains("ergebnis") || label.contains("gewinn"));
            case FUND_DIVIDEND -> label -> label.contains("dividende") && !label.contains("rendite");
            case FUND_DIVIDEND_YIELD -> label -> label.contains("dividendenrendite");
            case FUND_PE -> label -> label.startsWith("kgv");
            case FUND_PB -> label -> label.startsWith("kbv");
            case FUND_PS -> label -> label.startsWith("kuv");
            case FUND_EQUITY_RATIO -> label -> label.contains("eigenkapitalquote");
            case FUND_CASH_FLOW -> label -> (label.contains("cashflow") || label.contains("cash flow") || label.contains("cash-flow"))
                    && !label.contains("je aktie");
            default -> label -> false;
        };
    }
}
