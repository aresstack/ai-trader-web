package com.aresstack.aitrader.analysis.research.screener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.ToDoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One condition of a locally computed screener. The codes are those of the Finviz screener, so
 * a profile taken from a Finviz link is computed with the same thresholds; two further codes
 * exist only here ({@code x_sma200_up}, {@code x_atrloss_o<n>}).
 *
 * @param code   the filter code as stored in the profile
 * @param label  the condition in the user's language
 * @param volume true when the condition needs the home market's volume
 */
public record LocalFilter(String code, String label, boolean volume, ToDoubleFunction<StockMetrics> figure, double threshold, boolean above) {
    public enum Verdict { PASS, FAIL, UNKNOWN }

    private static final Pattern INDEX = Pattern.compile("idx_([a-z0-9]+)");
    private static final Pattern RSI = Pattern.compile("ta_rsi_(os|ob)(\\d+)");
    private static final Pattern SMA = Pattern.compile("ta_sma(20|50|200)_(pa|pb)(\\d*)");
    private static final Pattern CHANGE = Pattern.compile("ta_change_(u|d)(\\d*)");
    private static final Pattern VOLUME = Pattern.compile("sh_(avgvol|curvol)_(o|u)(\\d+)");
    private static final Pattern RELATIVE = Pattern.compile("sh_relvol_(o|u)(\\d+(?:\\.\\d+)?)");
    private static final Pattern PRICE = Pattern.compile("sh_price_(o|u)(\\d+)");
    private static final Pattern ATR_LOSS = Pattern.compile("x_atrloss_o(\\d+(?:\\.\\d+)?)");
    private static final String SMA_RISING = "x_sma200_up";

    /** Unknown when the figure is missing, or when it is a volume of a foreign venue. */
    public Verdict test(StockMetrics metrics) {
        if (volume && !metrics.homeVolume()) return Verdict.UNKNOWN;
        double value = figure.applyAsDouble(metrics);
        if (Double.isNaN(value)) return Verdict.UNKNOWN;
        return (above ? value > threshold : value < threshold) ? Verdict.PASS : Verdict.FAIL;
    }

    /** The index part of an index filter such as {@code idx_sp500}; empty for any other code. */
    public static Optional<String> index(String code) {
        Matcher matcher = INDEX.matcher(code.toLowerCase(Locale.ROOT));
        return matcher.matches() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    /** The first index filter among the codes. */
    public static Optional<String> index(List<String> codes) {
        return codes.stream().map(LocalFilter::index).flatMap(Optional::stream).findFirst();
    }

    /**
     * The conditions of a profile without its index filter.
     *
     * @throws IllegalArgumentException when a code cannot be computed from daily bars; the message names it
     */
    public static List<LocalFilter> parse(List<String> codes) {
        List<LocalFilter> filters = new ArrayList<>();
        for (String code : codes) {
            if (index(code).isPresent()) continue;
            filters.add(parse(code));
        }
        return filters;
    }

    public static LocalFilter parse(String code) {
        String value = code.toLowerCase(Locale.ROOT);
        Matcher rsi = RSI.matcher(value);
        if (rsi.matches()) {
            boolean over = rsi.group(1).equals("ob");
            return new LocalFilter(code, "RSI (14) " + (over ? "über " : "unter ") + rsi.group(2), false, StockMetrics::rsi,
                    Double.parseDouble(rsi.group(2)), over);
        }
        Matcher sma = SMA.matcher(value);
        if (sma.matches()) {
            int period = Integer.parseInt(sma.group(1));
            boolean over = sma.group(2).equals("pa");
            double percent = sma.group(3).isEmpty() ? 0 : Double.parseDouble(sma.group(3));
            String label = "Kurs " + (over ? "über" : "unter") + " SMA " + period + (sma.group(3).isEmpty() ? "" : " (mind. " + sma.group(3) + " %)");
            ToDoubleFunction<StockMetrics> distance = metrics -> metrics.distance(switch (period) {
                case 20 -> metrics.sma20();
                case 50 -> metrics.sma50();
                default -> metrics.sma200();
            });
            return new LocalFilter(code, label, false, distance, over ? percent : -percent, over);
        }
        Matcher change = CHANGE.matcher(value);
        if (change.matches()) {
            boolean up = change.group(1).equals("u");
            double percent = change.group(2).isEmpty() ? 0 : Double.parseDouble(change.group(2));
            String side = up ? "Tagesgewinn" : "Tagesverlust";
            return new LocalFilter(code, change.group(2).isEmpty() ? side : side + " über " + change.group(2) + " %", false,
                    StockMetrics::change, up ? percent : -percent, up);
        }
        Matcher volume = VOLUME.matcher(value);
        if (volume.matches()) {
            boolean average = volume.group(1).equals("avgvol");
            boolean over = volume.group(2).equals("o");
            long thousands = Long.parseLong(volume.group(3));
            String label = (average ? "Durchschnittliches Tagesvolumen" : "Tagesvolumen") + (over ? " über " : " unter ")
                    + thousands(thousands) + " Aktien" + (average ? " (3 Monate)" : "");
            return new LocalFilter(code, label, true, average ? StockMetrics::averageVolume : StockMetrics::volume, thousands * 1000d, over);
        }
        Matcher relative = RELATIVE.matcher(value);
        if (relative.matches()) {
            boolean over = relative.group(1).equals("o");
            return new LocalFilter(code, "Relatives Volumen " + (over ? "über " : "unter ") + relative.group(2).replace('.', ','), true,
                    StockMetrics::relativeVolume, Double.parseDouble(relative.group(2)), over);
        }
        Matcher price = PRICE.matcher(value);
        if (price.matches()) {
            boolean over = price.group(1).equals("o");
            return new LocalFilter(code, "Kurs " + (over ? "über " : "unter ") + price.group(2), false, StockMetrics::close,
                    Double.parseDouble(price.group(2)), over);
        }
        Matcher atrLoss = ATR_LOSS.matcher(value);
        if (atrLoss.matches()) {
            return new LocalFilter(code, "Tagesverlust über " + atrLoss.group(1).replace('.', ',') + " ATR", false, StockMetrics::lossInAtr,
                    Double.parseDouble(atrLoss.group(1)), true);
        }
        if (value.equals(SMA_RISING)) {
            return new LocalFilter(code, "SMA 200 steigt (gegenüber einem Monat zuvor)", false, StockMetrics::sma200Trend, 0, true);
        }
        throw new IllegalArgumentException("Der Filter " + code + " lässt sich aus Tageskursen nicht selbst berechnen. Berechenbar sind: "
                + "Index (idx_…), Kurs zu SMA 20/50/200 (ta_sma200_pa), RSI (ta_rsi_os40), Tagesveränderung (ta_change_d2), "
                + "Volumen (sh_avgvol_o2000, sh_curvol_…, sh_relvol_…), Kurs (sh_price_…), x_sma200_up, x_atrloss_o2.");
    }

    /** The codes state volumes in thousands: 2000 is 2 million shares. */
    private static String thousands(long value) {
        if (value >= 1000 && value % 100 == 0) {
            return (value % 1000 == 0 ? String.valueOf(value / 1000) : (value / 1000) + "," + (value % 1000) / 100) + " Mio.";
        }
        return value + " Tsd.";
    }
}
