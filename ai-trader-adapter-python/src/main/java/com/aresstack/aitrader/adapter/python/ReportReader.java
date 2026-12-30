package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.application.python.PythonReport;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/** Reads what {@code room.py} wrote about a script that ran. */
final class ReportReader {
    private static final ObjectMapper JSON = new ObjectMapper();

    private ReportReader() {
    }

    /** @param stopped whether the user asked for the end; the interpreter knows only that it was interrupted */
    static PythonReport read(String json, List<String> origins, boolean stopped) {
        try {
            JsonNode result = JSON.readTree(json);
            PythonReport.End end = switch (result.path("end").asText()) {
                case "ok" -> PythonReport.End.OK;
                case "error" -> PythonReport.End.ERROR;
                case "time" -> stopped ? PythonReport.End.STOPPED : PythonReport.End.TIME;
                case "memory" -> PythonReport.End.MEMORY;
                default -> PythonReport.End.BROKEN;
            };
            List<PythonReport.Part> parts = new ArrayList<>();
            for (JsonNode part : result.path("parts")) {
                switch (part.path("kind").asText()) {
                    case "text" -> parts.add(new PythonReport.Text(part.path("text").asText()));
                    case "table" -> parts.add(table(part));
                    case "picture" -> parts.add(new PythonReport.Picture(part.path("title").asText(), part.path("about").asText(),
                            Base64.getDecoder().decode(part.path("png").asText())));
                    default -> {
                        // A later version of the page may show more than this one can.
                    }
                }
            }
            return new PythonReport(end, result.path("error").asText(), texts(result.path("place")), parts,
                    texts(result.path("notes")), origins, result.path("seconds").asDouble(), result.path("cut").asBoolean());
        } catch (JsonProcessingException | IllegalArgumentException unreadable) {
            return PythonReport.broken("Das Ergebnis war nicht lesbar.");
        }
    }

    private static PythonReport.Table table(JsonNode part) {
        List<PythonReport.Column> columns = new ArrayList<>();
        for (JsonNode column : part.path("columns")) {
            columns.add(new PythonReport.Column(column.path("name").asText(),
                    PythonReport.Kind.valueOf(column.path("kind").asText("text").toUpperCase(Locale.ROOT)), column.path("digits").asInt()));
        }
        List<List<Object>> rows = new ArrayList<>();
        for (JsonNode row : part.path("rows")) {
            List<Object> entries = new ArrayList<>(row.size());
            for (JsonNode entry : row) entries.add(entry(entry));
            rows.add(entries);
        }
        return new PythonReport.Table(part.path("title").asText(), columns, rows, part.path("index").asInt(),
                part.path("moreRows").asInt(), part.path("moreColumns").asInt());
    }

    private static Object entry(JsonNode entry) {
        if (entry.isNull()) return null;
        if (entry.isBoolean()) return entry.asBoolean();
        if (entry.isIntegralNumber() && entry.canConvertToLong()) return entry.asLong();
        return entry.isNumber() ? (Object) entry.asDouble() : entry.asText();
    }

    private static List<String> texts(JsonNode list) {
        List<String> texts = new ArrayList<>();
        list.forEach(text -> texts.add(text.asText()));
        return texts;
    }
}
