package com.aresstack.aitrader.application.tools;

import com.aresstack.aitrader.domain.Isin;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Lets a tool that asks for an ISIN take whatever the user calls the security, its name or WKN. A model knows the name from
 * the conversation and seldom the number; it would guess one or ask another tool first.
 */
final class IsinByName {
    /** What such an argument is called in every tool. */
    static final String PARAMETER = "isin";

    private volatile UnaryOperator<String> finder = words -> "";

    void with(UnaryOperator<String> finder) {
        this.finder = finder;
    }

    /** The same tool, called with the ISIN of what was named. */
    DeskTool over(DeskTool tool) {
        boolean asks = tool.parameters().stream().anyMatch(parameter -> parameter.name().equals(PARAMETER) && parameter.kind() == DeskTool.Kind.TEXT);
        return asks ? new DeskTool(tool.name(), tool.description(), tool.parameters(), arguments -> tool.handler().call(found(arguments))) : tool;
    }

    private Map<String, Object> found(Map<String, Object> arguments) {
        if (!(arguments.get(PARAMETER) instanceof String words) || words.isBlank() || Isin.valid(words)) return arguments;
        String isin = finder.apply(words.strip());
        // The tool itself says best what it cannot do with a word nobody knows.
        if (isin == null || isin.isBlank()) return arguments;
        Map<String, Object> known = new LinkedHashMap<>(arguments);
        known.put(PARAMETER, isin);
        return known;
    }
}
