package com.aresstack.aitrader.application.defaults;

import com.aresstack.aitrader.application.defaults.ListingRule.Purpose;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Rule-based defaults so the first result appears without configuration.
 *
 * <p>Venue priority: explicit user choice (handled by the caller), remembered choice for the
 * instrument, rule for type and issuer, issuer rule, type rule, perspective override, global
 * default, first available listing. Only available listings are ever chosen. Binding order
 * execution is explicitly outside this policy.
 */
public record SelectionPolicy(List<ListingRule> rules, String globalExchange, Map<String, String> perspectiveExchange,
                              boolean rememberManualChoice, Map<String, String> remembered,
                              List<ChartRule> chartRules, ChartRule globalChart,
                              boolean preselectChartVenue, List<String> chartExchanges) {
    /** The most liquid venues for charts, in order: Xetra, then Tradegate. */
    public static final List<String> DEFAULT_CHART_EXCHANGES = List.of("XTR", "TDG");

    public SelectionPolicy(List<ListingRule> rules, String globalExchange, Map<String, String> perspectiveExchange,
                           boolean rememberManualChoice, Map<String, String> remembered,
                           List<ChartRule> chartRules, ChartRule globalChart) {
        this(rules, globalExchange, perspectiveExchange, rememberManualChoice, remembered, chartRules, globalChart, true, DEFAULT_CHART_EXCHANGES);
    }

    public SelectionPolicy {
        chartExchanges = List.copyOf(chartExchanges == null ? DEFAULT_CHART_EXCHANGES : chartExchanges);
        rules = List.copyOf(rules == null ? List.of() : rules);
        globalExchange = globalExchange == null ? "" : globalExchange.strip();
        perspectiveExchange = Map.copyOf(perspectiveExchange == null ? Map.of() : perspectiveExchange);
        remembered = Map.copyOf(remembered == null ? Map.of() : remembered);
        chartRules = List.copyOf(chartRules == null ? List.of() : chartRules);
        globalChart = globalChart == null ? new ChartRule("", ChartRange.DEFAULT, ChartRange.DEFAULT_PERIOD, ChartStyle.CANDLESTICK) : globalChart;
    }

    /** Sensible starting rules; the user edits them in the settings and the store persists them. */
    public static SelectionPolicy defaults(String globalExchange) {
        return new SelectionPolicy(List.of(
                ListingRule.forType("Aktie", "FRA"),
                ListingRule.forType("Fonds", "ETR"),
                ListingRule.forType("Optionsschein", "STU"),
                ListingRule.forType("Index", "IX")),
                globalExchange == null || globalExchange.isBlank() ? "FRA" : globalExchange,
                Map.of(), true, Map.of(), List.of(
                new ChartRule("Index", ChartRange.DEFAULT, ChartRange.DEFAULT_PERIOD, ChartStyle.CANDLESTICK),
                new ChartRule("Fonds", ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY, ChartStyle.MOUNTAIN)),
                new ChartRule("", ChartRange.DEFAULT, ChartRange.DEFAULT_PERIOD, ChartStyle.CANDLESTICK));
    }

    /** Choose the listing for the purpose, or empty when no listing is available. */
    public Optional<Listing> chooseListing(Instrument instrument, List<Listing> available, Purpose purpose,
                                           String perspectiveId) {
        if (available == null || available.isEmpty()) return Optional.empty();
        List<String> candidates = new java.util.ArrayList<>();
        if (instrument != null && remembered.containsKey(instrument.id())) candidates.add(remembered.get(instrument.id()));
        if (instrument != null) {
            rules.stream().filter(rule -> rule.matches(instrument, purpose))
                    .sorted(Comparator.comparingInt(ListingRule::specificity).reversed())
                    .forEach(rule -> candidates.add(rule.exchangeId()));
        }
        if (perspectiveId != null && perspectiveExchange.containsKey(perspectiveId)) candidates.add(perspectiveExchange.get(perspectiveId));
        if (!globalExchange.isEmpty()) candidates.add(globalExchange);
        for (String exchange : candidates) {
            Optional<Listing> match = available.stream()
                    .filter(listing -> listing.exchangeId().equalsIgnoreCase(exchange)).findFirst();
            if (match.isPresent()) return match;
        }
        return Optional.of(available.get(0));
    }

    /**
     * The venue a chart preselects in its dropdown when an instrument is opened: the first of the
     * chart exchanges that the instrument is listed on. Empty when the preselection is switched off
     * or none of them is available; the chart then keeps the venue it was given.
     */
    public Optional<Listing> chartListing(List<Listing> available) {
        if (!preselectChartVenue || available == null) return Optional.empty();
        for (String exchange : chartExchanges) {
            Optional<Listing> match = available.stream().filter(listing -> listing.exchangeId().equalsIgnoreCase(exchange)).findFirst();
            if (match.isPresent()) return match;
        }
        return Optional.empty();
    }

    public SelectionPolicy withChartVenuePreselection(boolean enabled, List<String> exchanges) {
        return new SelectionPolicy(rules, globalExchange, perspectiveExchange, rememberManualChoice, remembered, chartRules, globalChart,
                enabled, exchanges == null || exchanges.isEmpty() ? DEFAULT_CHART_EXCHANGES : exchanges);
    }

    public ChartSettings chartDefaults(Instrument instrument) {
        ChartRule rule = chartRules.stream().filter(candidate -> !candidate.instrumentType().isEmpty()
                && candidate.matches(instrument)).findFirst().orElse(globalChart);
        // Angelo, 2026-12-28: every new chart starts with today in one-minute candles, whatever a stored
        // rule says; remembering a choice comes later. The rule still decides the style.
        return new ChartSettings(ChartRange.DEFAULT, ChartRange.DEFAULT_PERIOD, rule.style(), true, List.of(), List.of());
    }

    /** Record a manual venue choice when enabled; returns the unchanged policy otherwise. */
    public SelectionPolicy remember(String instrumentId, String exchangeId) {
        if (!rememberManualChoice || instrumentId == null || exchangeId == null) return this;
        if (exchangeId.equalsIgnoreCase(remembered.get(instrumentId))) return this;
        Map<String, String> updated = new LinkedHashMap<>(remembered);
        updated.put(instrumentId, exchangeId);
        return new SelectionPolicy(rules, globalExchange, perspectiveExchange, true, updated, chartRules, globalChart, preselectChartVenue, chartExchanges);
    }

    public SelectionPolicy withRules(List<ListingRule> updated) {
        return new SelectionPolicy(updated, globalExchange, perspectiveExchange, rememberManualChoice, remembered, chartRules, globalChart, preselectChartVenue, chartExchanges);
    }

    public SelectionPolicy withGlobalExchange(String exchange) {
        return new SelectionPolicy(rules, exchange, perspectiveExchange, rememberManualChoice, remembered, chartRules, globalChart, preselectChartVenue, chartExchanges);
    }

    public SelectionPolicy withPerspectiveExchange(String perspectiveId, String exchange) {
        Map<String, String> updated = new LinkedHashMap<>(perspectiveExchange);
        if (exchange == null || exchange.isBlank()) updated.remove(perspectiveId);
        else updated.put(Objects.requireNonNull(perspectiveId), exchange);
        return new SelectionPolicy(rules, globalExchange, updated, rememberManualChoice, remembered, chartRules, globalChart, preselectChartVenue, chartExchanges);
    }

    public SelectionPolicy withRememberManualChoice(boolean enabled) {
        return new SelectionPolicy(rules, globalExchange, perspectiveExchange, enabled, enabled ? remembered : Map.of(), chartRules, globalChart, preselectChartVenue, chartExchanges);
    }
}
