package com.aresstack.aitrader.application.ideas.depots;

import com.aresstack.aitrader.application.ideas.IdeaFacts;
import com.aresstack.aitrader.application.ideas.IdeaFollower;
import com.aresstack.aitrader.application.ideas.IdeaMarkets;
import com.aresstack.aitrader.application.ideas.TradeSize;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.ProductOutcome;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.practice.PracticeFees;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Goes through the idea book day by day and lets each advisor invest its play money.
 *
 * <p>The rules are the same for all of them: at most {@value #PLACES} positions, at most {@value #A_DAY} purchases a day, a fifth of the
 * money in one position and at most {@value #LOSS} € lost when its stop is reached. A position is sold when its idea ends. An advisor
 * decides on the day an idea comes up, by what the idea said on that day, and with money that was there the evening before; so
 * no purchase knows anything that came later.
 *
 * <p>Purchase and sale are at the prices of the book, so a depot never tells another story than the idea behind it.
 */
public final class DepotReplay {
    static final int PLACES = 5, A_DAY = 2, LOSS = 200;
    private static final PracticeFees FEES = PracticeFees.USUAL;
    /** How much fits: the loss at the stop, the fees in it, and the money in one position. */
    private static final TraderProfile SIZES = TraderProfile.standard().withLossPerTrade(Money.eur(LOSS + ".00"))
            .withStakePerTrade(Money.eur(new BigDecimal(AdvisorDepots.START / PLACES).setScale(2).toPlainString()));
    private static final Money BOTH_FEES = Money.eur(FEES.minimum().multiply(BigDecimal.TWO).toPlainString());

    private final List<IdeaEntry> entries;
    private final IdeaMarkets markets;
    private final IdeaFacts facts;
    private final TraderProfile.Product product;
    private final ZoneId zone;
    private final Map<String, List<DailyBar>> bars = new HashMap<>();

    private DepotReplay(List<IdeaEntry> entries, IdeaMarkets markets, IdeaFacts facts, TraderProfile.Product product, ZoneId zone) {
        this.entries = entries;
        this.markets = markets;
        this.facts = facts;
        this.product = product;
        this.zone = zone;
    }

    /**
     * @param book    every idea ever written down, in any order
     * @param product what is bought when an idea offers it, else the share itself
     * @param zone    decides which day it is
     */
    public static AdvisorDepots of(Collection<IdeaEntry> book, IdeaMarkets markets, IdeaFacts facts, TraderProfile.Product product, ZoneId zone) {
        if (book.isEmpty()) return AdvisorDepots.none(product);
        List<IdeaEntry> entries = book.stream().sorted(Comparator.comparing((IdeaEntry entry) -> entry.idea().createdAt()).thenComparing(entry -> entry.idea().id())).toList();
        return new DepotReplay(entries, markets, facts, product, zone).run();
    }

    private AdvisorDepots run() {
        LocalDate since = day(entries.getFirst());
        Map<String, List<DepotTrade>> bought = new HashMap<>();
        for (DepotStyle style : DepotStyle.all()) bought.put(style.advisor(), purchases(style));
        List<DepotTrade> all = bought.values().stream().flatMap(List::stream).toList();
        // The latest purchases are younger than the latest prices.
        LocalDate last = Stream.concat(entries.stream().map(entry -> entry.outcome().day()), all.stream().map(DepotTrade::day)).max(Comparator.naturalOrder())
                .filter(newest -> newest.isAfter(since)).orElse(since);

        String home = home();
        List<DailyBar> index = markets.index(home);
        TreeSet<LocalDate> days = new TreeSet<>();
        index.forEach(bar -> days.add(bar.session()));
        for (DepotTrade trade : all) bars(trade.entry()).forEach(bar -> days.add(bar.session()));
        days.add(last);
        List<LocalDate> seen = List.copyOf(days.subSet(since, false, last, true));

        List<AdvisorDepot> depots = new ArrayList<>();
        for (DepotStyle style : DepotStyle.all()) {
            List<DepotTrade> trades = bought.get(style.advisor());
            depots.add(new AdvisorDepot(style.advisor(), cash(trades, last), trades.stream().sorted(Comparator.comparing(DepotTrade::bought).reversed()).toList(),
                    course(trades, since, seen)));
        }
        depots.sort(Comparator.comparing((AdvisorDepot depot) -> depot.trades().isEmpty()).thenComparing(Comparator.comparingDouble(AdvisorDepot::value).reversed()));
        List<DepotPoint> market = market(index, since, seen);
        return new AdvisorDepots(since, product, depots, market.isEmpty() ? "" : markets.indexName(home), market);
    }

    private LocalDate day(IdeaEntry entry) {
        return LocalDate.ofInstant(entry.idea().createdAt(), zone);
    }

    // ---- what one of them buys

    private List<DepotTrade> purchases(DepotStyle style) {
        TreeMap<LocalDate, List<IdeaEntry>> days = new TreeMap<>();
        for (IdeaEntry entry : entries) if (style.why(entry.idea()).isPresent()) days.computeIfAbsent(day(entry), day -> new ArrayList<>()).add(entry);
        List<DepotTrade> trades = new ArrayList<>();
        days.forEach((day, offered) -> {
            offered.sort(Comparator.comparing((IdeaEntry entry) -> !entry.idea().author().equals(style.advisor()))
                    .thenComparing(Comparator.comparingDouble((IdeaEntry entry) -> style.points(entry.idea())).reversed()).thenComparing(entry -> entry.idea().id()));
            int today = 0;
            for (IdeaEntry entry : offered) {
                List<DepotTrade> held = trades.stream().filter(trade -> trade.open() || !trade.day().isBefore(day)).toList();
                if (today == A_DAY || held.size() == PLACES) return;
                if (held.stream().anyMatch(trade -> trade.security().same(entry.idea().security()))) continue;
                Optional<DepotTrade> trade = purchase(style, entry, day, cash(trades, day.minusDays(1)));
                if (trade.isEmpty()) continue;
                trades.add(trade.get());
                today++;
            }
        });
        return trades;
    }

    /** The money left after these purchases, with what was sold until the end of a day. */
    private static double cash(List<DepotTrade> trades, LocalDate evening) {
        double cash = AdvisorDepots.START;
        for (DepotTrade trade : trades) {
            cash -= trade.paid();
            if (!trade.open() && !trade.day().isAfter(evening)) cash += trade.worth();
        }
        return cash;
    }

    private Optional<DepotTrade> purchase(DepotStyle style, IdeaEntry entry, LocalDate day, double cash) {
        TradeIdea idea = entry.idea();
        IdeaProduct wanted = idea.product(product).filter(one -> TraderProfile.CURRENCY.equals(one.currency())).orElse(null);
        // Nobody sells a share they do not have.
        if (wanted == null && idea.direction() == IdeaDirection.FALLING) return Optional.empty();
        double euros = wanted == null ? euros(idea) : 1;
        if (Double.isNaN(euros)) return Optional.empty();
        double price = wanted == null ? idea.levels().entry().doubleValue() * euros : wanted.price();
        Optional<PositionSize> size = wanted == null ? TradeSize.share(SIZES, idea.levels(), euros, BOTH_FEES) : TradeSize.product(SIZES, wanted, BOTH_FEES);
        double most = size.map(fits -> fits.quantity().doubleValue()).orElse(AdvisorDepots.START / PLACES / price);
        int pieces = (int) Math.floor(Math.min(most, (cash - FEES.minimum().doubleValue()) / price));
        if (pieces < 1) return Optional.empty();
        IdeaReason why = style.why(idea).orElseThrow();
        double now = wanted == null ? euros * share(idea, entry.outcome()) : sale(wanted, entry.outcome());
        double worth = pieces * now;
        // What has lapsed worthless is not sold any more.
        if (!entry.open() && worth > 0) worth -= fee(worth);
        return Optional.of(new DepotTrade(style.advisor(), entry, wanted == null ? TraderProfile.Product.SHARE : product, why, day, pieces, price,
                pieces * price + fee(pieces * price), entry.outcome().day().isBefore(day) ? day : entry.outcome().day(), now, Math.max(0, worth)));
    }

    private static double fee(double amount) {
        return FEES.of(BigDecimal.valueOf(amount)).doubleValue();
    }

    /** Euros for one unit of the share's currency: that of the day the idea was written down when it is known, else today's. */
    private double euros(TradeIdea idea) {
        if (TraderProfile.CURRENCY.equals(idea.security().currency())) return 1;
        for (IdeaProduct one : idea.products()) if (one.euros() != null) return one.euros();
        OptionalDouble now = facts.euros(idea.security().currency());
        return now.orElse(Double.NaN);
    }

    /** The price of the share an outcome speaks of, stated as it was before any split. */
    private static double share(TradeIdea idea, IdeaOutcome outcome) {
        return idea.levels().entry().doubleValue() * (1 + outcome.percent() / 100 * idea.direction().sign());
    }

    /** What the sale of a piece brings by the word of the book; right after the idea was written down, what the purchase would give back. */
    private static double sale(IdeaProduct product, IdeaOutcome outcome) {
        return outcome.product(product.kind()).map(ProductOutcome::price).orElseGet(() -> product.sale(product.share(), product.day(), null));
    }

    // ---- what it was worth on the way

    private List<DailyBar> bars(IdeaEntry entry) {
        return bars.computeIfAbsent(entry.idea().security().key(), key -> markets.bars(entry.idea().security()).map(IdeaMarkets.Bars::days).orElse(List.of()));
    }

    private List<DepotPoint> course(List<DepotTrade> trades, LocalDate since, List<LocalDate> days) {
        double[] values = new double[days.size()];
        java.util.Arrays.fill(values, AdvisorDepots.START);
        for (DepotTrade trade : trades) {
            Way way = new Way(trade);
            for (int i = 0; i < values.length; i++) {
                LocalDate day = days.get(i);
                if (day.isBefore(trade.bought())) continue;
                boolean sold = !trade.open() && !day.isBefore(trade.day());
                values[i] += (sold ? trade.worth() : trade.pieces() * way.piece(day)) - trade.paid();
            }
        }
        List<DepotPoint> course = new ArrayList<>(List.of(new DepotPoint(since, AdvisorDepots.START)));
        for (int i = 0; i < values.length; i++) course.add(new DepotPoint(days.get(i), values[i]));
        return course;
    }

    /**
     * What a piece would have brought on the days between purchase and sale, from the closing prices of the share. The book knows the
     * exchange rate and the quote of the last day; how far that is from the calculation is spread over the days before.
     */
    private final class Way {
        private final DepotTrade trade;
        private final TradeIdea idea;
        private final IdeaProduct product;
        private final TreeMap<LocalDate, Double> closes = new TreeMap<>();
        private final double off;

        Way(DepotTrade trade) {
            this.trade = trade;
            this.idea = trade.entry().idea();
            this.product = trade.product().orElse(null);
            List<DailyBar> days = bars(trade.entry());
            double factor = IdeaFollower.factor(idea, days);
            for (DailyBar bar : days) if (!bar.session().isBefore(trade.bought())) closes.put(bar.session(), bar.close().doubleValue() / factor);
            double calculated = calculated(share(idea, trade.entry().outcome()), trade.day());
            off = calculated > 0 ? trade.now() / calculated : 1;
        }

        private double calculated(double share, LocalDate day) {
            return product == null ? share * trade.price() / idea.levels().entry().doubleValue() : product.sale(share, day, null);
        }

        double piece(LocalDate day) {
            if (!day.isBefore(trade.day())) return trade.now();
            Map.Entry<LocalDate, Double> close = closes.floorEntry(day);
            double share = close == null ? idea.levels().entry().doubleValue() : close.getValue();
            double gone = (double) ChronoUnit.DAYS.between(trade.bought(), day) / Math.max(1, ChronoUnit.DAYS.between(trade.bought(), trade.day()));
            return calculated(share, day) * (1 + (off - 1) * gone);
        }
    }

    // ---- the index beside them

    /** The home market most of the ideas are from. */
    private String home() {
        Map<String, Integer> count = new TreeMap<>();
        for (IdeaEntry entry : entries) count.merge(entry.idea().security().market(), 1, Integer::sum);
        return count.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
    }

    private static List<DepotPoint> market(List<DailyBar> index, LocalDate since, List<LocalDate> days) {
        TreeMap<LocalDate, Double> closes = new TreeMap<>();
        index.forEach(bar -> closes.put(bar.session(), bar.close().doubleValue()));
        Map.Entry<LocalDate, Double> begin = closes.floorEntry(since);
        if (begin == null || begin.getKey().isBefore(since.minusDays(7))) return List.of();
        List<DepotPoint> course = new ArrayList<>(List.of(new DepotPoint(since, AdvisorDepots.START)));
        for (LocalDate day : days) course.add(new DepotPoint(day, AdvisorDepots.START * closes.floorEntry(day).getValue() / begin.getValue()));
        return course;
    }
}
