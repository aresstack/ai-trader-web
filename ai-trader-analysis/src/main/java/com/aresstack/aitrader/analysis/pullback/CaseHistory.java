package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import com.aresstack.aitrader.domain.pullback.SimilarCases.Outcome;
import com.aresstack.aitrader.domain.pullback.SimilarCases.Recovery;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Looks up what became of earlier falls like the present one in the daily prices of a whole market:
 * falls of the same size over the same span, with or without the market, on the same side of the
 * 200-day average. Next to it stands what the same stocks usually did, because in a rising market
 * every stretch looks good.
 *
 * <p>Counted with care: a stock counts once per fall, not once per day of it, and one day of a crash
 * that took everything down counts at most {@value #PER_DAY} times.
 */
final class CaseHistory {
    /** Smaller falls happen all the time and have nothing to tell. */
    static final double SMALLEST = 2;
    private static final double[] BAND = {0.7, 1.5};
    private static final double[] WIDE_BAND = {0.5, 2};
    /** Part of a fall the market has to explain before it counts as one with the market. */
    private static final double WITH_MARKET = 0.5;
    static final int PER_DAY = 5;
    private static final int APART = 5;
    /** Sessions after which a fall from the year's high may count again although there was no new high. */
    private static final int HIGH_APART = 60;
    /** How often the measure of following the market is renewed along the years. */
    private static final int RENEWED = 21;

    /** A fall in the past: which stock, from which bar to which, how large. */
    private record Case(PriceBars bars, int from, int at, double percent) { }

    /** One stock's falls of one span: where, how large, whether with the market. */
    private record Falls(PriceBars bars, int[] at, float[] percent, boolean[] withMarket) { }

    /**
     * @param withMarket whether the market explains at least half of the fall
     * @param above      whether the stock stands above its 200-day average; null when that is unknown
     */
    record Query(PullbackSpan span, double percent, boolean withMarket, Boolean above) { }

    private final List<PriceBars> stocks;
    private final Decomposer market;
    private final Map<PullbackSpan, List<Falls>> known = new HashMap<>();

    /** @param stocks every stock of the market, also the one that is asked about */
    CaseHistory(List<PriceBars> stocks, Decomposer market) {
        this.stocks = List.copyOf(stocks);
        this.market = market;
    }

    /** Null when the fall is too small for the question to make sense. */
    synchronized SimilarCases find(Query query) {
        if (query.percent() > -SMALLEST) return null;
        SimilarCases exact = study(query, BAND, query.above() != null);
        if (exact.enough()) return exact;
        // Better the same size in any trend than another size.
        SimilarCases anyTrend = study(query, BAND, false);
        if (anyTrend.enough()) return anyTrend;
        SimilarCases wide = study(query, WIDE_BAND, false);
        return wide.count() > exact.count() ? wide : exact;
    }

    private SimilarCases study(Query query, double[] band, boolean sameTrend) {
        double smallest = query.percent() * band[0], largest = query.percent() * band[1];
        List<Case> cases = new ArrayList<>();
        for (Falls falls : known.computeIfAbsent(query.span(), this::falls)) {
            if (query.span() == PullbackSpan.HIGH) fromHigh(falls, query, sameTrend, cases);
            else within(falls, query, smallest, largest, sameTrend, cases);
        }
        return summary(fewPerDay(cases, query.percent()), basis(query, band, sameTrend));
    }

    private void within(Falls falls, Query query, double smallest, double largest, boolean sameTrend, List<Case> cases) {
        int free = 0;
        for (int i = 0; i < falls.at().length; i++) {
            int at = falls.at()[i];
            double percent = falls.percent()[i];
            if (at < free || percent > smallest || percent < largest || falls.withMarket()[i] != query.withMarket()) continue;
            if (sameTrend && above(falls.bars(), at) != query.above()) continue;
            cases.add(new Case(falls.bars(), at - query.span().sessions(), at, percent));
            free = at + Math.max(APART, query.span().sessions());
        }
    }

    /** The first day on which a stock has lost as much from its high as this one has now; again only after a new high or a long time. */
    private void fromHigh(Falls falls, Query query, boolean sameTrend, List<Case> cases) {
        PriceBars bars = falls.bars();
        double wanted = query.percent() / 100;
        boolean ready = true;
        int last = -HIGH_APART;
        for (int i = PriceBars.SLOW; i < bars.size(); i++) {
            double below = bars.belowHigh(i);
            if (below > -0.01) ready = true;
            if (below > wanted || !ready && i - last < HIGH_APART) continue;
            boolean fresh = bars.belowHigh(i - 1) > wanted;
            if (!fresh) continue;
            ready = false;
            last = i;
            // A single day far beyond the size is another kind of fall.
            if (below < wanted * BAND[1]) continue;
            if (sameTrend && above(bars, i) != query.above()) continue;
            int high = bars.highest(i);
            if (withMarket(bars, high, i) != query.withMarket()) continue;
            cases.add(new Case(bars, high, i, below * 100));
        }
    }

    private static boolean above(PriceBars bars, int at) {
        return bars.close(at) >= bars.average(at, PriceBars.SLOW);
    }

    /** Every day on which a stock had lost enough over the span. For falls from the high the days depend on the size asked for. */
    private List<Falls> falls(PullbackSpan span) {
        List<Falls> all = new ArrayList<>();
        for (PriceBars bars : stocks) {
            if (span == PullbackSpan.HIGH) {
                all.add(new Falls(bars, null, null, null));
                continue;
            }
            int sessions = span.sessions();
            int[] at = new int[bars.size()];
            float[] percent = new float[bars.size()];
            boolean[] with = new boolean[bars.size()];
            int count = 0;
            int[] days = market.days(bars);
            double beta = 1;
            int measured = -RENEWED;
            // The newest day is the fall itself, not a case.
            for (int i = PriceBars.SLOW; i < bars.size() - 1; i++) {
                double change = bars.change(i - sessions, i);
                if (change * 100 > -SMALLEST * WIDE_BAND[0]) continue;
                if (i - measured >= RENEWED) {
                    beta = market.beta(bars, days, i - sessions);
                    measured = i;
                }
                at[count] = i;
                percent[count] = (float) (change * 100);
                with[count++] = beta * market.moved(days, i - sessions, i) <= change * WITH_MARKET;
            }
            all.add(new Falls(bars, Arrays.copyOf(at, count), Arrays.copyOf(percent, count), Arrays.copyOf(with, count)));
        }
        return all;
    }

    private boolean withMarket(PriceBars bars, int from, int to) {
        if (from >= to) return false;
        int[] days = market.days(bars);
        return market.beta(bars, days, from) * market.moved(days, from, to) <= bars.change(from, to) * WITH_MARKET;
    }

    /** Whether the market explains at least half of a fall, the way the cases are told apart. */
    static boolean withMarket(double total, double fromMarket) {
        return total < 0 && fromMarket <= total * WITH_MARKET;
    }

    private static List<Case> fewPerDay(List<Case> cases, double percent) {
        Map<Integer, List<Case>> byDay = new HashMap<>();
        for (Case each : cases) byDay.computeIfAbsent(each.bars().epoch(each.at()), day -> new ArrayList<>()).add(each);
        List<Case> kept = new ArrayList<>();
        for (List<Case> day : byDay.values()) {
            if (day.size() > PER_DAY) day.sort(Comparator.comparingDouble(each -> Math.abs(each.percent() - percent)));
            kept.addAll(day.subList(0, Math.min(PER_DAY, day.size())));
        }
        return kept;
    }

    private static SimilarCases summary(List<Case> cases, String basis) {
        // Only cases old enough for the shortest look ahead are cases at all.
        List<Case> usable = cases.stream().filter(each -> !Double.isNaN(each.bars().after(each.at(), SimilarCases.HORIZONS.getFirst()))).toList();
        if (usable.isEmpty()) return SimilarCases.none(basis);
        List<Outcome> outcomes = new ArrayList<>();
        for (int horizon : SimilarCases.HORIZONS) outcomes.add(outcome(usable, horizon));
        LocalDate from = usable.stream().map(each -> each.bars().day(each.at())).min(Comparator.naturalOrder()).orElseThrow();
        LocalDate to = usable.stream().map(each -> each.bars().day(each.at())).max(Comparator.naturalOrder()).orElseThrow();
        return new SimilarCases(usable.size(), (int) usable.stream().map(Case::bars).distinct().count(), from, to, basis, outcomes, recovery(usable));
    }

    /** After how many sessions half of the cases stood again where they had stood before; null while too few are a year old. */
    private static Recovery recovery(List<Case> cases) {
        List<Integer> needed = new ArrayList<>();
        int old = 0;
        for (Case each : cases) {
            PriceBars bars = each.bars();
            if (each.at() + Recovery.WITHIN >= bars.size()) continue;
            old++;
            double before = bars.close(each.from());
            for (int i = each.at() + 1; i <= each.at() + Recovery.WITHIN; i++) {
                if (bars.close(i) < before) continue;
                needed.add(i - each.at());
                break;
            }
        }
        if (old < SimilarCases.ENOUGH) return null;
        needed.sort(Comparator.naturalOrder());
        int half = (old + 1) / 2;
        return new Recovery(old, (double) needed.size() / old, needed.size() < half ? 0 : needed.get(half - 1));
    }

    private static Outcome outcome(List<Case> cases, int horizon) {
        double[] changes = cases.stream().mapToDouble(each -> each.bars().after(each.at(), horizon)).filter(value -> !Double.isNaN(value)).sorted().toArray();
        double usual = 0, usualHigher = 0;
        int counted = 0;
        for (Case each : cases) {
            if (Double.isNaN(each.bars().after(each.at(), horizon))) continue;
            PriceBars.Usual same = each.bars().usual(horizon);
            if (same.count() == 0) continue;
            usual += same.mean();
            usualHigher += same.higher();
            counted++;
        }
        if (changes.length == 0) return new Outcome(horizon, 0, 0, 0, 0, 0, 0, 0);
        return new Outcome(horizon, changes.length, (double) Arrays.stream(changes).filter(value -> value > 0).count() / changes.length,
                Arrays.stream(changes).average().orElse(0) * 100, Decomposer.median(changes) * 100, changes[0] * 100,
                counted == 0 ? 0 : usual / counted * 100, counted == 0 ? 0 : usualHigher / counted);
    }

    private static String basis(Query query, double[] band, boolean sameTrend) {
        double from = Math.abs(query.percent()) * band[0], to = Math.abs(query.percent()) * band[1];
        String size = query.span() == PullbackSpan.HIGH ? "erstmals " + figure(Math.abs(query.percent())) + " % unter dem 52-Wochen-Hoch"
                : "Rückgang um " + figure(from) + " bis " + figure(to) + " % " + switch (query.span()) {
                    case TODAY -> "an einem Tag";
                    case THREE_DAYS -> "in 3 Tagen";
                    case WEEK -> "in einer Woche";
                    default -> "in einem Monat";
                };
        return size + (query.withMarket() ? ", mit dem Markt" : ", nicht vom Markt mitgezogen")
                + (sameTrend ? query.above() ? ", über dem 200-Tage-Schnitt" : ", unter dem 200-Tage-Schnitt" : "");
    }

    private static String figure(double value) {
        return String.format(Locale.GERMANY, value < 10 ? "%.1f" : "%.0f", value);
    }
}
