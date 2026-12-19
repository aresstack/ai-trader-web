package com.aresstack.aitrader.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Company master data as the provider describes it.
 *
 * @param attributes further labelled facts in the provider's order, e.g. "Land", "Mitarbeiter"
 */
public record CompanyProfile(String name, String description, String sector, String branch, String country,
                             Map<String, String> attributes) {
    public CompanyProfile {
        name = name == null ? "" : name;
        description = description == null ? "" : description;
        sector = sector == null ? "" : sector;
        branch = branch == null ? "" : branch;
        country = country == null ? "" : country;
        attributes = attributes == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    public static CompanyProfile empty() {
        return new CompanyProfile("", "", "", "", "", Map.of());
    }

    public boolean isEmpty() {
        return description.isEmpty() && sector.isEmpty() && branch.isEmpty() && attributes.isEmpty();
    }
}
