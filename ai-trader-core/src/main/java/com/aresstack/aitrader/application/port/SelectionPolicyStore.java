package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.application.defaults.SelectionPolicy;

import java.util.Optional;

/** Persist the user's default-selection rules; format is an adapter concern. */
public interface SelectionPolicyStore {
    Optional<SelectionPolicy> load();

    void save(SelectionPolicy policy);
}
