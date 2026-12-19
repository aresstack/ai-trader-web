package com.aresstack.aitrader.domain.finder;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The provider's finder form for one product type: its fields in the provider's order. Read
 * from the provider, cached briefly, never hand-maintained.
 *
 * @param productType  the provider's product type value this form belongs to; empty for a finder without types
 * @param productTypes every product type the finder offers, so the UI can switch
 */
public record FinderForm(FinderKind kind, String productType, List<FinderOption> productTypes, List<FinderField> fields,
                         Instant collectedAt, String source, String sourceUrl) {
    public FinderForm {
        Objects.requireNonNull(kind, "kind");
        productType = productType == null ? "" : productType;
        productTypes = productTypes == null ? List.of() : List.copyOf(productTypes);
        fields = fields == null ? List.of() : List.copyOf(fields);
        collectedAt = collectedAt == null ? Instant.now() : collectedAt;
        source = source == null ? "" : source;
        sourceUrl = sourceUrl == null ? "" : sourceUrl;
    }

    public Optional<FinderField> field(String name) {
        return fields.stream().filter(field -> field.name().equals(name)).findFirst();
    }

    /** The field that takes the underlying, if the form has one. */
    public Optional<FinderField> underlyingField() {
        return fields.stream().filter(field -> field.type() == FinderField.Type.UNDERLYING).findFirst();
    }
}
