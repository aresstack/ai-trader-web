package com.aresstack.aitrader.application.research;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The services of the market research features (screener, sectors, market map, event calendar,
 * international news, insider trades, ETF screener, quote sources), found by their interface.
 *
 * <p>Each feature defines its own service interfaces in its own package and provides them here
 * when it is installed. Another feature asks for an interface at the moment it needs it and
 * copes with an empty answer, so a missing or failed feature never takes the others down.
 */
public final class ResearchServices implements AutoCloseable {
    private final Map<Class<?>, Object> services = new ConcurrentHashMap<>();

    /** Provide the implementation of a service interface; a later one replaces an earlier one. */
    public <T> void provide(Class<T> type, T service) {
        services.put(Objects.requireNonNull(type, "type"), type.cast(Objects.requireNonNull(service, "service")));
    }

    /** The service, if its feature is installed. Ask when needed instead of keeping the answer. */
    public <T> Optional<T> find(Class<T> type) {
        return Optional.ofNullable(type.cast(services.get(type)));
    }

    /** The service, or the given stand-in when its feature is not installed. */
    public <T> T findOr(Class<T> type, T standIn) {
        return find(type).orElse(standIn);
    }

    /** The focus shared by all research views; always present. */
    public ResearchFocus focus() {
        return (ResearchFocus) services.computeIfAbsent(ResearchFocus.class, type -> new ResearchFocus());
    }

    /** Closes every provided service that can be closed; one failure does not stop the others. */
    @Override public void close() {
        List<Object> all = new ArrayList<>(services.values());
        services.clear();
        for (Object service : all) {
            if (service instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception ignored) {
                    // closing the application must not fail on one feature
                }
            }
        }
    }
}
