package com.aresstack.aitrader.application.depot;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Remembers what the bank's depots were worth from day to day; the bank does not tell afterwards. Stays on this computer. */
public interface DepotCourseStore {
    /** Oldest first. */
    List<DepotCourse.Day> days(String account);

    void save(String account, List<DepotCourse.Day> days);

    /** ISIN of the index the user compares with; empty until one was chosen. */
    String index();

    void index(String isin);

    static DepotCourseStore inMemory() {
        Map<String, List<DepotCourse.Day>> kept = new ConcurrentHashMap<>();
        return new DepotCourseStore() {
            private volatile String index = "";

            @Override public String index() {
                return index;
            }

            @Override public void index(String isin) {
                index = isin;
            }

            @Override public List<DepotCourse.Day> days(String account) {
                return kept.getOrDefault(account, List.of());
            }

            @Override public void save(String account, List<DepotCourse.Day> days) {
                kept.put(account, List.copyOf(days));
            }
        };
    }
}
