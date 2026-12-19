package com.aresstack.aitrader.application.profiles;

import java.util.List;
import java.util.Optional;

/** All stored profiles in display order and the optional default for newly opened charts. */
public record IndicatorProfileSet(List<IndicatorProfile> profiles, String defaultId) {
    public IndicatorProfileSet {
        profiles = profiles == null ? List.of() : List.copyOf(profiles);
        String candidate = defaultId;
        if (candidate != null && profiles.stream().noneMatch(profile -> profile.id().equals(candidate))) defaultId = null;
    }

    public static IndicatorProfileSet empty() {
        return new IndicatorProfileSet(List.of(), null);
    }

    public Optional<IndicatorProfile> find(String id) {
        return profiles.stream().filter(profile -> profile.id().equals(id)).findFirst();
    }

    public Optional<IndicatorProfile> defaultProfile() {
        return defaultId == null ? Optional.empty() : find(defaultId);
    }
}
