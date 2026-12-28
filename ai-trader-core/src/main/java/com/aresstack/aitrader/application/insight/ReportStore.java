package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.Report;

import java.util.List;
import java.util.Optional;

/** Where reports are kept. Nothing is overwritten: saving adds a version to the report's series. */
public interface ReportStore {
    /** Stores the draft as the next version of its series and returns it with that number. */
    Report save(Report draft);

    Optional<Report> latest(String reportId);

    Optional<Report> version(String reportId, int version);

    /** All versions of one series, newest first. */
    List<Report> history(String reportId);

    /** The newest version of every series, newest first. */
    List<Report> latest();
}
