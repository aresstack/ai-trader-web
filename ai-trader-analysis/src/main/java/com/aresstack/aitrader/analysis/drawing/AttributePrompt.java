package com.aresstack.aitrader.analysis.drawing;

/**
 * A value a tool asks for when a drawing is created, e.g. the text of an annotation.
 *
 * @param key   attribute key in {@link Drawing#attributes()}
 * @param label question shown to the user
 */
public record AttributePrompt(String key, String label) {
}
