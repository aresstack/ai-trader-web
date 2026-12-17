package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.application.workspace.PerspectiveSet;

/** Persist perspectives; the format (JSON, schema version) is an adapter concern. */
public interface WorkspaceStore {
    PerspectiveSet load();

    void save(PerspectiveSet perspectives);
}
