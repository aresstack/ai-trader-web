package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.trading.history.TradeExportReader;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.history.TradeHistoryStore;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.history.ImportPreview;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The real trades from imported export files. Importing is idempotent in two ways: the same file
 * content adds nothing, and a row that an earlier file of the same export type already delivered
 * (overlapping periods) is not stored a second time. Inside one file equal rows stay separate
 * executions.
 */
final class ImportedHistory implements TradeHistory {
    static final String ALREADY_IMPORTED = "IMPORT_ALREADY_PRESENT";
    static final String NO_READER = "IMPORT_NO_READER";

    private final List<TradeExportReader> readers;
    private final TradeHistoryStore store;

    ImportedHistory(List<TradeExportReader> readers, TradeHistoryStore store) {
        this.readers = List.copyOf(readers);
        this.store = store;
    }

    @Override public ImportPreview preview(String fileName, byte[] content) {
        for (TradeExportReader reader : readers) {
            if (!reader.recognises(content)) continue;
            ImportPreview read = reader.read(fileName, content);
            int known = read.rows().size() - fresh(read.rows()).size();
            List<Finding> problems = new ArrayList<>(read.problems());
            if (known > 0) {
                problems.add(Finding.info(ALREADY_IMPORTED, known + " von " + read.rows().size()
                        + " Zeilen sind bereits importiert und werden übersprungen."));
            }
            return new ImportPreview(read.source(), read.columns(), read.rows(), read.skippedLines(), known, problems);
        }
        // No reader knows the layout: let the first one explain what is missing.
        if (!readers.isEmpty()) {
            ImportPreview attempt = readers.get(readers.size() - 1).read(fileName, content);
            if (!attempt.committable()) return attempt;
        }
        throw new IllegalArgumentException("Kein Leser für diese Datei.");
    }

    @Override public synchronized int commit(ImportPreview preview) {
        if (!preview.committable()) {
            throw new IllegalArgumentException("Die Datei hat blockierende Befunde und wird nicht importiert.");
        }
        return store.append(fresh(preview.rows()));
    }

    /** The rows that are neither stored under their id nor delivered before by another file of the same type. */
    private List<ImportedTrade> fresh(List<ImportedTrade> rows) {
        List<ImportedTrade> stored = store.trades();
        Set<String> ids = new HashSet<>();
        // How often each row content occurs per file: the largest count over the other files is what is already known.
        Map<String, Map<String, Integer>> perFile = new HashMap<>();
        for (ImportedTrade trade : stored) {
            ids.add(trade.id());
            perFile.computeIfAbsent(content(trade), key -> new HashMap<>()).merge(trade.source().sha256(), 1, Integer::sum);
        }
        Map<String, Integer> seen = new HashMap<>();
        List<ImportedTrade> fresh = new ArrayList<>();
        for (ImportedTrade row : rows) {
            if (ids.contains(row.id())) continue;
            String content = content(row);
            int known = 0;
            for (Map.Entry<String, Integer> file : perFile.getOrDefault(content, Map.of()).entrySet()) {
                if (!file.getKey().equals(row.source().sha256())) known = Math.max(known, file.getValue());
            }
            int occurrence = seen.merge(content, 1, Integer::sum);
            if (occurrence > known) fresh.add(row);
        }
        return fresh;
    }

    private static String content(ImportedTrade trade) {
        return String.join("|", trade.source().kind().name(), trade.account(), PositionGrouping.key(trade.instrument()),
                trade.side().name(), plain(trade.quantity()), plain(trade.price()),
                trade.turnover() == null ? "" : plain(trade.turnover().amount()), String.valueOf(trade.tradeDate()),
                String.valueOf(trade.bookingDate()), String.valueOf(trade.taxDate()),
                trade.executionTime().map(Object::toString).orElse(""), trade.orderId(),
                trade.reportedTaxResult().map(result -> plain(result.amount())).orElse(""));
    }

    private static String plain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    @Override public List<ImportedTrade> trades() {
        return store.trades();
    }

    @Override public List<PositionGroup> groups() {
        return PositionGrouping.groups(store.trades(), store.assignments());
    }

    @Override public Optional<PositionGroup> group(String id) {
        return groups().stream().filter(group -> group.id().equals(id)).findFirst();
    }

    @Override public void assign(String groupId, PlanId plan) {
        if (group(groupId).isEmpty()) throw new IllegalArgumentException("Unbekannte Positionsgruppe: " + groupId);
        store.assign(groupId, plan.value());
    }

    @Override public PerformanceReport report() {
        List<PerformanceMetrics.Position> positions = new ArrayList<>();
        List<Finding> findings = new ArrayList<>();
        int open = 0;
        int incomplete = 0;
        int foreign = 0;
        for (PositionGroup group : groups()) {
            if (Finding.contains(group.findings(), PositionGrouping.HISTORY_INCOMPLETE)
                    || Finding.contains(group.findings(), PositionGrouping.AMOUNT_MISSING)
                    || Finding.contains(group.findings(), PositionGrouping.CURRENCY_MIXED)) {
                incomplete++;
                continue;
            }
            if (!group.closed()) {
                open++;
                continue;
            }
            if (!"EUR".equals(group.realised().currency())) {
                foreign++;
                continue;
            }
            positions.add(position(group));
        }
        if (open > 0) {
            findings.add(Finding.info(PerformanceMetrics.NOT_COUNTED, open + " offene Positionen sind nicht enthalten; ihr bisher realisierter Teil steht an der Position."));
        }
        if (incomplete > 0) {
            findings.add(Finding.warning(PositionGrouping.HISTORY_INCOMPLETE, incomplete + " Positionen mit unvollständiger Historie oder fehlenden Beträgen sind nicht enthalten."));
        }
        if (foreign > 0) {
            findings.add(Finding.warning(PositionGrouping.CURRENCY_MIXED, foreign + " Positionen in anderer Währung sind nicht enthalten."));
        }
        return PerformanceMetrics.report(PerformanceReport.Origin.REAL, Optional.empty(), "EUR", positions, 0, Optional.empty(), findings);
    }

    /** A closed group as a position for the key figures: stake is everything bought, costs are what the file states. */
    static PerformanceMetrics.Position position(PositionGroup group) {
        BigDecimal stake = BigDecimal.ZERO;
        BigDecimal costs = BigDecimal.ZERO;
        boolean costsStated = false;
        Instant opened = null;
        Instant closed = null;
        for (PositionGroup.Leg leg : group.legs()) {
            ImportedTrade trade = leg.trade();
            Instant at = PositionGrouping.dayStart(trade);
            if (opened == null || at.isBefore(opened)) opened = at;
            if (closed == null || at.isAfter(closed)) closed = at;
            if (trade.side() == OrderDraft.Side.BUY) {
                stake = stake.add(PositionGrouping.amount(trade).orElse(BigDecimal.ZERO)).add(PositionGrouping.statedCosts(trade));
            }
            if (trade.costs().isPresent()) {
                costsStated = true;
                costs = costs.add(trade.costs().map(Money::amount).orElse(BigDecimal.ZERO));
            }
        }
        return new PerformanceMetrics.Position(PositionGrouping.key(group.instrument()), opened, closed, stake,
                group.realised().amount(), costsStated ? Optional.of(costs) : Optional.empty());
    }
}
