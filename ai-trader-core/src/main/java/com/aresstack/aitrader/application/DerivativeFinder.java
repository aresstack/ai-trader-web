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
        String key = kind + "/" + (productType == null ? "" : productType);
        FinderForm cached;
        synchronized (forms) {
            cached = forms.get(key);
        }
        if (cached != null && cached.collectedAt().plus(FORM_VALIDITY).isAfter(Instant.now())) return cached;
        FinderForm fresh = port.form(kind, productType == null ? "" : productType);
        synchronized (forms) {
            forms.put(key, fresh);
            // The same form answers for the product type the provider resolved it to.
            forms.put(kind + "/" + fresh.productType(), fresh);
        }
        return fresh;
    }

    /** Run the search at the provider; the result is remembered as the finder's last one. */
    public FinderResultPage search(FinderQuery query) {
        FinderResultPage page = port.search(query);
        synchronized (lastResults) {
            lastResults.put(query.kind(), page);
        }
        return page;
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
