package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.chart.ShortName;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Derivative search for the application. Forms are read from the provider and cached for a
 * while because their options rarely change, and so is which underlying belongs to a name. What
 * a search found is remembered with its time, so that whoever comes back to it sees it at once;
 * whether it is still recent enough is up to the caller. Calls run on the caller's thread; views
 * use a worker.
 */
public final class DerivativeFinder {
    private static final Duration FORM_VALIDITY = Duration.ofHours(6), UNDERLYING_VALIDITY = Duration.ofHours(6);
    /** The searches used longest ago are forgotten first. */
    private static final int PAGES = 80, UNDERLYINGS = 200;

    private final DerivativeFinderPort port;
    private final Map<String, FinderForm> forms = new HashMap<>();
    private final Map<FinderQuery, FinderResultPage> pages = lastUsed(PAGES);
    private final Map<String, Found> underlyings = lastUsed(UNDERLYINGS);

    /** What the provider knows under a name or number. */
    private record Found(List<FinderOption> options, Instant at) {
    }

    public DerivativeFinder(DerivativeFinderPort port) {
        this.port = Objects.requireNonNull(port, "port");
    }

    /** The provider's form, from the cache when it is recent enough. */
    public FinderForm form(FinderKind kind, String productType) {
        Optional<FinderForm> known = knownForm(kind, productType);
        if (known.isPresent()) return known.get();
        FinderForm fresh = port.form(kind, productType == null ? "" : productType);
        synchronized (forms) {
            forms.put(key(kind, productType), fresh);
            // The same form answers for the product type the provider resolved it to.
            forms.put(kind + "/" + fresh.productType(), fresh);
        }
        return fresh;
    }

    /** The form as far as it is in the cache; asks nobody. */
    public Optional<FinderForm> knownForm(FinderKind kind, String productType) {
        synchronized (forms) {
            return Optional.ofNullable(forms.get(key(kind, productType))).filter(form -> form.collectedAt().plus(FORM_VALIDITY).isAfter(Instant.now()));
        }
    }

    private static String key(FinderKind kind, String productType) {
        return kind + "/" + (productType == null ? "" : productType);
    }

    /** Run the search at the provider; what it found is remembered for {@link #known}. */
    public FinderResultPage search(FinderQuery query) {
        FinderResultPage page = port.search(query);
        if (!page.failed()) {
            synchronized (pages) {
                pages.put(query, page);
            }
        }
        return page;
    }

    /** What the last search with exactly these criteria found, however long ago; asks nobody. */
    public Optional<FinderResultPage> known(FinderQuery query) {
        synchronized (pages) {
            return Optional.ofNullable(pages.get(query));
        }
    }

    /** Run a search whose caller keeps what it found himself. */
    public FinderResultPage look(FinderQuery query) {
        return port.search(query);
    }

    /** Resolve an underlying at the provider; empty for fragments shorter than the provider accepts. */
    public List<FinderOption> underlyings(FinderKind kind, String text) {
        if (text == null || text.strip().length() < 3) return List.of();
        String key = key(kind, text.strip().toUpperCase(Locale.ROOT));
        synchronized (underlyings) {
            Found before = underlyings.get(key);
            if (before != null && before.at().plus(UNDERLYING_VALIDITY).isAfter(Instant.now())) return before.options();
        }
        List<FinderOption> options = port.underlyings(kind, text.strip());
        // Nothing found may also mean that the provider did not answer.
        if (!options.isEmpty()) {
            synchronized (underlyings) {
                underlyings.put(key, new Found(List.copyOf(options), Instant.now()));
            }
        }
        return options;
    }

    /**
     * What the provider calls this security, by ISIN, WKN and at last by name. Of several companies the one that is
     * called exactly so, never just the first; {@link #candidates} has them all.
     */
    public Optional<FinderOption> underlying(FinderKind kind, Instrument instrument) {
        for (String id : List.of(instrument.isin(), instrument.wkn())) {
            List<FinderOption> found = underlyings(kind, id);
            if (!found.isEmpty()) return Optional.of(found.getFirst());
        }
        List<FinderOption> named = candidates(kind, instrument);
        if (named.size() == 1) return Optional.of(named.getFirst());
        Optional<FinderOption> same = named.stream().filter(option -> option.label().equalsIgnoreCase(instrument.name().strip())).findFirst();
        if (same.isPresent()) return same;
        // "Expand Energy Corporation" is "Expand Energy Corp. Reg. Shares DL -,01" elsewhere; "Siemens" is never "Siemens Energy".
        List<FinderOption> company = named.stream().filter(option -> ShortName.whole(option.label()).equalsIgnoreCase(ShortName.whole(instrument.name()))).toList();
        return company.size() == 1 ? Optional.of(company.getFirst()) : Optional.empty();
    }

    /** Everything the provider knows under the name of this security, written out or without its legal form. */
    public List<FinderOption> candidates(FinderKind kind, Instrument instrument) {
        List<FinderOption> named = underlyings(kind, instrument.name());
        return named.isEmpty() ? underlyings(kind, ShortName.whole(instrument.name())) : named;
    }

    private static <K, V> Map<K, V> lastUsed(int most) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > most;
            }
        };
    }

    public void forgetForms() {
        synchronized (forms) {
            forms.clear();
        }
    }
}
