package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.application.chart.template.ChartTemplateSet;

/** Keeps the user's chart templates. */
public interface ChartTemplateStore {
    ChartTemplateSet load();

    void save(ChartTemplateSet templates);
}
