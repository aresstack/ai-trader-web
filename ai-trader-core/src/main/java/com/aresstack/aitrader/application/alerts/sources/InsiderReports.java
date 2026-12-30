package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.alerts.AlertSource;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.insider.InsiderWords;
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
import java.util.HashMap;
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
    /** The register is asked for so many companies at a time; of a long list every one has its turn less often. */
    private static final int COMPANIES = 12;

    private final Supplier<Optional<InsiderTrades>> trades;
    private final UnaryOperator<Instrument> subject;
    /** Why some alarms cannot hear anything, by their ids, as the last reading left it. */
    private volatile Map<String, String> silent = Map.of();
    /** Which company was asked for when, counted; there is one reading at a time. */
    private final Map<String, Long> asked = new HashMap<>();
    private long questions;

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
        Map<String, List<Alert>> followers = new HashMap<>();
        for (Alert alert : waiting) {
            if (alert.instrument() == null) continue;
            Instrument company = subject.apply(alert.instrument());
            companies.putIfAbsent(company.id(), company);
            followers.computeIfAbsent(company.id(), id -> new ArrayList<>()).add(alert);
        }
        Set<String> turn = turn(source, companies);
        List<Happening> reports = new ArrayList<>();
        Map<String, String> without = new HashMap<>();
        companies.forEach((id, company) -> {
            InsiderTrades.Result found = turn.contains(id) ? source.load(company, false) : source.known(company).orElse(null);
            List<Alert> alerts = followers.get(id);
            Set<String> about = new HashSet<>();
            for (Alert alert : alerts) about.addAll(Happening.keysOf(alert.instrument()));
            if (found != null) reports.addAll(reports(found.ledger().lines(), about));
            String reason = found == null ? "Insidermeldungen werden gelesen" : !found.symbol().known() ? "keine Insidermeldungen für diesen Wert" : switch (found.state().status()) {
                case OK -> "";
                case OFF -> "Insidermeldungen werden gelesen";
                case STALE, FAILED -> "Quelle antwortet nicht";
            };
            if (!reason.isEmpty()) for (Alert alert : alerts) without.put(alert.id(), reason);
        });
        silent = Map.copyOf(without);
        reports.sort(Comparator.comparing(Happening::time));
        return reports;
    }

    /** Who is asked for now: the ones that have waited longest, and all for whom there is nothing to ask. */
    private Set<String> turn(InsiderTrades source, Map<String, Instrument> companies) {
        asked.keySet().retainAll(companies.keySet());
        Set<String> turn = new HashSet<>();
        int left = COMPANIES;
        for (String id : companies.keySet().stream().sorted(Comparator.comparing(id -> asked.getOrDefault(id, 0L))).toList()) {
            boolean reported = source.symbolOf(companies.get(id)).known();
            if (reported && left-- <= 0) continue;
            turn.add(id);
            if (reported) asked.put(id, ++questions);
        }
        return turn;
    }

    @Override public String missing(Alert alert) {
        return silent.getOrDefault(alert.id(), "");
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
            String office = InsiderWords.function(first.role()), who = InsiderWords.person(first.person()) + (office.isEmpty() ? "" : ", " + office);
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
