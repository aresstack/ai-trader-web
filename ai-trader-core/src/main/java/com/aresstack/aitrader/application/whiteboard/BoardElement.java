package com.aresstack.aitrader.application.whiteboard;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * One thing on the whiteboard: an SVG element that passed {@link SvgReader}, with a name of its own. The board is
 * a list of these and nothing else, so what an advisor draws, what the user draws and what a file brings are
 * the same kind of thing and each can be changed alone.
 *
 * @param id         unique on its board; an advisor names it to change or remove the element
 * @param author     who drew it; an advisor never changes what the user drew
 * @param tag        the SVG element, one of {@link SvgReader#SHAPES}
 * @param attributes its geometry, colours and transform, as SVG writes them
 * @param text       the lines of a {@code text} element, separated by line feeds; empty for shapes
 */
public record BoardElement(String id, Author author, String tag, Map<String, String> attributes, String text) {
    /** Who drew an element. */
    public enum Author {
        USER, ADVISOR;

        public String word() {
            return this == USER ? "user" : "advisor";
        }
    }

    public BoardElement {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(tag, "tag");
        attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes == null ? Map.of() : attributes));
        text = text == null ? "" : text;
    }

    public String attribute(String name) {
        return attributes.getOrDefault(name, "");
    }

    public BoardElement withId(String newId) {
        return new BoardElement(newId, author, tag, attributes, text);
    }

    public BoardElement by(Author newAuthor) {
        return new BoardElement(id, newAuthor, tag, attributes, text);
    }

    public BoardElement with(String name, String value) {
        Map<String, String> changed = new LinkedHashMap<>(attributes);
        if (value == null || value.isBlank()) changed.remove(name);
        else changed.put(name, value);
        return new BoardElement(id, author, tag, changed, text);
    }

    public BoardElement withText(String lines) {
        return new BoardElement(id, author, tag, attributes, lines);
    }

    /** The same element, shifted on the board; its own geometry stays as it was drawn. */
    public BoardElement moved(double dx, double dy) {
        if (dx == 0 && dy == 0) return this;
        String transform = attribute("transform").strip();
        java.util.regex.Matcher first = java.util.regex.Pattern
                .compile("^translate\\(\\s*(-?[\\d.eE+-]+)(?:[\\s,]+(-?[\\d.eE+-]+))?\\s*\\)\\s*(.*)$", java.util.regex.Pattern.DOTALL)
                .matcher(transform);
        if (first.matches()) {
            try {
                double x = Double.parseDouble(first.group(1));
                double y = first.group(2) == null ? 0 : Double.parseDouble(first.group(2));
                return with("transform", ("translate(" + number(x + dx) + " " + number(y + dy) + ") " + first.group(3)).strip());
            } catch (NumberFormatException notANumber) {
                // Falls through to a translation in front.
            }
        }
        return with("transform", ("translate(" + number(dx) + " " + number(dy) + ") " + transform).strip());
    }

    /** A number as SVG writes it: no exponent, at most two decimals, no trailing zeros. */
    public static String number(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "0";
        String text = String.format(java.util.Locale.ROOT, "%.2f", value);
        if (text.contains(".")) text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
        return text.equals("-0") ? "0" : text;
    }
}
