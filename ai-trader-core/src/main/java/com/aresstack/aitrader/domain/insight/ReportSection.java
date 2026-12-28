package com.aresstack.aitrader.domain.insight;

import java.util.List;

/** A titled group of findings in a report. */
public record ReportSection(String title, List<Finding> findings) {
    public ReportSection {
        title = title == null ? "" : title.strip();
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
