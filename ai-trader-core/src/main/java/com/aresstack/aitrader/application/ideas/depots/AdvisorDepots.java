package com.aresstack.aitrader.application.ideas.depots;

import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The three advisors compared: what each of them made of the same play money with the same ideas.
 *
 * @param since      the day all of them began; {@code null} while the book is empty
 * @param product    what they buy when an idea offers it, else the share
 * @param depots     the one that is worth most first; who has not bought anything comes last
 * @param marketName the index beside them, e.g. "S&P 500"; empty without one
 * @param market     what the same money would be worth in that index
 */
public record AdvisorDepots(LocalDate since, TraderProfile.Product product, List<AdvisorDepot> depots, String marketName, List<DepotPoint> market) {
    /** What everybody began with, in euros. */
    public static final double START = 10_000;
    /** Two depots closer than that are level; the fees of a single purchase more or less put nobody ahead. */
    private static final double LEVEL = 25;

    public AdvisorDepots {
        depots = List.copyOf(depots);
        market = List.copyOf(market);
        marketName = marketName == null ? "" : marketName;
    }

    /** Before the first idea. */
    static AdvisorDepots none(TraderProfile.Product product) {
        return new AdvisorDepots(null, product, DepotStyle.all().stream().map(style -> new AdvisorDepot(style.advisor(), START, List.of(), List.of())).toList(), "", List.of());
    }

    public Optional<AdvisorDepot> of(String advisor) {
        return depots.stream().filter(depot -> depot.advisor().equals(advisor)).findFirst();
    }

    /** The place of a depot among those that have bought something, 1 for the best; depots that are level share theirs. 0 without a purchase. */
    public int place(AdvisorDepot depot) {
        return depot.trades().isEmpty() ? 0 : 1 + (int) investing().filter(other -> other.value() > depot.value() + LEVEL).count();
    }

    /** Whether somebody else has the same place. */
    public boolean shared(AdvisorDepot depot) {
        return investing().filter(other -> place(other) == place(depot)).count() > 1;
    }

    /** Whether there is anybody to compare with. */
    public boolean contest() {
        return investing().count() > 1;
    }

    private Stream<AdvisorDepot> investing() {
        return depots.stream().filter(depot -> !depot.trades().isEmpty());
    }

    /** What the index did since the beginning, in percent; empty without one. */
    public Optional<Double> marketPercent() {
        return market.isEmpty() ? Optional.empty() : Optional.of((market.getLast().value() / START - 1) * 100);
    }
}
