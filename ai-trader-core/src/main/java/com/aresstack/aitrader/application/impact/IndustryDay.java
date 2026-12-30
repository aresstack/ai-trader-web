package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.impact.CountryIndustries.Firm;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * What an industry did on its newest trading day, from the companies whose prices are stored. Every company counts the
 * same: there are no market values behind the lists of the countries.
 *
 * @param day     the newest day at least half of the companies with prices have
 * @param percent average move against the close before
 * @param count   companies with a price of that day
 */
public record IndustryDay(LocalDate day, double percent, int count) {
    /** Empty when no company of them has prices. */
    public static Optional<IndustryDay> of(Collection<Firm> firms, CaseMoves.Reaction prices) {
        Map<Firm, CaseMoves.Day> known = new LinkedHashMap<>();
        for (Firm firm : firms) prices.day(firm.isin()).ifPresent(day -> known.put(firm, day));
        if (known.isEmpty()) return Optional.empty();
        // A few shares whose prices are ahead of the others, or behind them, do not speak for the industry.
        LocalDate newest = known.values().stream().map(CaseMoves.Day::day).distinct().sorted(Collections.reverseOrder())
                .filter(day -> 2 * known.values().stream().filter(move -> !move.day().isBefore(day)).count() >= known.size())
                .findFirst().orElseThrow();
        double[] moves = known.values().stream().filter(move -> move.day().equals(newest)).mapToDouble(CaseMoves.Day::percent).toArray();
        double sum = 0;
        for (double move : moves) sum += move;
        return Optional.of(new IndustryDay(newest, sum / moves.length, moves.length));
    }
}
