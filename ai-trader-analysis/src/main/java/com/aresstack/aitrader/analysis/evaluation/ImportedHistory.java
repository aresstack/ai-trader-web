package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.CurrencySplit;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.history.TradeExportReader;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.history.TradeHistoryStore;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.currency.HomeCurrency;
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
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The real trades from imported export files. Importing is idempotent in two ways: the same file
 * content adds nothing, and a row that an earlier file of the same export type already delivered
 * (overlapping periods) is not stored a second time. Inside one file equal rows stay separate
 * executions.
 *
 * <p>Positions are counted in euros: a row booked in another currency is converted at the exchange
 * rate of its trade day. The stored rows keep what the file states.
 */
final class ImportedHistory implements TradeHistory {
    static final String ALREADY_IMPORTED = "IMPORT_ALREADY_PRESENT";
    static final String NO_READER = "IMPORT_NO_READER";

    private static final String ACCOUNT = "EUR";

    private final List<TradeExportReader> readers;
    private final TradeHistoryStore store;
    private final CurrencyRates rates;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    ImportedHistory(List<TradeExportReader> readers, TradeHistoryStore store, CurrencyRates rates) {
        this.readers = List.copyOf(readers);
        this.store = store;
        this.rates = rates;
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

    @Override public int commit(ImportPreview preview) {
        if (!preview.committable()) {
            throw new IllegalArgumentException("Die Datei hat blockierende Befunde und wird nicht importiert.");
        }
        int added;
        synchronized (this) {
            added = store.append(fresh(preview.rows()));
        }
        if (added > 0) listeners.forEach(Runnable::run);
        return added;
    }

    @Override public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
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
        Map<String, ExchangeRate> converted = new HashMap<>();
        List<ImportedTrade> booked = store.trades().stream().map(trade -> inEuros(trade, converted)).toList();
        return PositionGrouping.groups(booked, store.assignments()).stream().map(group -> noted(group, converted)).toList();
    }

    /** A row with its booked amounts in euros; unchanged when they are, or when its day has no exchange rate. */
    private ImportedTrade inEuros(ImportedTrade trade, Map<String, ExchangeRate> converted) {
        if (trade.turnover() == null || trade.turnover().currency().equals(ACCOUNT)) return trade;
        Optional<ExchangeRate> rate = rates.rateOn(trade.turnover().currency(), ACCOUNT, PositionGrouping.date(trade));
        if (rate.isEmpty()) return trade;
        converted.put(trade.id(), rate.get());
        return new ImportedTrade(trade.id(), trade.source(), trade.sourceLine(), trade.account(), trade.instrument(), trade.side(), trade.quantity(),
                trade.price(), inEuros(trade.turnover(), rate.get()), trade.tradeDate(), trade.bookingDate(), trade.taxDate(), trade.executionTime(),
                trade.costs().map(costs -> inEuros(costs, rate.get())), trade.taxes().map(taxes -> inEuros(taxes, rate.get())),
                trade.reportedTaxResult().map(result -> inEuros(result, rate.get())), trade.orderId());
    }

    private static Money inEuros(Money amount, ExchangeRate rate) {
        return amount.currency().equals(ACCOUNT) ? amount : rate.convert(amount).toCents();
    }

    /** Says what was converted and, for a finished position in a foreign share, what the exchange rate did to it. */
    private PositionGroup noted(PositionGroup group, Map<String, ExchangeRate> converted) {
        List<Finding> notes = new ArrayList<>(group.findings());
        List<ExchangeRate> used = group.legs().stream().map(leg -> converted.get(leg.trade().id())).filter(java.util.Objects::nonNull).toList();
        if (!used.isEmpty()) {
            notes.add(used.size() == 1 ? CurrencyNotes.converted(used.get(0)) : Finding.info(CurrencyNotes.CONVERTED, "Umsätze in "
                    + used.get(0).from() + " sind mit dem Wechselkurs ihres Handelstags umgerechnet (" + used.get(0).source() + ")."));
        }
        split(group).ifPresent(split -> notes.add(CurrencyNotes.effect(new Money(split.price(), ACCOUNT), new Money(split.exchange(), ACCOUNT), foreign(group))));
        return notes.size() == group.findings().size() ? group : new PositionGroup(group.id(), group.account(), group.instrument(), group.planId(),
                group.legs(), group.matches(), group.openLots(), group.openQuantity(), group.realised(), group.reportedTaxResult(), group.variants(), notes);
    }

    /** The other currency the instrument is known to depend on, from the country in its ISIN; empty when the file names none. */
    private static String foreign(PositionGroup group) {
        return HomeCurrency.of(group.instrument().isin()).filter(currency -> !currency.equals(ACCOUNT)).orElse("");
    }

    /** The result of a finished position in its two parts; empty when it is not known to depend on another currency. */
    private Optional<Books.Split> split(PositionGroup group) {
        String foreign = foreign(group);
        if (foreign.isEmpty() || !group.closed() || !group.realised().currency().equals(ACCOUNT) || incomplete(group)) return Optional.empty();
        List<CurrencySplit.Purchase> bought = new ArrayList<>();
        List<CurrencySplit.Sale> sold = new ArrayList<>();
        for (PositionGroup.Leg leg : group.legs()) {
            ImportedTrade trade = leg.trade();
            if (trade.side() == OrderDraft.Side.SELL) sold.add(new CurrencySplit.Sale(PositionGrouping.date(trade), trade.quantity()));
            else bought.add(new CurrencySplit.Purchase(PositionGrouping.date(trade), trade.quantity(),
                    PositionGrouping.amount(trade).orElse(BigDecimal.ZERO).add(PositionGrouping.statedCosts(trade))));
        }
        return Books.split(rates, foreign, ACCOUNT, group.realised().amount(), bought, sold);
    }

    private static boolean incomplete(PositionGroup group) {
        return Finding.contains(group.findings(), PositionGrouping.HISTORY_INCOMPLETE)
                || Finding.contains(group.findings(), PositionGrouping.AMOUNT_MISSING)
                || Finding.contains(group.findings(), PositionGrouping.CURRENCY_MIXED);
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
        SplitSum sum = new SplitSum(ACCOUNT);
        int divided = 0;
        for (PositionGroup group : groups()) {
            if (incomplete(group)) {
                incomplete++;
                continue;
            }
            if (!group.closed()) {
                open++;
                continue;
            }
            if (!ACCOUNT.equals(group.realised().currency())) {
                foreign++;
                continue;
            }
            Optional<Books.Split> split = split(group);
            if (split.isPresent()) {
                sum.add(group.realised().amount(), foreign(group), split);
                divided++;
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
            findings.add(Finding.warning(PositionGrouping.CURRENCY_MIXED, foreign + " Positionen in anderer Währung, für deren Tage kein Wechselkurs vorliegt, sind nicht enthalten."));
        }
        sum.part(divided).ifPresent(findings::add);
        return PerformanceMetrics.report(PerformanceReport.Origin.REAL, Optional.empty(), ACCOUNT, positions, 0, Optional.empty(), findings);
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
