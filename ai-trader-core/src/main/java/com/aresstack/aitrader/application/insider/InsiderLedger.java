package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderSummary;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Published insider report lines of one issuer, with corrections as versions and a view "as known
 * at a point in time". A line only exists in a view from the moment its report was public, never
 * from the transaction day. The ledger counts and orders; it does not judge.
 */
public final class InsiderLedger {
    private final List<InsiderTransaction> lines;
    private final ZoneId filingZone;

    /** Filing days are days in New York, where the SEC accepts reports. */
    public InsiderLedger(List<InsiderTransaction> lines) {
        this(lines, ZoneId.of("America/New_York"));
    }

    /**
     * @param filingZone zone in which the source states the filing day a correction refers to
     */
    public InsiderLedger(List<InsiderTransaction> lines, ZoneId filingZone) {
        Map<String, InsiderTransaction> distinct = new LinkedHashMap<>();
        for (InsiderTransaction line : lines == null ? List.<InsiderTransaction>of() : lines) {
            distinct.putIfAbsent(line.filingId() + "#" + line.line(), line);
        }
        this.lines = List.copyOf(distinct.values());
        this.filingZone = filingZone;
    }

    public List<InsiderTransaction> lines() {
        return lines;
    }

    /** Everything published so far. */
    public List<InsiderRecord> records() {
        return records(null);
    }

    /**
     * The lines as they were publicly known at {@code knownAt}, newest publication first.
     * A correction replaces the lines of the report it corrects from its own publication on.
     *
     * @param knownAt null for everything published so far
     */
    public List<InsiderRecord> records(Instant knownAt) {
        List<InsiderTransaction> known = lines.stream()
                .filter(line -> knownAt == null || !line.publishedAt().isAfter(knownAt))
                .sorted(Comparator.comparing(InsiderTransaction::publishedAt).thenComparing(InsiderTransaction::filingId)
                        .thenComparingInt(InsiderTransaction::line))
                .toList();
        // Reports in publication order; a correction takes over the place of the report it corrects.
        Map<String, List<InsiderTransaction>> byFiling = new LinkedHashMap<>();
        for (InsiderTransaction line : known) byFiling.computeIfAbsent(line.filingId(), key -> new ArrayList<>()).add(line);
        Map<String, List<InsiderTransaction>> replaced = new LinkedHashMap<>();
        Map<String, Boolean> missing = new LinkedHashMap<>();
        Set<String> superseded = new LinkedHashSet<>();
        for (Map.Entry<String, List<InsiderTransaction>> filing : byFiling.entrySet()) {
            InsiderTransaction head = filing.getValue().get(0);
            if (!head.correction()) continue;
            String original = originalOf(head, byFiling, superseded);
            if (original == null) {
                missing.put(filing.getKey(), true);
                continue;
            }
            superseded.add(original);
            List<InsiderTransaction> history = new ArrayList<>(replaced.getOrDefault(original, List.of()));
            history.addAll(byFiling.get(original));
            replaced.put(filing.getKey(), history);
        }
        List<InsiderRecord> result = new ArrayList<>();
        for (Map.Entry<String, List<InsiderTransaction>> filing : byFiling.entrySet()) {
            if (superseded.contains(filing.getKey())) continue;
            List<InsiderTransaction> history = replaced.getOrDefault(filing.getKey(), List.of());
            for (InsiderTransaction line : filing.getValue()) {
                List<InsiderTransaction> earlier = history.stream().filter(old -> sameLine(old, line)).toList();
                result.add(new InsiderRecord(line, earlier, earlier.isEmpty() ? null : line.publishedAt(),
                        missing.getOrDefault(filing.getKey(), false)));
            }
        }
        result.sort(Comparator.comparing((InsiderRecord record) -> record.current().publishedAt()).reversed()
                .thenComparing(record -> record.current().filingId())
                .thenComparingInt(record -> record.current().line()));
        return result;
    }

    /** The report of the same person filed on the day the correction names; the latest one when several fit. */
    private String originalOf(InsiderTransaction correction, Map<String, List<InsiderTransaction>> byFiling,
                              Set<String> superseded) {
        if (correction.correctsFiledOn() == null) return null;
        String found = null;
        for (Map.Entry<String, List<InsiderTransaction>> filing : byFiling.entrySet()) {
            InsiderTransaction head = filing.getValue().get(0);
            if (filing.getKey().equals(correction.filingId()) || superseded.contains(filing.getKey())) continue;
            if (!head.personKey().equals(correction.personKey()) || !head.publishedAt().isBefore(correction.publishedAt())) continue;
            boolean planned = head.type() == InsiderTransactionType.PLANNED_SALE;
            if (planned != (correction.type() == InsiderTransactionType.PLANNED_SALE)) continue;
            if (head.publishedAt().atZone(filingZone).toLocalDate().equals(correction.correctsFiledOn())) found = filing.getKey();
        }
        return found;
    }

    /** Lines of a correction and its original belong together by position. */
    private static boolean sameLine(InsiderTransaction old, InsiderTransaction current) {
        return old.line() == current.line() && old.derivative() == current.derivative();
    }

    /**
     * Counts for the transaction days {@code from} to {@code to} (inclusive, null for open), as publicly
     * known at {@code knownAt}. Derivative lines of an exercise are not counted twice: the exercise is
     * counted once per report and person.
     */
    public InsiderSummary summary(LocalDate from, LocalDate to, Instant knownAt) {
        Set<String> buyers = new LinkedHashSet<>();
        Set<String> sellers = new LinkedHashSet<>();
        Map<String, String> names = new LinkedHashMap<>();
        Set<String> exercises = new LinkedHashSet<>();
        int purchases = 0, sales = 0, planned = 0, grants = 0, other = 0, unknown = 0;
        List<InsiderRecord> records = new ArrayList<>(records(knownAt));
        records.sort(Comparator.comparing((InsiderRecord record) -> record.current().transactionDate(),
                Comparator.nullsLast(Comparator.naturalOrder())));
        for (InsiderRecord record : records) {
            InsiderTransaction line = record.current();
            LocalDate day = line.transactionDate();
            if (day != null && ((from != null && day.isBefore(from)) || (to != null && day.isAfter(to)))) continue;
            if (day == null && (from != null || to != null)) continue;
            names.putIfAbsent(line.personKey(), line.person());
            switch (line.type()) {
                case PURCHASE -> { purchases++; buyers.add(line.personKey()); }
                case SALE -> { sales++; sellers.add(line.personKey()); }
                case PLANNED_SALE -> planned++;
                case OPTION_EXERCISE -> exercises.add(line.filingId() + "|" + line.personKey());
                case GRANT -> grants++;
                case OTHER -> other++;
                case UNKNOWN -> unknown++;
            }
        }
        return new InsiderSummary(from, to, buyers.stream().map(names::get).toList(),
                sellers.stream().map(names::get).toList(), purchases, sales, planned, exercises.size(), grants, other, unknown);
    }
}
