package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Derivative search for the application. Forms are read from the provider and cached for a
 * while because their options rarely change; results are short-lived and only the last page
 * per finder is remembered so a reopened panel shows what the user last found. Calls run on
 * the caller's thread; views use a worker.
 */
public final class DerivativeFinder {
    private static final Duration FORM_VALIDITY = Duration.ofHours(6);

    private final DerivativeFinderPort port;
    private final Map<String, FinderForm> forms = new HashMap<>();
    private final Map<FinderKind, FinderResultPage> lastResults = new HashMap<>();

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

    /** Run the search at the provider; the result is remembered as the finder's last one. */
    public FinderResultPage search(FinderQuery query) {
        FinderResultPage page = port.search(query);
        synchronized (lastResults) {
            lastResults.put(query.kind(), page);
        }
        return page;
    }

    /** Run a search nobody typed into a finder window; that window keeps showing what the user last found. */
    public FinderResultPage look(FinderQuery query) {
        return port.search(query);
    }

    /** Resolve an underlying at the provider; empty for fragments shorter than the provider accepts. */
    public List<FinderOption> underlyings(FinderKind kind, String text) {
        if (text == null || text.strip().length() < 3) return List.of();
        return port.underlyings(kind, text.strip());
    }

    public Optional<FinderResultPage> lastResult(FinderKind kind) {
        synchronized (lastResults) {
            return Optional.ofNullable(lastResults.get(kind));
        }
    }

    public void forgetForms() {
        synchronized (forms) {
            forms.clear();
        }
    }
}
