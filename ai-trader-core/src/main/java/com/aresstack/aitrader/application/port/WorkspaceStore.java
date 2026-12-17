package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;

import java.util.List;

/** Persist workspace layouts; the format (JSON, schema version) is an adapter concern. */
public interface WorkspaceStore {
    List<WorkspaceConfiguration> load();

    void save(List<WorkspaceConfiguration> configurations);
}
