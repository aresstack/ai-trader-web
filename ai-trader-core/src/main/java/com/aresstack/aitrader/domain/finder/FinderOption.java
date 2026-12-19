package com.aresstack.aitrader.domain.finder;

/** One choice of a finder field: the provider's value and its display label. */
public record FinderOption(String value, String label) {
    public FinderOption {
        value = value == null ? "" : value;
        label = label == null || label.isBlank() ? value : label;
    }

    @Override public String toString() {
        return label;
    }
}
