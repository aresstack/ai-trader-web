package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayHappening;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Past courses to practise on. Reading them may take a while; called from a worker thread. */
public interface ReplayLibrary {
    /** @param id the ISIN, or the id of an invented course */
    record Entry(String id, String name) {
    }

    /** What there is. An entry may turn out to have no course after all. */
    List<Entry> entries();

    Optional<ReplayCourse> course(Entry entry);

    /** What is known to have happened to the company in this time, both days included. */
    default List<ReplayHappening> happenings(ReplayCourse course, LocalDate from, LocalDate to) {
        return course.happenings();
    }
}
