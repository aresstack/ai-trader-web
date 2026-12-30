package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/** Keeps every report as it was said. */
public interface DailyReportStore {
    /**
     * Which reports to look for.
     *
     * @param text words that all have to stand in the report, in any order; empty for all
     * @param from first day; null for no bound
     * @param to   last day; null for no bound
     * @param kind null for every kind
     * @param most how many at most, the newest first
     */
    record Query(String text, LocalDate from, LocalDate to, DailyKind kind, int most) {
        public Query {
            text = text == null ? "" : text.strip();
        }

        public static Query newest(int most) {
            return new Query("", null, null, null, most);
        }

        public static Query between(LocalDate from, LocalDate to) {
            return new Query("", from, to, null, 200);
        }

        public Query with(DailyKind only) {
            return new Query(text, from, to, only, most);
        }

        /** The words to look for in what {@link DailyReportStore#searched} gives. */
        public List<String> words() {
            return Stream.of(text.toLowerCase(Locale.GERMAN).split("\\s+")).filter(word -> !word.isEmpty()).distinct().toList();
        }
    }

    void save(DailyReport report);

    Optional<DailyReport> find(String id);

    /** The matching reports, newest first. */
    List<DailyReport> list(Query query);

    /** What a search looks through: the report as it is read, in small letters and without spaces that never break. */
    static String searched(DailyReport report) {
        return DailyText.plain(report.kind().title() + "\n" + report.text()).toLowerCase(Locale.GERMAN);
    }

    /** Keeps everything for as long as the program runs; for tests and when the store cannot be opened. */
    static DailyReportStore inMemory() {
        return new DailyReportStore() {
            private final List<DailyReport> reports = new ArrayList<>();

            @Override public synchronized void save(DailyReport report) {
                reports.removeIf(each -> each.id().equals(report.id()));
                reports.add(report);
            }

            @Override public synchronized Optional<DailyReport> find(String id) {
                return reports.stream().filter(report -> report.id().equals(id)).findFirst();
            }

            @Override public synchronized List<DailyReport> list(Query query) {
                List<String> words = query.words();
                return reports.stream().filter(report -> query.kind() == null || report.kind() == query.kind())
                        .filter(report -> query.from() == null || !report.day().isBefore(query.from()))
                        .filter(report -> query.to() == null || !report.day().isAfter(query.to()))
                        .filter(report -> words.isEmpty() || words.stream().allMatch(searched(report)::contains))
                        .sorted(Comparator.comparing(DailyReport::createdAt).reversed()).limit(query.most()).toList();
            }
        };
    }
}
