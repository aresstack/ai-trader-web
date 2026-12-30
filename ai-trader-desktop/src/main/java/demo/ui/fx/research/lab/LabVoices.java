package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Trend;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * What those say and do who know a company well: its own reports, the calls of analysts, and what its managers buy and
 * sell. Every row carries the moment it became public, because nobody could act on it before.
 */
final class LabVoices {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final DesktopContext context;
    private final ResearchServices services;
    private final LabNames names;
    private final Clock clock;

    LabVoices(DesktopContext context, ResearchServices services, LabNames names, Clock clock) {
        this.context = context;
        this.services = services;
        this.names = names;
        this.clock = clock;
    }

    // ── Analysts ────────────────────────────────────────────────

    /** Every call the program has ever read, newest first; a page shows the latest ones only, so this grows with time. */
    PythonFrame analysts(String name) {
        LabNames.Found found = names.find(name);
        AnalystOpinions latest = opinions(found);
        List<AnalystRating> calls = calls(context.securityInfo().analystHistory(found.isin()), latest);
        Optional<AnalystConsensus> count = latest.provider().or(latest::derived);
        if (calls.isEmpty()) {
            throw new PythonData.Missing("Einzelne Einstufungen von Analysten sind zu " + found.described() + " nicht bekannt"
                    + count.map(all -> ", nur die Zählung: " + all.buy() + " Kaufen, " + all.hold() + " Halten, " + all.sell() + " Verkaufen.").orElse("."));
        }
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("time", LabPrices.listed(calls.stream().map(LabVoices::time)));
        columns.put("exact", calls.stream().map(call -> call.time() != null).toList());
        columns.put("house", calls.stream().map(AnalystRating::house).toList());
        columns.put("advice", calls.stream().map(LabVoices::advice).toList());
        columns.put("before", calls.stream().map(call -> call.previous() == null ? "" : call.previous().label()).toList());
        columns.put("change", calls.stream().map(call -> word(call.ratingTrend())).toList());
        columns.put("target", LabPrices.listed(calls.stream().map(call -> number(call.targetPrice()))));
        columns.put("target_before", LabPrices.listed(calls.stream().map(call -> number(call.previousTarget()))));
        columns.put("target_change", calls.stream().map(call -> word(call.targetTrend())).toList());
        columns.put("currency", calls.stream().map(AnalystRating::currency).toList());
        columns.put("headline", calls.stream().map(AnalystRating::note).toList());
        Map<String, Object> about = about(found);
        count.ifPresent(all -> about.put("consensus", Map.of("buy", all.buy(), "hold", all.hold(), "sell", all.sell())));
        return new PythonFrame(columns, about, found.described() + ": Einstufungen von Analysten, " + latest.source() + ", gelesen "
                + DAY.format(latest.collectedAt().atZone(ZoneId.systemDefault())));
    }

    /** What is stored is good enough and gets refreshed in the background; only a share never read before is waited for. */
    private AnalystOpinions opinions(LabNames.Found found) {
        SecurityInformation information = context.securityInfo();
        if (information == null) throw new PythonData.Missing("Einstufungen von Analysten sind in diesem Programm nicht eingerichtet.");
        if (found.isin().isEmpty()) throw new PythonData.Missing("Zu " + found.name() + " gibt es keine Einstufungen von Analysten.");
        Optional<AnalystOpinions> kept = information.analysts(found.isin()).filter(AnalystOpinions::available);
        if (kept.isPresent() && !information.analystsStale(found.isin())) return kept.get();
        CompletableFuture<AnalystOpinions> reading = CompletableFuture.supplyAsync(() -> information.refreshAnalysts(found.isin()), context.worker());
        if (kept.isPresent()) return kept.get();
        AnalystOpinions read = LabData.patiently(reading, "Die Einstufungen zu " + found.described());
        if (read != null && read.available()) return read;
        throw new PythonData.Missing("Zu " + found.described() + " gibt es keine Einstufungen von Analysten" + (read == null || read.error() == null ? "." : ": " + read.error()));
    }

