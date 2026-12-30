package com.aresstack.aitrader.application.tools;

import java.util.List;

/** The parameters of a tool as the JSON schema that every protocol for calling tools asks for. */
public final class ToolSchema {
    private ToolSchema() {
    }

    public static String of(DeskTool tool) {
        return object(tool.parameters());
    }

    private static String object(List<DeskTool.Parameter> parameters) {
        String properties = String.join(",", parameters.stream()
                .map(parameter -> text(parameter.name()) + ":{" + type(parameter) + ",\"description\":" + text(parameter.description()) + "}").toList());
        String required = String.join(",", parameters.stream().filter(DeskTool.Parameter::required).map(parameter -> text(parameter.name())).toList());
        return "{\"type\":\"object\",\"properties\":{" + properties + "},\"required\":[" + required + "]}";
    }

    private static String type(DeskTool.Parameter parameter) {
        return switch (parameter.kind()) {
            case TEXT -> "\"type\":\"string\"";
            case NUMBER -> "\"type\":\"number\"";
            case FLAG -> "\"type\":\"boolean\"";
            case LIST -> "\"type\":\"array\",\"items\":" + object(parameter.fields());
        };
    }

    private static String text(String words) {
        StringBuilder json = new StringBuilder("\"");
        for (char letter : words.toCharArray()) {
            switch (letter) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\n' -> json.append("\\n");
                case '\t' -> json.append("\\t");
                default -> {
                    if (letter < 0x20) json.append(String.format("\\u%04x", (int) letter));
                    else json.append(letter);
                }
            }
        }
        return json.append('"').toString();
    }
}
