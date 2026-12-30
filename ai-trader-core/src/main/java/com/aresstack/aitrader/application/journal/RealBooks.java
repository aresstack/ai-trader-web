package com.aresstack.aitrader.application.journal;

import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalTrades;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Brings together what the bank reported while the program was running and what its files say. The same trade may be in
 * both; it is counted once, with the amounts of the file and the time of the order.
 */
final class RealBooks {
    private RealBooks() {
    }

    static List<JournalStore.Kept> with(List<JournalStore.Kept> live, List<JournalExecution> imported) {
        Map<String, JournalStore.Kept> books = new LinkedHashMap<>();
        // Between two starts every real depot is "past" until it reports again; that is no reason to call it so.
        live.forEach(kept -> books.put(kept.book().id(), new JournalStore.Kept(new JournalBook(kept.book().id(), kept.book().name(), false, false), kept.executions())));
        Map<String, List<JournalExecution>> files = new LinkedHashMap<>();
        for (JournalExecution execution : imported) files.computeIfAbsent(book(execution.book(), live), key -> new ArrayList<>()).add(execution);
        files.forEach((id, executions) -> {
            JournalStore.Kept known = books.get(id);
            JournalBook book = known != null ? known.book() : new JournalBook(id, id.isEmpty() ? "Depot" : "Depot " + ending(id), false, false);
            books.put(id, new JournalStore.Kept(book, merge(id, known == null ? List.of() : known.executions(), executions)));
        });
        return List.copyOf(books.values());
    }

    /** The account a file means: the one its number belongs to, or the only one there is when the file names none. */
    private static String book(String label, List<JournalStore.Kept> live) {
        String name = label.strip(), digits = digits(name);
        if (name.isEmpty()) return live.size() == 1 ? live.getFirst().book().id() : "";
        // Two or three digits at the end are the same by chance.
        return live.stream().map(kept -> kept.book().id()).filter(id -> id.equals(name) || Math.min(digits.length(), digits(id).length()) >= 4
                && (digits(id).endsWith(digits) || digits.endsWith(digits(id)))).findFirst().orElse(name);
    }

    private static String digits(String text) {
        return text.replaceAll("\\D", "");
    }

    private static String ending(String label) {
        String digits = digits(label);
        return digits.length() > 4 ? "…" + digits.substring(digits.length() - 4) : label;
    }

    private static List<JournalExecution> merge(String book, List<JournalExecution> live, List<JournalExecution> imported) {
        List<JournalExecution> all = new ArrayList<>(), open = new ArrayList<>(live), files = new ArrayList<>(imported);
        while (!files.isEmpty()) {
            JournalExecution sample = files.getFirst();
            List<JournalExecution> told = take(files, sample), seen = take(open, sample);
            // A file saved during the day may lack the later part of it.
            if (pieces(told).compareTo(pieces(seen)) < 0) all.addAll(seen);
            else for (JournalExecution execution : told) all.add(moved(execution, book, seen));
        }
        all.addAll(open);
        return all;
    }

    /** Removes everything of the same day, side and paper. */
    private static List<JournalExecution> take(List<JournalExecution> from, JournalExecution sample) {
        List<JournalExecution> same = from.stream().filter(execution -> execution.purchase() == sample.purchase() && day(execution).equals(day(sample))
                && execution.instrument().sameInstrument(sample.instrument())).toList();
        from.removeAll(same);
        return same;
    }

    private static LocalDate day(JournalExecution execution) {
        return LocalDate.ofInstant(execution.time(), JournalTrades.ZONE);
    }

    private static BigDecimal pieces(List<JournalExecution> executions) {
        return executions.stream().map(JournalExecution::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static JournalExecution moved(JournalExecution told, String book, List<JournalExecution> seen) {
        JournalExecution known = seen.stream().filter(execution -> execution.quantity().compareTo(told.quantity()) == 0).findFirst()
                .orElse(seen.isEmpty() ? null : seen.getFirst());
        boolean late = !told.timeKnown() && known != null;
        return new JournalExecution(told.id(), book, told.instrument(), known == null ? told.product() : known.product(), known == null ? told.kind() : known.kind(),
                late ? known.time() : told.time(), told.timeKnown() || known != null && known.timeKnown(), told.quantity(), told.price(), told.currency(), told.euros(),
                told.fee() != null ? told.fee() : known == null || seen.size() > 1 ? null : known.fee(), told.origin(),
                known == null ? told.stop() : known.stop(), known == null ? told.target() : known.target());
    }
}
