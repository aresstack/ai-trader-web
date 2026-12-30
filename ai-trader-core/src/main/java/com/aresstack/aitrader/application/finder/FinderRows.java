package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.DerivativeFinder;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.derivative.UnderlyingLink;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Products read from the provider's finders. Each one is kept with the price of its underlying at the moment
 * it was read, so that both still belong together some minutes later and another target needs no new question.
 */
final class FinderRows {
    /** How long rows count as the provider's present offer. */
    static final Duration CURRENT = Duration.ofMinutes(5);
    /** How long they are good enough while somebody drags a target. */
    static final Duration USABLE = Duration.ofMinutes(30);
    private static final int KEPT = 240;
    private static final Pattern NUMBER = Pattern.compile("\\d[\\d.]*(?:,\\d+)?");
    /** What the provider says about the underlying of a search, e.g. "(Aktuell: 187.36 EUR | 18.12.26 21:49 | Xetra)". */
    private static final Pattern CURRENT_PRICE = Pattern.compile("Aktuell:\\s*(\\d[\\d.,]*)\\s*([A-Z]{3})?");

    /**
     * @param page  the provider's page of the product
     * @param price price of the underlying when the row was read, in the currency of the product's levels
     * @param at    when the row was read
     */
    record Row(DerivativeTerms terms, BigDecimal bid, BigDecimal ask, String page, Sourced<BigDecimal> price, Instant at) {
    }

    /**
     * @param more     whether there are further products beyond the ones read
     * @param currency the currency most rows write their levels in; empty when they name none
     */
    record Fetched(List<Row> rows, boolean more, String currency, Instant at) {
    }

    /** The provider did not answer; the message is one for the user. */
    static final class Unreachable extends RuntimeException {
        Unreachable(String message) {
            super(message == null || message.isBlank() ? "comdirect antwortet gerade nicht." : message, null, false, false);
        }
    }

    /** All products of one kind on one underlying from one issuer, whatever limits they were asked for with. */
    private record Shelf(String underlying, ProductType type, String issuer) {
    }

