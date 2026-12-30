package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.ReplayRecord;

import java.util.List;

/** Keeps the results between two starts. Called from a worker thread, one call at a time. */
public interface ReplayLog {
    /** Everything played so far, oldest first; empty when nothing is kept or it cannot be read. */
    List<ReplayRecord> load();

    void save(List<ReplayRecord> records);
}
