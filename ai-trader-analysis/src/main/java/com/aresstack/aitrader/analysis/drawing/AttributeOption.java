package com.aresstack.aitrader.analysis.drawing;

/**
 * An on/off variant of a drawing, offered as a check box in its menu.
 *
 * @param key   attribute key in {@link Drawing#attributes()}
 * @param value attribute value while the option is on; off removes the attribute
 * @param label German menu text
 */
public record AttributeOption(String key, String value, String label) {
    public boolean isOn(Drawing drawing) {
        return value.equals(drawing.attribute(key));
    }

    /** The drawing with the option switched on or off. */
    public Drawing apply(Drawing drawing, boolean on) {
        return drawing.withAttribute(key, on ? value : "");
    }
}