    /** The calls of all readings, each once: a later reading repeats most of what an earlier one had. */
    private static List<AnalystRating> calls(List<AnalystOpinions> readings, AnalystOpinions latest) {
        List<AnalystOpinions> all = new ArrayList<>(List.of(latest));
        all.addAll(readings);
        Set<List<Object>> seen = new HashSet<>();
        List<AnalystRating> calls = new ArrayList<>();
        for (AnalystOpinions reading : all) {
            for (AnalystRating call : reading.ratings()) {
                if (seen.add(Arrays.asList(call.house().toLowerCase(Locale.ROOT), call.date(), call.recommendation(),
                        call.targetPrice() == null ? null : call.targetPrice().stripTrailingZeros()))) calls.add(call);
            }
        }
        calls.sort(Comparator.comparing(LabVoices::time, Comparator.nullsFirst(Comparator.naturalOrder())).reversed());
        return calls;
    }

    private static LocalDateTime time(AnalystRating call) {
        return call.date() == null ? null : call.date().atTime(call.time() == null ? LocalTime.MIDNIGHT : call.time());
    }

    private static String advice(AnalystRating call) {
        return call.recommendation().label().isEmpty() ? call.rawRecommendation() : call.recommendation().label();
    }

    private static String word(Trend trend) {
        return trend == null || trend == Trend.UNKNOWN ? "" : trend.name().toLowerCase(Locale.ROOT);
    }

    // ── Insiders ────────────────────────────────────────────────

    /** Reports of the last days by the moment they were published, newest first; a corrected one stands as corrected. */
    PythonFrame insiders(String name, int days) {
        InsiderTrades trades = services.find(InsiderTrades.class)
                .orElseThrow(() -> new PythonData.Missing("Insidergeschäfte sind in diesem Programm nicht eingerichtet."));
        LabNames.Found found = names.find(name);
        SymbolMatch symbol = symbol(trades, found);
        if (!symbol.known()) {
            throw new PythonData.Missing("Zu " + found.described() + " sind keine Insidergeschäfte bekannt. Das Programm liest sie für Aktien, die in den USA gemeldet sind.");
        }
        InsiderTrades.Result result = LabData.patiently(CompletableFuture.supplyAsync(() -> trades.load(symbol, false), context.worker()),
                "Die Insidergeschäfte zu " + found.described());
        List<InsiderRecord> records = result.ledger().records();
        if (records.isEmpty() && !result.state().ok()) {
            throw new PythonData.Missing("Die Insidergeschäfte zu " + found.described() + " waren nicht zu lesen: " + result.state().message());
        }
        Instant since = clock.instant().minus(Duration.ofDays(Math.max(1, days)));
        List<InsiderTransaction> lines = records.stream().map(InsiderRecord::current).filter(line -> !line.publishedAt().isBefore(since)).toList();
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("time", lines.stream().map(line -> LocalDateTime.ofInstant(line.publishedAt(), ZoneId.systemDefault())).toList());
        columns.put("day", LabPrices.listed(lines.stream().map(InsiderTransaction::transactionDate)));
        columns.put("person", lines.stream().map(InsiderTransaction::person).toList());
        columns.put("role", lines.stream().map(InsiderTransaction::role).toList());
        columns.put("kind", lines.stream().map(line -> line.type().label()).toList());
        columns.put("shares", LabPrices.listed(lines.stream().map(line -> number(line.shares()))));
        columns.put("price", LabPrices.listed(lines.stream().map(line -> number(line.price()))));
        columns.put("value", LabPrices.listed(lines.stream().map(line -> number(line.value()))));
        columns.put("currency", lines.stream().map(InsiderTransaction::currency).toList());
        columns.put("shares_after", LabPrices.listed(lines.stream().map(line -> number(line.sharesAfter()))));
        Map<String, Object> about = about(found);
        about.put("symbol", symbol.symbol());
        records.stream().map(InsiderRecord::current).map(InsiderTransaction::publishedAt).min(Comparator.naturalOrder())
                .ifPresent(first -> about.put("since", LocalDateTime.ofInstant(first, ZoneId.systemDefault()).toLocalDate().toString()));
        return new PythonFrame(columns, about, found.described() + ": Insidergeschäfte, " + result.source() + ", " + lines.size() + " Meldungen seit "
                + DAY.format(since.atZone(ZoneId.systemDefault())));
    }

