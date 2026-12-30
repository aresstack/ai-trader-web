package com.aresstack.aitrader.application.briefing;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * When a company published its results in the past, to the minute. That time decides which trading day
 * answered the figures: a report after the close moves the next day's price. Served by a source that
 * keeps official publication times, for US companies the SEC directory (form 8-K, item 2.02).
 */
@FunctionalInterface
public interface ReportDays {
    /**
     * One publication of results.
     *
     * @param published when the report became public
     * @param form      kind of the document as the source names it, e.g. "8-K"; empty when it names none
     * @param link      address of the original document; empty when the source gives none
     */
    record ReportDay(Instant published, String form, String link) {
        public ReportDay {
            Objects.requireNonNull(published, "published");
            form = form == null ? "" : form.strip();
            link = link == null ? "" : link.strip();
        }
    }

    /**
     * The past publications of a company, newest first, at most {@code most} of them. Empty when the
     * source does not know the company. May read from the network, so it is never called on the user
     * interface's thread.
     *
     * @param symbol ticker symbol of the company, e.g. "DMU"
     */
    List<ReportDay> past(String symbol, int most);

    static ReportDays none() {
        return (symbol, most) -> List.of();
    }
}
