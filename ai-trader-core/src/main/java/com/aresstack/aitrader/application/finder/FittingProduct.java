package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;

import java.util.List;
import java.util.Objects;

/**
 * One product a search found, with what it means for the expectation.
 *
 * @param checks how it stands to the rules of thumb that apply to its kind
 * @param page   the provider's page of the product; empty when none is known
 */
public record FittingProduct(ProductFamily family, ProductAnswer answer, List<ProductRules.Check> checks, String page) {
    public FittingProduct {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(answer, "answer");
        checks = checks == null ? List.of() : List.copyOf(checks);
        page = page == null ? "" : page;
    }

    public InstrumentRef product() {
        return answer.terms().product();
    }

    /** The rules of thumb it does not keep; empty for a good choice. */
    public List<ProductRules.Check> broken() {
        return checks.stream().filter(check -> !check.kept()).toList();
    }

    /** Fits the expectation and keeps every rule of thumb. */
    public boolean recommended() {
        return answer.suitable() && broken().isEmpty();
    }
}
