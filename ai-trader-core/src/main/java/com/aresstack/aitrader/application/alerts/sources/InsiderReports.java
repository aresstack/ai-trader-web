package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.alerts.AlertSource;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.conditions.InsiderCondition;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/** Reported purchases and sales of a company's own people for the alarms that wait for them; one entry per report. */
public final class InsiderReports implements AlertSource {
    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

    private final Supplier<Optional<InsiderTrades>> trades;
    private final UnaryOperator<Instrument> subject;

    /** @param subject the company it is about: the underlying of a product, else the very security */
    public InsiderReports(Supplier<Optional<InsiderTrades>> trades, UnaryOperator<Instrument> subject) {
        this.trades = Objects.requireNonNull(trades, "trades");
        this.subject = Objects.requireNonNull(subject, "subject");
    }

    @Override public String name() {
        return Happening.INSIDER;
    }

    @Override public Duration every() {
        return Duration.ofMinutes(20);
    }

    @Override public List<Happening> read(List<Alert> waiting) {
        InsiderTrades source = trades.get().orElseThrow(() -> new IllegalStateException("Keine Quelle für Insidergeschäfte."));
        Map<String, Instrument> companies = new LinkedHashMap<>();
        Map<String, Set<String>> followers = new LinkedHashMap<>();
        for (Alert alert : waiting) {
            if (alert.instrument() == null) continue;
            Instrument company = subject.apply(alert.instrument());
            companies.putIfAbsent(company.id(), company);
            followers.computeIfAbsent(company.id(), id -> new HashSet<>()).addAll(Happening.keysOf(alert.instrument()));
        }
        List<Happening> reports = new ArrayList<>();
        companies.forEach((id, company) -> reports.addAll(reports(source.load(company, false).ledger().lines(), followers.get(id))));
        reports.sort(Comparator.comparing(Happening::time));
        return reports;
    }

    /** The lines of one report belong together: ten purchases of a morning are one message. */
    private static List<Happening> reports(List<InsiderTransaction> lines, Set<String> about) {
        Map<String, List<InsiderTransaction>> byReport = new LinkedHashMap<>();
        for (InsiderTransaction line : lines) {
            // Options and shares granted by the company say nothing about what these people think of the price.
            if (!line.type().executedTrade() || line.derivative()) continue;
            byReport.computeIfAbsent(line.filingId() + " " + line.type(), key -> new ArrayList<>()).add(line);
        }
        List<Happening> reports = new ArrayList<>();
        byReport.forEach((id, own) -> {
            InsiderTransaction first = own.getFirst();
            String who = first.person() + (first.role().isEmpty() ? "" : ", " + first.role());
            reports.add(new Happening(Happening.INSIDER, id, first.publishedAt(), who + amount(own), "", about,
                    Map.of(InsiderCondition.SIDE, first.type() == com.aresstack.aitrader.domain.insider.InsiderTransactionType.PURCHASE
                            ? InsiderCondition.BUY : InsiderCondition.SELL)));
        });
        return reports;
    }

    /** ", 1,2 Mio. $"; nothing when a line does not state its value. */
    private static String amount(List<InsiderTransaction> lines) {
        BigDecimal sum = BigDecimal.ZERO;
        for (InsiderTransaction line : lines) {
            if (line.value() == null) return "";
            sum = sum.add(line.value());
        }
        if (sum.signum() <= 0) return "";
        String unit = AlertText.unit(lines.getFirst().currency());
        String size = sum.compareTo(MILLION) >= 0 ? AlertText.number(sum.divide(MILLION, 1, java.math.RoundingMode.HALF_UP)) + " Mio."
                : AlertText.number(sum.setScale(0, java.math.RoundingMode.HALF_UP));
        return ", " + size + (unit.isEmpty() ? "" : " " + unit);
    }
}
