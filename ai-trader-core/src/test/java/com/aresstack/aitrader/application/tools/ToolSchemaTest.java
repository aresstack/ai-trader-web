package com.aresstack.aitrader.application.tools;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ToolSchemaTest {
    private static DeskTool tool(DeskTool.Parameter... parameters) {
        return new DeskTool("show", "Shows something.", List.of(parameters), arguments -> DeskToolResult.text("ok"));
    }

    @Test
    void everyKindHasItsTypeAndAListNamesWhatItsEntriesHold() {
        assertEquals("{\"type\":\"object\",\"properties\":{},\"required\":[]}", ToolSchema.of(tool()));
        assertEquals("{\"type\":\"object\",\"properties\":{"
                        + "\"title\":{\"type\":\"string\",\"description\":\"The \\\"title\\\".\\nOne line.\"},"
                        + "\"steps\":{\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{"
                        + "\"say\":{\"type\":\"string\",\"description\":\"A sentence.\"},"
                        + "\"user\":{\"type\":\"boolean\",\"description\":\"The user does it.\"}},\"required\":[\"say\"]},\"description\":\"The steps.\"},"
                        + "\"rows\":{\"type\":\"number\",\"description\":\"How many.\"}},\"required\":[\"steps\"]}",
                ToolSchema.of(tool(
                        new DeskTool.Parameter("title", "The \"title\".\nOne line.", DeskTool.Kind.TEXT, false),
                        DeskTool.Parameter.list("steps", "The steps.", true, List.of(
                                new DeskTool.Parameter("say", "A sentence.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("user", "The user does it.", DeskTool.Kind.FLAG, false))),
                        new DeskTool.Parameter("rows", "How many.", DeskTool.Kind.NUMBER, false))));
    }

    @Test
    void onlyAListHasFields() {
        assertThrows(IllegalArgumentException.class, () -> new DeskTool.Parameter("steps", "The steps.", DeskTool.Kind.LIST, true));
        assertThrows(IllegalArgumentException.class, () -> new DeskTool.Parameter("say", "A sentence.", DeskTool.Kind.TEXT, true,
                List.of(new DeskTool.Parameter("x", "y", DeskTool.Kind.TEXT, true))));
    }
}
