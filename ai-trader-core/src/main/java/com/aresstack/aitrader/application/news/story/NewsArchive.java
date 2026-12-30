package com.aresstack.aitrader.application.news.story;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * Where the reports stay between two starts of the program, by the day they were published. Only what a
 * {@link NewsReport} holds is kept: title, teaser, link, source and time.
 */
public interface NewsArchive {
    /** What is kept for one day; empty for a day nothing is kept for. A damaged entry costs only itself. */
    List<NewsReport> read(LocalDate day);

    /** Takes reports of one day up; one with a known id takes the place of the older entry. */
    void add(LocalDate day, Collection<NewsReport> reports);

    /** Forgets everything before this day. */
    void forgetBefore(LocalDate day);

    /** Keeps nothing, e.g. for invented news that move along with the date. */
    static NewsArchive none() {
        return new NewsArchive() {
            @Override public List<NewsReport> read(LocalDate day) {
                return List.of();
            }

            @Override public void add(LocalDate day, Collection<NewsReport> reports) {
            }

            @Override public void forgetBefore(LocalDate day) {
            }
        };
    }
}
