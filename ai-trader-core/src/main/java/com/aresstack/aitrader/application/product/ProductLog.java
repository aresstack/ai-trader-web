package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * What the program's log says about products. The demo knows everything at once; with the products of the user only the
 * log tells afterwards which underlyings were found, how long that took and what was missing. What somebody holds and
 * what it is worth does not belong into it.
 */
final class ProductLog {
    private static final System.Logger LOG = System.getLogger(ProductLog.class.getName());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);

    /** What was said already and would otherwise be repeated with every price. */
    private final Set<String> said = ConcurrentHashMap.newKeySet();

    /**
     * What a lookup has found out about one security.
     *
     * @param failure why it broke off; null when it went through
     * @param pause   when it is looked up again; null when nothing is missing
     */
    static void lookedUp(ProductLink link, RuntimeException failure, Duration took, Duration pause) {
        tell(name(link.instrument()) + ": " + found(link) + after(took) + (failure == null ? "" : ", abgebrochen: " + failure)
                + (pause == null ? "" : ", nächster Versuch in " + pause.toMinutes() + " min"));
    }

    /** What the search for a successor came to. */
    static void succeeded(ProductLink old, ProductSuccessors.Answer answer, Duration took) {
        int found = answer.successors().size();
        tell(name(old.instrument()) + ": " + (found == 0 ? "kein Nachfolger, " + answer.message() : found + " Nachfolger") + after(took));
    }

    /**
     * How far a product can be valued, once for each thing that is missing.
     *
     * @param took from the moment somebody wanted to know to the first answer; null for a later one
     */
    void valued(ProductSituation situation, Duration took) {
        if (!situation.link().known()) return;
        once(name(situation.link().instrument()) + ": " + (situation.gap().isEmpty() ? "Lage berechnet" : situation.gap()), took);
    }

    /** Where the price of an underlying comes from while its own venue has none that is current, once for each source. */
    void elsewhere(Instrument subject, Sourced<BigDecimal> price, Duration took) {
        once(name(subject) + ": " + (price.available() ? "Kurs von " + price.source() + ", am eigenen Börsenplatz gibt es keinen aktuellen"
                : "nirgends ein aktueller Kurs"), took);
    }

    private void once(String line, Duration took) {
        if (said.add(line)) tell(line + after(took));
    }

    private static void tell(String line) {
        LOG.log(System.Logger.Level.INFO, line);
    }

    // ── Words ───────────────────────────────────────────────────

    private static String found(ProductLink link) {
        return switch (link.state()) {
            case ITSELF -> "kein Schein";
            case KNOWN -> "Basiswert " + name(link.subject()) + terms(link) + missing(link);
            case AMBIGUOUS -> "Basiswert nicht eindeutig, möglich sind "
                    + link.candidates().stream().map(ProductLog::name).collect(Collectors.joining(", ")) + terms(link);
            case SEARCHING, UNKNOWN -> "Basiswert nicht gefunden" + terms(link);
        };
    }

    /** ", Call, Basispreis 90 USD, bis 19.06.2026". */
    private static String terms(ProductLink link) {
        return link.terms().map(terms -> ", " + (link.type() == ProductType.UNKNOWN ? "Art unbekannt" : link.type().label())
                + level("Basispreis", terms.strike(), terms.underlyingCurrency()) + level("Schwelle", terms.barrier(), terms.underlyingCurrency())
                + link.lastDay().map(day -> ", bis " + DAY.format(day)).orElse(", ohne Ende")).orElse("");
    }

    private static String level(String name, BigDecimal level, String currency) {
        return level == null ? "" : ", " + name + " " + level.toPlainString() + (currency.isEmpty() ? "" : " " + currency);
    }

    /** What has to be there for every window to show the underlying and for the product to be valued. */
    private static String missing(ProductLink link) {
        List<String> missing = new ArrayList<>();
        if (link.terms().isEmpty()) missing.add("Bedingungen");
        else if (link.terms().get().ratio() == null) missing.add("Bezugsverhältnis");
        if (link.listing().isEmpty()) missing.add("Börsenplatz");
        if (link.subject().isin().isBlank() && !link.subject().isIndex()) missing.add("ISIN");
        return link.listing().map(Listing::venue).map(venue -> ", Kurs von " + venue).orElse("")
                + (missing.isEmpty() ? "" : ", es fehlt: " + String.join(", ", missing));
    }

    private static String name(Instrument instrument) {
        String key = !instrument.wkn().isBlank() ? instrument.wkn() : !instrument.isin().isBlank() ? instrument.isin() : instrument.id();
        return instrument.name().isBlank() || instrument.name().equals(key) ? key : instrument.name() + " (" + key + ")";
    }

    private static String after(Duration took) {
        return took == null ? "" : String.format(Locale.GERMANY, " (nach %.1f s)", took.toMillis() / 1000.0);
    }
}
