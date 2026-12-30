package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the insiders of one company have done, as deals instead of report lines, the newest first.
 *
 * <p>A sale is often reported twice: announced on the day of the order, and reported as done two days later. The
 * announcement counts only as long as nothing is known of the sale itself, and no longer than the authority takes it for.
 */
public final class InsiderDeals {
    /** So long an announcement is valid; whoever still wants to sell afterwards has to announce it again. */
    private static final int VALID_DAYS = 90;
    /** Words that follow a name and do not belong to it. */
    private static final Set<String> SUFFIXES = Set.of("jr", "sr", "ii", "iii", "iv", "phd", "md");

    private final List<InsiderDeal> all;
    private final LocalDate today;

    private InsiderDeals(List<InsiderDeal> all, LocalDate today) {
        this.all = all;
        this.today = today;
    }

    public static InsiderDeals of(List<InsiderRecord> records, LocalDate today) {
        return new InsiderDeals(InsiderDeal.of(records).stream().sorted(Comparator.comparing(InsiderDeal::day)
                .thenComparing(deal -> deal.line().publishedAt()).reversed()).toList(), today);
    }

    public List<InsiderDeal> all() {
        return all;
    }

    public LocalDate today() {
        return today;
    }

    /** Whether this sale is announced and still to come: nothing says that it has been done. */
    public boolean ahead(InsiderDeal deal) {
        if (deal.type() != InsiderTransactionType.PLANNED_SALE || deal.day().plusDays(VALID_DAYS).isBefore(today)) return false;
        return all.stream().noneMatch(sale -> sale.sale() && !sale.day().isBefore(deal.day()) && samePerson(sale, deal));
    }

    /** What else this person has done, the newest first. */
    public List<InsiderDeal> others(InsiderDeal deal) {
        return all.stream().filter(other -> !other.id().equals(deal.id()) && samePerson(other, deal)).toList();
    }

    /**
     * Who bought and who sold since a day.
     *
     * @param span how long that is, as it stands after "In", e.g. "90 Tagen"; empty for everything known
     */
    public InsiderTally tally(LocalDate from, String span) {
        return InsiderTally.of(this, from, span);
    }

    /** The two kinds of reports write a name differently: "DEMO ANNA M" sells what "Anna M. Demo" has announced. */
    static boolean samePerson(InsiderDeal one, InsiderDeal other) {
        if (one.line().personKey().equals(other.line().personKey())) return true;
        // With an id on both sides the ids decide.
        if (!one.line().personId().isEmpty() && !other.line().personId().isEmpty()) return false;
        Set<String> left = words(one.line().person()), right = words(other.line().person());
        return Math.min(left.size(), right.size()) >= 2 && (left.containsAll(right) || right.containsAll(left));
    }

    private static Set<String> words(String name) {
        return Arrays.stream(name.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{Nd}]+")).filter(word -> word.length() > 1 && !SUFFIXES.contains(word)).collect(Collectors.toSet());
    }
}
