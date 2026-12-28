package com.aresstack.aitrader.domain.insight;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A stored analysis result. A report is never changed: a newer result for the same {@link #id} is a new version,
 * and the older ones stay readable. Everything needed to judge and repeat it travels with it.
 *
 * @param id            stable id of the report series, e.g. {@code technical/isin:US0378331005}
 * @param version       1 for the first result of the series; 0 for a draft that the store has not numbered yet
 * @param subject       what the report is about, e.g. {@code isin:US0378331005}, {@code hypothesis:h-3}
 * @param hypothesisId  the hypothesis it was written for; empty for a report that stands alone
 * @param createdAt     when it was computed
 * @param from          first day of the period it looks at; null when it has none
 * @param to            last day of that period; null when it has none
 * @param dataAsOf      the newest observation it rests on; null when it found no data
 * @param methodId      the analysis method that produced it
 * @param methodVersion that method's version
 * @param parameters    the parameters the method ran with
 * @param sources       ids or names of the data sources it read
 * @param basedOn       the partial reports it condenses, each with the version it read
 * @param summary       two or three sentences for lists and for the assistant
 */
public record Report(String id, int version, ReportKind kind, String subject, String hypothesisId, String title,
                     Instant createdAt, LocalDate from, LocalDate to, Instant dataAsOf, String methodId,
                     String methodVersion, Map<String, String> parameters, List<String> sources,
                     List<ReportRef> basedOn, String summary, List<ReportSection> sections) {
    public Report {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(createdAt, "createdAt");
        if (id.isBlank()) throw new IllegalArgumentException("Ein Bericht braucht eine Kennung.");
        if (version < 0) throw new IllegalArgumentException("Ungültige Berichtsversion " + version);
        subject = subject == null ? "" : subject;
        hypothesisId = hypothesisId == null ? "" : hypothesisId;
        title = title == null || title.isBlank() ? id : title.strip();
        methodId = methodId == null ? "" : methodId;
        methodVersion = methodVersion == null ? "" : methodVersion;
        parameters = parameters == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
        sources = sources == null ? List.of() : List.copyOf(sources);
        basedOn = basedOn == null ? List.of() : List.copyOf(basedOn);
        summary = summary == null ? "" : summary.strip();
        sections = sections == null ? List.of() : List.copyOf(sections);
    }

    public ReportRef ref() {
        return new ReportRef(id, version);
    }

    public Report numbered(int number) {
        return new Report(id, number, kind, subject, hypothesisId, title, createdAt, from, to, dataAsOf, methodId,
                methodVersion, parameters, sources, basedOn, summary, sections);
    }

    /** All findings of all sections, in order. */
    public List<Finding> findings() {
        return sections.stream().flatMap(section -> section.findings().stream()).toList();
    }

    public long count(Finding.Kind kind) {
        return findings().stream().filter(finding -> finding.kind() == kind).count();
    }
}