    private final DerivativeFinder finder;
    private final DerivativeAnalysis derivatives;
    private final Runnable beforeAsking;
    private final Clock clock;
    private final Map<String, FinderOption> underlyings = new ConcurrentHashMap<>();
    private final Map<String, String> spreadKeys = new ConcurrentHashMap<>();
    /** Names by the provider's keys, from the forms read so far. */
    private final Map<String, String> issuers = new LinkedHashMap<>();
    private final Map<FinderQuery, Fetched> fetched = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<FinderQuery, Fetched> eldest) {
            return size() > KEPT;
        }
    };
    private final Map<Shelf, List<Fetched>> shelves = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Shelf, List<Fetched>> eldest) {
            return size() > KEPT;
        }
    };

    /** @param beforeAsking called before every question to the provider; it may throw to call the question off */
    FinderRows(DerivativeFinder finder, DerivativeAnalysis derivatives, Runnable beforeAsking, Clock clock) {
        this.finder = finder;
        this.derivatives = derivatives;
        this.beforeAsking = beforeAsking;
        this.clock = clock;
    }

    private <T> T ask(Supplier<T> question) {
        beforeAsking.run();
        try {
            return question.get();
        } catch (RuntimeException e) {
            throw new Unreachable(e.getMessage());
        }
    }

    /** The form that lists the family; empty when the provider has no such type. */
    Optional<FinderForm> form(ProductFamily family) {
        FinderKind kind = family.finder().orElseThrow();
        FinderForm form = form(kind, "");
        if (kind == FinderKind.CERTIFICATES) {
            Optional<FinderOption> type = family.providerType(form.productTypes());
            if (type.isEmpty()) return Optional.empty();
            if (!type.get().value().equals(form.productType())) form = form(kind, type.get().value());
        }
        return Optional.of(form);
    }

    private FinderForm form(FinderKind kind, String type) {
        Optional<FinderForm> known = finder.knownForm(kind, type);
        FinderForm form = known.orElseGet(() -> ask(() -> finder.form(kind, type)));
        synchronized (issuers) {
            issuers.putAll(new FormFiller(form).issuers());
        }
        return form;
    }

    List<String> issuers() {
        synchronized (issuers) {
            return issuers.values().stream().distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
        }
    }

    /** The name behind the provider's key for an issuer; empty while no form told it. A name stays as it is. */
    String issuerName(String issuer) {
        synchronized (issuers) {
            return issuers.getOrDefault(issuer, issuer.chars().allMatch(Character::isDigit) ? "" : issuer);
        }
    }

    /** What the provider calls the underlying, by ISIN, WKN and at last by name; found once, it is never asked for again. */
    Optional<FinderOption> underlying(Instrument instrument, FinderKind kind) {
        Optional<FinderOption> known = knownUnderlying(instrument, kind);
        if (known.isPresent()) return known;
        Optional<FinderOption> found = Optional.empty();
        for (String id : List.of(instrument.isin(), instrument.wkn())) {
            if (found.isEmpty() && id.strip().length() >= 3) found = ask(() -> finder.underlyings(kind, id.strip())).stream().findFirst();
        }
        if (found.isEmpty()) found = byName(instrument.name(), kind);
        found.ifPresent(option -> underlyings.put(key(instrument, kind), option));
        return found;
    }

    /** The same without asking the provider. */
    Optional<FinderOption> knownUnderlying(Instrument instrument, FinderKind kind) {
        return Optional.ofNullable(underlyings.get(key(instrument, kind)));
    }

    private static String key(Instrument instrument, FinderKind kind) {
        return kind + "/" + (instrument.isin().isBlank() ? instrument.id() : instrument.isin());
    }

    /** The only underlying of that name, or the one that is called exactly like it; never just the first of several companies. */
    private Optional<FinderOption> byName(String name, FinderKind kind) {
        if (name.strip().length() < 3) return Optional.empty();
        List<FinderOption> options = ask(() -> finder.underlyings(kind, name.strip()));
        if (options.size() == 1) return Optional.of(options.getFirst());
        return options.stream().filter(option -> option.label().equalsIgnoreCase(name.strip())).findFirst();
    }

    /** The provider's key for the difference between ask and bid, once a hit list has shown it; empty before. */
    String spreadKey(FinderForm form) {
        return spreadKeys.getOrDefault(form.kind() + "/" + form.productType(), "");
    }

    /**
     * The first page of a search, from memory when it was read minutes ago.
     *
     * @param searched the kind of product the search asks for
     * @param price    present price of the underlying
     * @param currency currency of that price, and of the levels where a row does not name one
     */
    Fetched fetch(FinderQuery query, ProductType searched, Instrument underlying, String issuer, Sourced<BigDecimal> price, String currency) {
        Shelf shelf = new Shelf(query.values().getOrDefault("ID_NOTATION_UNDERLYING", ""), searched, issuer);
        Optional<Fetched> known = known(query);
        if (known.isPresent()) return shelve(shelf, known.get());
        FinderResultPage page = page(query);
        String spread = page.sortKeys().entrySet().stream().filter(entry -> entry.getKey().toLowerCase(Locale.ROOT).startsWith("spread")).map(Map.Entry::getValue).findFirst().orElse("");
        if (!spread.isBlank()) spreadKeys.put(query.kind() + "/" + query.productType(), spread + ":ASCENDING");
        Instant now = clock.instant();
        List<Row> rows = new ArrayList<>();
        Map<String, Integer> written = new LinkedHashMap<>();
        for (DerivativeHit hit : page.hits()) {
            Optional<DerivativeTerms> terms = derivatives.terms(query.kind(), hit, searched).filter(read -> read.type() == searched);
            if (terms.isEmpty()) continue;
            if (!terms.get().underlyingCurrency().isBlank()) written.merge(terms.get().underlyingCurrency(), 1, Integer::sum);
            row(hit, terms.get(), underlying, price, currency, now).ifPresent(rows::add);
        }
        String levels = written.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
        Fetched result = new Fetched(List.copyOf(rows), page.hasNext(), levels, now);
        synchronized (fetched) {
            fetched.put(query, result);
        }
        return shelve(shelf, result);
    }

    /** The same list may answer for an issuer's name and for the provider's key of it. */
    private Fetched shelve(Shelf shelf, Fetched list) {
        synchronized (fetched) {
            List<Fetched> lists = shelves.computeIfAbsent(shelf, ignored -> new ArrayList<>());
            if (!lists.contains(list)) lists.addFirst(list);
            lists.removeIf(old -> age(old).compareTo(USABLE) > 0);
        }
        return list;
    }

    /** The answer from memory; a list that fitted on one page is the same in every order. */
    private Optional<Fetched> known(FinderQuery query) {
        synchronized (fetched) {
            Fetched same = fetched.get(query);
            if (same != null && age(same).compareTo(CURRENT) < 0) return Optional.of(same);
            Fetched unsorted = fetched.get(query.withSort(""));
            return Optional.ofNullable(unsorted).filter(list -> !list.more() && age(list).compareTo(CURRENT) < 0);
        }
    }

    /** What the provider answers to a query just now. */
    FinderResultPage page(FinderQuery query) {
        FinderResultPage page = ask(() -> finder.look(query));
        if (page.failed()) throw new Unreachable(page.error());
        return page;
    }

    /** Every product of a kind read not longer ago, each once, the latest reading of it. */
    List<Row> rows(FinderOption underlying, ProductType type, String issuer, Duration age) {
        Map<String, Row> rows = new LinkedHashMap<>();
        synchronized (fetched) {
            for (Fetched part : shelves.getOrDefault(new Shelf(underlying.value(), type, issuer), List.of())) {
                if (age(part).compareTo(age) > 0) continue;
                for (Row row : part.rows()) rows.putIfAbsent(row.terms().product().key(), row);
            }
        }
        return List.copyOf(rows.values());
    }

    /** Rows whose levels turned out to be in another currency than assumed are read again. */
    void forget(FinderOption underlying) {
        synchronized (fetched) {
            fetched.keySet().removeIf(query -> underlying.value().equals(query.values().get("ID_NOTATION_UNDERLYING")));
            shelves.keySet().removeIf(shelf -> shelf.underlying().equals(underlying.value()));
        }
    }

    /** Price and currency of the underlying as the provider prints them above its list; the currency may be empty. */
    static Optional<Map.Entry<BigDecimal, String>> price(FinderResultPage page) {
        Matcher current = CURRENT_PRICE.matcher(page.summary());
        if (!current.find()) return Optional.empty();
        String digits = current.group(1).replaceAll("[.,]+$", "");
        // The provider writes this one number with a decimal point; a comma is one in any case.
        String plain = digits.contains(",") ? digits.replace(".", "").replace(',', '.') : digits.indexOf('.') != digits.lastIndexOf('.') ? digits.replace(".", "") : digits;
        BigDecimal price = new BigDecimal(plain);
        return price.signum() <= 0 ? Optional.empty() : Optional.of(Map.entry(price, current.group(2) == null ? "" : current.group(2)));
    }

    private Duration age(Fetched part) {
        return Duration.between(part.at(), clock.instant()).abs();
    }

    /** A product somebody can buy and sell now, with everything its row says; empty for any other. */
    private static Optional<Row> row(DerivativeHit hit, DerivativeTerms terms, Instrument underlying, Sourced<BigDecimal> price, String currency, Instant at) {
        BigDecimal bid = amount(hit, "geld");
        BigDecimal ask = amount(hit, "brief");
        if (bid == null || ask == null || ask.compareTo(bid) < 0) return Optional.empty();
        DerivativeTerms full = UnderlyingLink.attach(terms, underlying);
        if (full.underlyingCurrency().isBlank() && !currency.isBlank()) full = full.withConcludedCurrency(currency);
        return Optional.of(new Row(full, bid, ask, hit.url(), price, at));
    }

    private static BigDecimal amount(DerivativeHit hit, String label) {
        for (Map.Entry<String, String> cell : hit.cells().entrySet()) {
            if (!cell.getKey().strip().toLowerCase(Locale.ROOT).equals(label)) continue;
            Matcher number = NUMBER.matcher(cell.getValue());
            if (!number.find()) return null;
            BigDecimal value = new BigDecimal(number.group().replace(".", "").replace(',', '.'));
            return value.signum() > 0 ? value : null;
        }
        return null;
    }
}