    /** The symbol the insider window uses as well, unless the share was found in the list of the American stock exchanges. */
    private SymbolMatch symbol(InsiderTrades trades, LabNames.Found found) {
        if (!found.american().isEmpty()) return new SymbolMatch(found.american(), true, "");
        return trades.symbolOf(instrument(found));
    }

    /** What the services know a company by; without the broker its identifiers have to do. */
    private Instrument instrument(LabNames.Found found) {
        try {
            return names.instrument(found);
        } catch (RuntimeException unreachable) {
            return new Instrument("", found.name(), "", "", found.isin(), found.wkn(), BigDecimal.ONE, List.of());
        }
    }

    // ── Reports ─────────────────────────────────────────────────

    /** The last reports with what the price made of each, newest first; the day of the next one stands beside them. */
    PythonFrame earnings(String name) {
        UpcomingEvents dates = services.find(UpcomingEvents.class)
                .orElseThrow(() -> new PythonData.Missing("Termine von Unternehmen sind in diesem Programm nicht eingerichtet."));
        LabNames.Found found = names.find(name);
        Instrument company = instrument(found);
        EarningsRecord record = LabData.patiently(CompletableFuture.supplyAsync(() -> dates.readHistory(company).orElse(null), context.worker()),
                "Die Quartalsberichte zu " + found.described());
        List<PastReport> reports = record == null ? List.of() : record.reports();
        Optional<UpcomingEvent> next = dates.nextReport(company);
        if (reports.isEmpty()) {
            throw new PythonData.Missing("Zu " + found.described() + " sind keine früheren Quartalsberichte bekannt"
                    + next.map(event -> (event.estimated() ? ". Der nächste kommt voraussichtlich um den " : ". Der nächste kommt am ") + DAY.format(event.day())).orElse("") + ".");
        }
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("day", reports.stream().map(PastReport::day).toList());
        columns.put("period", reports.stream().map(PastReport::period).toList());
        columns.put("eps", figures(reports, EventDetails.Earnings::epsActual));
        columns.put("eps_forecast", figures(reports, EventDetails.Earnings::epsEstimate));
        columns.put("revenue", figures(reports, EventDetails.Earnings::revenueActual));
        columns.put("revenue_forecast", figures(reports, EventDetails.Earnings::revenueEstimate));
        columns.put("currency", reports.stream().map(report -> report.figures() == null ? "" : report.figures().currency()).toList());
        columns.put("surprise", LabPrices.listed(reports.stream().map(report -> number(report.surprisePercent()))));
        columns.put("verdict", reports.stream().map(PastReport::verdict).toList());
        columns.put("session", LabPrices.listed(reports.stream().map(PastReport::session)));
        columns.put("move", LabPrices.listed(reports.stream().map(report -> number(report.reaction()))));
        columns.put("two_days", reports.stream().map(PastReport::twoDays).toList());
        Map<String, Object> about = about(found);
        about.put("next", next.map(event -> event.day().toString()).orElse(""));
        about.put("next_estimated", next.map(UpcomingEvent::estimated).orElse(false));
        if (!record.gap().isEmpty()) about.put("note", record.gap());
        return new PythonFrame(columns, about, found.described() + ": " + reports.size() + " Quartalsberichte seit " + DAY.format(reports.getLast().day()));
    }

    private static List<Double> figures(List<PastReport> reports, Function<EventDetails.Earnings, BigDecimal> figure) {
        return LabPrices.listed(reports.stream().map(report -> report.figures() == null ? null : number(figure.apply(report.figures()))));
    }

    private static Double number(OptionalDouble value) {
        return value.isPresent() ? value.getAsDouble() : null;
    }

    // ── Words ───────────────────────────────────────────────────

    private static Map<String, Object> about(LabNames.Found found) {
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("name", found.name());
        about.put("isin", found.isin());
        return about;
    }

    private static Double number(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }
}
