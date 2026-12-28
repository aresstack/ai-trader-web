package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.DataSource;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reports, hypotheses and observations for as long as the application runs. Used by tests and when the
 * database cannot be opened, so the analysis still works and says that nothing is kept.
 */
public final class InMemoryInsightStore implements ReportStore, HypothesisStore, ObservationStore, CountryLinkStore {
    private final List<com.aresstack.aitrader.domain.insight.CountryLink> links = new ArrayList<>();
    private final Map<String, Instant> linkChanges = new LinkedHashMap<>();
    private final Map<String, List<Report>> reports = new LinkedHashMap<>();
    private final Map<String, List<Hypothesis>> hypotheses = new LinkedHashMap<>();
    private final Map<String, DataSource> sources = new LinkedHashMap<>();
    private final List<Observation> observations = new ArrayList<>();
    private int nextHypothesis = 1;

    @Override public synchronized Report save(Report draft) {
        List<Report> series = reports.computeIfAbsent(draft.id(), id -> new ArrayList<>());
        Report stored = draft.numbered(series.size() + 1);
        series.add(stored);
        return stored;
    }

    @Override public synchronized Optional<Report> latest(String reportId) {
        List<Report> series = reports.get(reportId);
        return series == null ? Optional.empty() : Optional.of(series.get(series.size() - 1));
    }

    @Override public synchronized Optional<Report> version(String reportId, int version) {
        List<Report> series = reports.get(reportId);
        return series == null || version < 1 || version > series.size() ? Optional.empty() : Optional.of(series.get(version - 1));
    }

    @Override public synchronized List<Report> history(String reportId) {
        List<Report> series = new ArrayList<>(reports.getOrDefault(reportId, List.of()));
        java.util.Collections.reverse(series);
        return series;
    }

    @Override public synchronized List<Report> latest() {
        return reports.values().stream().map(series -> series.get(series.size() - 1))
                .sorted(Comparator.comparing(Report::createdAt).reversed()).toList();
    }

    @Override public synchronized Hypothesis save(Hypothesis draft) {
        String id = draft.id();
        if (id.isEmpty()) {
            do id = "h-" + nextHypothesis++; while (hypotheses.containsKey(id));
        }
        List<Hypothesis> series = hypotheses.computeIfAbsent(id, key -> new ArrayList<>());
        Hypothesis stored = draft.numbered(id, series.size() + 1);
        series.add(stored);
        return stored;
    }

    @Override public synchronized List<Hypothesis> all() {
        return hypotheses.values().stream().map(series -> series.get(series.size() - 1))
                .sorted(Comparator.comparing(Hypothesis::changedAt).reversed()).toList();
    }

    @Override public synchronized Optional<Hypothesis> find(String id) {
        List<Hypothesis> series = hypotheses.get(id);
        return series == null ? Optional.empty() : Optional.of(series.get(series.size() - 1));
    }

    @Override public synchronized List<Hypothesis> wordings(String id) {
        List<Hypothesis> series = new ArrayList<>(hypotheses.getOrDefault(id, List.of()));
        java.util.Collections.reverse(series);
        return series;
    }

    @Override public synchronized void save(com.aresstack.aitrader.domain.insight.CountryLink link) {
        links.removeIf(link::sameStatement);
        links.add(link);
        linkChanges.put(link.subject(), link.recordedAt());
    }

    @Override public synchronized void retire(String subject, String country, com.aresstack.aitrader.domain.insight.CountryLink.Kind kind, Instant at) {
        if (links.removeIf(link -> link.subject().equals(subject) && link.country().equals(country) && link.kind() == kind)) {
            linkChanges.put(subject, at);
        }
    }

    @Override public synchronized Instant changed(String subject) {
        return linkChanges.get(subject);
    }

    @Override public synchronized List<com.aresstack.aitrader.domain.insight.CountryLink> of(String subject) {
        return links.stream().filter(link -> link.subject().equals(subject)).toList();
    }

    @Override public synchronized List<com.aresstack.aitrader.domain.insight.CountryLink> to(String country) {
        return links.stream().filter(link -> link.country().equals(country)).toList();
    }

    @Override public synchronized void register(DataSource source) {
        sources.put(source.id(), source);
    }

    @Override public synchronized int record(List<Observation> incoming) {
        int written = 0;
        for (Observation observation : incoming) {
            Observation current = null;
            for (Observation stored : observations) {
                if (sameMoment(stored, observation)) current = stored;
            }
            if (current != null && sameValue(current, observation)) continue;
            observations.add(observation);
            written++;
        }
        return written;
    }

    private static boolean sameMoment(Observation a, Observation b) {
        return a.sourceId().equals(b.sourceId()) && a.subject().equals(b.subject()) && a.metric().equals(b.metric())
                && a.observedAt().equals(b.observedAt());
    }

    private static boolean sameValue(Observation a, Observation b) {
        boolean number = a.number() == null ? b.number() == null : b.number() != null && a.number().compareTo(b.number()) == 0;
        return number && Objects.equals(a.text(), b.text());
    }

    @Override public synchronized List<Observation> read(String subject, String metric, Instant from, Instant to) {
        Map<String, Observation> newest = new LinkedHashMap<>();
        for (Observation observation : observations) {
            if (!observation.subject().equals(subject) || !observation.metric().equals(metric)) continue;
            if (from != null && observation.observedAt().isBefore(from)) continue;
            if (to != null && observation.observedAt().isAfter(to)) continue;
            newest.put(observation.sourceId() + "|" + observation.observedAt(), observation);
        }
        return newest.values().stream().sorted(Comparator.comparing(Observation::observedAt)).toList();
    }

    @Override public synchronized List<DataSource> sources() {
        List<DataSource> result = new ArrayList<>();
        for (DataSource source : sources.values()) {
            long count = observations.stream().filter(observation -> observation.sourceId().equals(source.id())).count();
            Instant last = observations.stream().filter(observation -> observation.sourceId().equals(source.id()))
                    .map(Observation::importedAt).max(Comparator.naturalOrder()).orElse(null);
            result.add(new DataSource(source.id(), source.label(), source.content(), source.terms(), count, last));
        }
        return result;
    }
}
