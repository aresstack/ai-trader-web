package com.aresstack.aitrader.application.tools;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Something the desk can do or show on request, described so that a model can call it: an
 * advisor inside the application or an outside agent over MCP. Tools are the one way in for
 * both, so what an assistant may do is exactly what is registered here.
 *
 * <p>Names are lower-case ASCII with underscores, because they travel through protocols that
 * allow little else.
 */
public record DeskTool(String name, String description, List<Parameter> parameters, Handler handler) {
    public DeskTool {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(handler, "handler");
        if (!name.matches("[a-z][a-z0-9_]{1,48}")) throw new IllegalArgumentException("Invalid tool name: " + name);
        if (description.isBlank()) throw new IllegalArgumentException("Tool " + name + " needs a description");
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
    }

    /** A tool without parameters. */
    public static DeskTool of(String name, String description, Handler handler) {
        return new DeskTool(name, description, List.of(), handler);
    }

    public enum Kind { TEXT, NUMBER, FLAG }

    /** One named argument; optional ones may be missing from the call. */
    public record Parameter(String name, String description, Kind kind, boolean required) {
        public Parameter {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(kind, "kind");
        }
    }

    /** Runs on the caller's thread; a tool that touches the user interface switches threads itself. */
    @FunctionalInterface
    public interface Handler {
        DeskToolResult call(Map<String, Object> arguments) throws Exception;
    }
}
