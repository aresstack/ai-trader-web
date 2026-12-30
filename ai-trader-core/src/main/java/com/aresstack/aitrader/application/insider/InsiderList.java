package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.application.list.ListOrder;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What a list shows of all deals known, and what it leaves out.
 *
 * @param shown in the order of the list
 * @param rest  the deals of the same period that are not among those the user wants to see
 * @param wider the next longer period in which there is something to show; empty when no longer one adds anything
 */
public record InsiderList(List<InsiderRow> shown, List<InsiderRow> rest, Optional<InsiderPeriod> wider) {
    /** So many kinds are named of what is left out. */
    private static final int NAMED = 3;

    public static InsiderList of(List<InsiderRow> rows, InsiderPeriod period, InsiderChoice choice, ListOrder<InsiderRow, InsiderColumn> order, LocalDate today) {
        Map<Boolean, List<InsiderRow>> within = within(rows, period, today).stream().collect(Collectors.partitioningBy(choice::takes));
        int here = within.get(true).size();
        Optional<InsiderPeriod> wider = Arrays.stream(InsiderPeriod.values()).filter(longer -> longer.compareTo(period) > 0)
                .filter(longer -> within(rows, longer, today).stream().filter(choice::takes).count() > here).findFirst();
        return new InsiderList(InsiderColumn.sorted(within.get(true), order), within.get(false), wider);
    }

    private static List<InsiderRow> within(List<InsiderRow> rows, InsiderPeriod period, LocalDate today) {
        LocalDate from = period.from(today);
        return rows.stream().filter(row -> !row.deal().day().isBefore(from)).toList();
    }

    /** What is left out, the most frequent kinds first, e.g. "5 weitere Meldungen: Aktien erhalten, Steuern bezahlt"; empty when nothing is. */
    public String restText() {
        if (rest.isEmpty()) return "";
        Map<String, Long> kinds = rest.stream().map(row -> InsiderWords.kind(row.deal().line())).collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        List<String> names = kinds.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).toList();
        return rest.size() + (rest.size() == 1 ? " weitere Meldung: " : " weitere Meldungen: ") + String.join(", ", names.subList(0, Math.min(NAMED, names.size())))
                + (names.size() > NAMED ? " und anderes" : "");
    }
}
