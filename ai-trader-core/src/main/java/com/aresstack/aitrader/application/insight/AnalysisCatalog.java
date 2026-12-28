package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.insight.method.FundamentalMethod;
import com.aresstack.aitrader.application.insight.method.GeopoliticalMethod;
import com.aresstack.aitrader.application.insight.method.SynthesisMethod;
import com.aresstack.aitrader.application.insight.method.TechnicalMethod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The analysis methods the application offers, by id, in the order they were added. */
public final class AnalysisCatalog {
    private final Map<String, AnalysisMethod> methods = new LinkedHashMap<>();

    /** The fixed methods shipped with the application: three partial analyses and the synthesis above them. */
    public static AnalysisCatalog standard() {
        return new AnalysisCatalog().add(new GeopoliticalMethod()).add(new FundamentalMethod())
                .add(new TechnicalMethod()).add(new SynthesisMethod());
    }

    public synchronized AnalysisCatalog add(AnalysisMethod method) {
        if (!method.id().matches("[a-z][a-z0-9_]{1,40}")) throw new IllegalArgumentException("Ungültige Kennung: " + method.id());
        if (methods.putIfAbsent(method.id(), method) != null) {
            throw new IllegalArgumentException("Analyseverfahren doppelt angemeldet: " + method.id());
        }
        return this;
    }

    public synchronized List<AnalysisMethod> methods() {
        return new ArrayList<>(methods.values());
    }

    public synchronized Optional<AnalysisMethod> find(String id) {
        return Optional.ofNullable(methods.get(id));
    }
}
