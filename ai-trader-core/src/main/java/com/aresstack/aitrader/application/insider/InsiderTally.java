package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.application.briefing.BriefingText;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Who bought and who sold shares of the own company in a period. Persons are counted, not reports; shares that belong
 * to the pay, options, gifts and taxes do not count. It says what happened and does not judge.
 *
 * @param span      how long the period is, as it stands after "In", e.g. "90 Tagen"; empty for everything known
 * @param bought    what the buyers paid together; null when one of the reports does not say it
 * @param sold      what the sellers got together; null when one of the reports does not say it
 * @param currency  of both sums; empty without one
 * @param announced how many sales are still to come
 */
public record InsiderTally(String span, int buyers, int sellers, BigDecimal bought, BigDecimal sold, String currency, int announced) {
    private static final BigDecimal EXACT = BigDecimal.valueOf(10_000), MILLION = BigDecimal.valueOf(1_000_000);

    static InsiderTally of(InsiderDeals deals, LocalDate from, String span) {
        List<InsiderDeal> counted = deals.all().stream().filter(deal -> !deal.day().isBefore(from)).toList();
        String currency = counted.stream().filter(deal -> deal.purchase() || deal.sale()).map(deal -> deal.line().currency()).findFirst().orElse("");
        return new InsiderTally(span, people(counted, InsiderDeal::purchase), people(counted, InsiderDeal::sale), sum(counted, InsiderDeal::purchase, currency),
                sum(counted, InsiderDeal::sale, currency), currency, (int) deals.all().stream().filter(deals::ahead).count());
    }

    private static int people(List<InsiderDeal> deals, Predicate<InsiderDeal> which) {
        Set<String> people = new HashSet<>();
        deals.stream().filter(which).forEach(deal -> people.add(deal.line().personKey()));
        return people.size();
    }

    private static BigDecimal sum(List<InsiderDeal> deals, Predicate<InsiderDeal> which, String currency) {
        BigDecimal sum = BigDecimal.ZERO;
        for (InsiderDeal deal : deals) {
            if (!which.test(deal)) continue;
            // With a gap, or in two currencies, it would be a wrong one.
            if (deal.value() == null || !deal.line().currency().equalsIgnoreCase(currency)) return null;
            sum = sum.add(deal.value());
        }
        return sum;
    }

    public boolean isEmpty() {
        return buyers == 0 && sellers == 0;
    }

    /** Everything in one sentence without its full stop, e.g. "In 90 Tagen haben 2 Insider für zusammen 1,5 Mio. $ gekauft, niemand hat verkauft". */
    public String text() {
        String when = span.isEmpty() ? "Bisher" : "In " + span;
        String later = announced == 0 ? "" : ". " + (announced == 1 ? "Ein Verkauf ist" : announced + " Verkäufe sind") + " angekündigt";
        if (isEmpty()) return when + " hat kein Insider gekauft oder verkauft" + later;
        String traded = when + " " + (buyers > 0 ? have(buyers) + sum(buyers, bought) + " gekauft" : have(sellers) + sum(sellers, sold) + " verkauft");
        String others = buyers == 0 ? ", niemand hat gekauft" : sellers == 0 ? ", niemand hat verkauft"
                : ", " + (sellers == 1 ? "einer hat" : sellers + " haben") + sum(sellers, sold) + " verkauft";
        return traded + others + later;
    }

    private static String have(int people) {
        return people == 1 ? "hat ein Insider" : "haben " + people + " Insider";
    }

    private String sum(int people, BigDecimal value) {
        return value == null || value.signum() <= 0 ? "" : " für " + (people == 1 ? "" : "zusammen ") + BriefingText.money(rounded(value), currency);
    }

    /** Below a million a sum is told in thousands, a small one exactly. */
    private static BigDecimal rounded(BigDecimal value) {
        return value.compareTo(EXACT) < 0 ? value.setScale(0, RoundingMode.HALF_UP)
                : value.compareTo(MILLION) < 0 ? value.movePointLeft(3).setScale(0, RoundingMode.HALF_UP).movePointRight(3) : value;
    }
}
