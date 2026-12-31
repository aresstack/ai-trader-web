package com.aresstack.aitrader.application.chart.template;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductKinds;

import java.util.Locale;

/** What kind of security a chart window belongs to. New charts of each kind can start with a template of their own. */
public enum ChartedKind {
    SHARE("Aktien"),
    INDEX("Indizes"),
    /** Also while the chart shows the share behind the product: what counts is what the user has chosen. */
    PRODUCT("Optionsscheine und Zertifikate"),
    OTHER("Fonds, Währungen und anderes");

    private final String label;

    ChartedKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static ChartedKind of(Instrument instrument) {
        if (instrument == null) return OTHER;
        if (ProductKinds.derived(instrument)) return PRODUCT;
        String type = instrument.type().strip().toLowerCase(Locale.ROOT);
        if (type.equals("aktie") || type.equals("share")) return SHARE;
        return type.equals("index") || instrument.isIndex() ? INDEX : OTHER;
    }
}
