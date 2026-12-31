package com.aresstack.aitrader.analysis.research.indexes;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The course of a line of business where no index stands for it, computed from its companies. It is no official index, and
 * whoever shows it says so. The rules, for the user in docs/oberflaeche/marktuebersicht.md:
 *
 * <ul>
 * <li>Every day adds what the companies did on average since the trading day before. Each counts with what it was worth
 * then, its shares of today at the price of that day, so the line moves like an investment in all of them. When too many of
 * these values are unknown ({@link MarketFacts#SIZES_KNOWN}) every company counts the same; otherwise one without is left out.
 * <li>There is a line from {@link #MINIMUM} companies on, when they are at least half of those the line of business has.
 * <li>A day counts when at least half of the companies, and no fewer than that minimum, have a price on it and an earlier one.
 * <li>A company without a price on a day is left out of that day, and its next price makes up for it. A new one takes part
 * from its second day on, so that it does not move the line by joining.
 * </ul>
 *
 * @param facts  the days of the line, the first one at 100; its points are no prices
 * @param shares how many companies it is computed from
 * @param of     how many the line of business has among those whose prices are kept
 * @param sized  whether larger companies count more
 */
public record BranchCourse(StockFacts facts, int shares, int of, boolean sized) {
    /** Fewer companies are single shares and no line of business. */
    public static final int MINIMUM = 3;
    private static final double START = 100;

    /**
     * @param name      of the line of business
     * @param companies its companies with their days
     * @param of        how many it has, whether their days are known or not
     * @param home      the market they are in: it says which day is the last one and what each company is worth
     * @return empty when too few of them are known
     */
    public static Optional<BranchCourse> of(String name, Collection<StockFacts> companies, int of, MarketFacts home) {
        if (home.session() == null) return Optional.empty();
        List<Share> known = companies.stream().map(company -> new Share(company, home)).filter(share -> share.days > 1).toList();
        List<Share> valued = known.stream().filter(share -> share.worth > 0).toList();
        boolean sized = valued.size() >= known.size() * MarketFacts.SIZES_KNOWN;
        List<Share> shares = sized ? valued : known;
        if (shares.size() < MINIMUM || shares.size() * 2 < of) return Optional.empty();
        List<DailyBar> days = days(shares, sized, home.session());
        if (days.size() < 2) return Optional.empty();
        String id = "branch:" + name;
        DailySeries series = new DailySeries(id, id, "", name, "", new Listing(new ListingId(id), id, "", "", "", BigDecimal.ONE), false,
                days.getFirst().session(), days, home.readAt().orElse(Instant.EPOCH));
        // While the market is open the last day is not over for this line either.
        boolean over = home.dayOver() || days.getLast().session().isBefore(home.session());
        return Optional.of(new BranchCourse(new StockFacts(id, name, series, null, null, over ? 1 : Double.NaN), shares.size(), of, sized));
    }

    private static List<DailyBar> days(List<Share> shares, boolean sized, LocalDate until) {
        int needed = Math.max(MINIMUM, (shares.size() + 1) / 2);
        List<DailyBar> days = new ArrayList<>();
        double level = START;
        while (true) {
            LocalDate day = null;
            for (Share share : shares) if (share.day() != null && (day == null || share.day().isBefore(day))) day = share.day();
            if (day == null || day.isAfter(until)) return days;
            int priced = 0, moved = 0;
            double sum = 0, weights = 0;
            for (Share share : shares) {
                if (!day.equals(share.day())) continue;
                priced++;
                if (Double.isNaN(share.last)) continue;
                moved++;
                double weight = sized ? share.worth * share.last : 1;
                sum += weight * (share.close() / share.last - 1);
                weights += weight;
            }
            boolean first = days.isEmpty(), counts = (first ? priced : moved) >= needed;
            if (counts) {
                if (!first) level *= 1 + sum / weights;
                BigDecimal points = BigDecimal.valueOf(level);
                days.add(new DailyBar(day, points, points, points, points, null));
            }
            for (Share share : shares) if (day.equals(share.day())) share.pass(counts);
        }
    }

    /** One company on the way through its days, from the oldest to the newest. */
    private static final class Share {
        private final StockFacts facts;
        /** How many it has up to the market's last one. */
        private final int days;
        /** What the company is worth per unit of its price; NaN when unknown. */
        private final double worth;
        /** The day it has come to, counted back from its newest one. */
        private int back;
        /** Its price on the last day that counted; NaN before the first one. */
        private double last = Double.NaN;

        Share(StockFacts facts, MarketFacts home) {
            this.facts = facts;
            int ahead = 0;
            while (ahead < facts.size() && facts.day(ahead).isAfter(home.session())) ahead++;
            days = facts.size() - ahead;
            worth = days == 0 ? Double.NaN : home.size(facts) / facts.close(ahead);
            back = facts.size() - 1;
            skipUnpriced();
        }

        /** Null after its newest day. */
        LocalDate day() {
            return facts.day(back);
        }

        double close() {
            return facts.close(back);
        }

        void pass(boolean counted) {
            if (counted) last = close();
            back--;
            skipUnpriced();
        }

        private void skipUnpriced() {
            while (back >= 0 && !(close() > 0)) back--;
        }
    }
}
