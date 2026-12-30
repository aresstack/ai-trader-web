package com.aresstack.aitrader.domain.journal;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * What a number of finished trades add up to. Amounts are euros after the known fees.
 *
 * @param count      finished trades with a known result
 * @param gains      those that ended above zero
 * @param meanGain   mean of the gains; zero without any
 * @param meanLoss   mean of the losses as a positive amount; zero without any
 * @param perRisk    mean result per euro of planned risk; {@code null} when no trade had a stop
 * @param risked     trades with a planned stop below the purchase
 * @param gainDays   how long a winner is usually held (median, in days); {@code NaN} without any
 * @param lossDays   the same for losers
 * @param stops      trades with a planned stop
 * @param broken     of these, the ones held on below it
 */
public record JournalFigures(int count, int gains, double total, double fees, double meanGain, double meanLoss, Double perRisk, int risked,
                             double gainDays, double lossDays, int stops, int broken) {
    /** With fewer trades than this a figure says more about luck than about the user. */
    public static final int ENOUGH = 20;
    /** Below this it says nothing at all. */
    public static final int FEW = 5;

    public static JournalFigures of(Collection<JournalTrade> trades) {
        List<JournalTrade> counted = trades.stream().filter(JournalTrade::counted).toList();
        List<JournalTrade> gains = counted.stream().filter(JournalFigures::gain).toList();
        List<JournalTrade> losses = counted.stream().filter(trade -> !gain(trade)).toList();
        List<BigDecimal> perRisk = counted.stream().map(JournalTrade::perRisk).filter(Objects::nonNull).toList();
        return new JournalFigures(counted.size(), gains.size(), sum(counted, JournalTrade::result), sum(counted, JournalTrade::fees),
                gains.isEmpty() ? 0 : sum(gains, JournalTrade::result) / gains.size(), losses.isEmpty() ? 0 : -sum(losses, JournalTrade::result) / losses.size(),
                perRisk.isEmpty() ? null : perRisk.stream().mapToDouble(BigDecimal::doubleValue).average().orElseThrow(), perRisk.size(),
                median(gains, JournalTrade::days), median(losses, JournalTrade::days),
                (int) counted.stream().filter(trade -> trade.stop() != null).count(),
                (int) counted.stream().filter(trade -> trade.stopOutcome() == JournalTrade.StopOutcome.BROKEN).count());
    }

    static boolean gain(JournalTrade trade) {
        return trade.result().signum() > 0;
    }

    static double sum(Collection<JournalTrade> trades, Function<JournalTrade, BigDecimal> what) {
        return trades.stream().map(what).reduce(BigDecimal.ZERO, BigDecimal::add).doubleValue();
    }

    static double median(Collection<JournalTrade> trades, ToDoubleFunction<JournalTrade> what) {
        double[] values = trades.stream().mapToDouble(what).sorted().toArray();
        if (values.length == 0) return Double.NaN;
        int middle = values.length / 2;
        return values.length % 2 == 1 ? values[middle] : (values[middle - 1] + values[middle]) / 2;
    }

    public int losses() {
        return count - gains;
    }

    /** Share of the trades that gained, in percent. */
    public double hitRate() {
        return count == 0 ? 0 : 100.0 * gains / count;
    }

    /** What a trade brought on average. */
    public double mean() {
        return count == 0 ? 0 : total / count;
    }

    /** The share of trades that has to gain so that gains and losses of this size are even; {@code NaN} without both. */
    public double neededHitRate() {
        return meanGain <= 0 || meanLoss <= 0 ? Double.NaN : 100 * meanLoss / (meanGain + meanLoss);
    }

    /** How far these figures can be trusted; empty when there are enough trades. */
    public String caution() {
        if (count >= ENOUGH) return "";
        if (count == 0) return "Noch kein abgeschlossenes Geschäft.";
        return "Erst " + JournalText.trades(count) + ". " + (count < FEW ? "Daraus lässt sich noch nichts ablesen." : "Das kann noch Zufall sein, ab etwa "
                + ENOUGH + " wird es aussagekräftig.");
    }
}
