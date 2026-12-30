package com.aresstack.aitrader.application.tools;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DeskToolboxTest {
    @Test void toolsKeepTheirOrderAndAreFoundByName() throws Exception {
        DeskToolbox toolbox = new DeskToolbox()
                .register(DeskTool.of("desk_state", "What the desk shows.", arguments -> DeskToolResult.text("state")))
                .register(new DeskTool("desk_screenshot", "A picture of the window.",
                        List.of(new DeskTool.Parameter("max_width", "Widest picture in pixels.", DeskTool.Kind.NUMBER, false)),
                        arguments -> new DeskToolResult.Picture(new byte[] {1}, null)));
        assertEquals(List.of("desk_state", "desk_screenshot"), toolbox.tools().stream().map(DeskTool::name).toList());
        DeskToolResult result = toolbox.find("desk_state").orElseThrow().handler().call(Map.of());
        assertEquals(new DeskToolResult.Text("state"), result);
        assertTrue(toolbox.find("missing").isEmpty());
        assertEquals("", ((DeskToolResult.Picture) toolbox.find("desk_screenshot").orElseThrow().handler().call(Map.of())).caption());
    }

    @Test void aNameMustTravelThroughProtocolsAndBeUnique() {
        assertThrows(IllegalArgumentException.class, () -> DeskTool.of("Bildschirmfoto", "x", arguments -> DeskToolResult.text("")));
        assertThrows(IllegalArgumentException.class, () -> DeskTool.of("desk state", "x", arguments -> DeskToolResult.text("")));
        assertThrows(IllegalArgumentException.class, () -> DeskTool.of("desk_state", " ", arguments -> DeskToolResult.text("")));
        DeskToolbox toolbox = new DeskToolbox().register(DeskTool.of("desk_state", "x", arguments -> DeskToolResult.text("")));
        assertThrows(IllegalArgumentException.class, () -> toolbox.register(DeskTool.of("desk_state", "y", arguments -> DeskToolResult.text(""))));
    }

    @Test void aTopicIsToldBySomebodyOrByItsFirstTool() {
        DeskToolbox toolbox = new DeskToolbox()
                .register(DeskTool.of("world_news", "Headlines. Newest first.", arguments -> DeskToolResult.text("")))
                .register(DeskTool.of("alarm_list", "The price alarms the user has set. Only those that wait.", arguments -> DeskToolResult.text("")))
                .register(DeskTool.of("world_impact", "What it means.", arguments -> DeskToolResult.text("")))
                .topic(ToolTopic.of("world", "the news of the world", "Frag dort zuerst.", "welt"))
                .topic(ToolTopic.of("world", "which shares an event reaches", "", "betroffen", "Welt"))
                .topic(ToolTopic.of("replay", "nobody has a tool for this", ""));
        assertEquals(List.of(new ToolTopic("world", "the news of the world; which shares an event reaches", "Frag dort zuerst.", List.of("welt", "betroffen")),
                new ToolTopic("alarm", "The price alarms the user has set.", "", List.of("alarm"))), toolbox.topics());
        assertEquals(List.of("alarm"), toolbox.undescribed());
    }

    @Test void theWordsOfATopicAreFoundInsideOthersButAShortOneStandsAlone() {
        ToolTopic chart = ToolTopic.of("chart", "", "", "muster", "RSI", "Kopf-Schulter", "wie oft");
        assertEquals(1, chart.meant("Siehst du da ein Umkehrmuster?"));
        assertEquals(2, chart.meant("Blende den RSI ein, und dann die Kopf-Schulter-Formation."));
        assertEquals(0, chart.meant("Was sagt Ersin dazu, wie immer oft?"));
        assertEquals(1, chart.meant("Und wie  oft\nwar das richtig"));
        assertEquals(0, chart.meant(null));
        assertEquals("chart", ToolTopic.of("chart_draw"));
        assertEquals("desk", ToolTopic.of("desk"));
    }

    @Test void whatAModelCallsByAnotherNameIsTakenForTheOneThatIsMissing() throws Exception {
        DeskTool read = new DeskTool("view_read", "Reads a window.", List.of(new DeskTool.Parameter("panel", "The window.", DeskTool.Kind.TEXT, true),
                new DeskTool.Parameter("rows", "Most rows.", DeskTool.Kind.NUMBER, false)), arguments -> DeskToolResult.text(arguments.toString()));
        assertEquals("{panel=chart}", text(read.call(Map.of("window", "chart"))));
        assertEquals("{rows=3, panel=chart}", text(read.call(new java.util.TreeMap<>(Map.of("rows", 3, "window", "chart")))));
        assertEquals("{panel=chart}", text(read.call(Map.of("panel", "chart"))));
        // Nothing is missing, so what the tool does not know is only told.
        assertEquals("{containing=Doji, panel=chart}\n(Nicht beachtet, weil dieses Werkzeug es nicht kennt: containing. Es nimmt: panel, rows.)",
                text(read.call(new java.util.TreeMap<>(Map.of("panel", "chart", "containing", "Doji")))));
        assertEquals("Es fehlt panel (The window.). Es nimmt: panel, rows.",
                assertThrows(IllegalArgumentException.class, () -> read.call(Map.of("rows", 3))).getMessage());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> read.call(new java.util.TreeMap<>(Map.of("window", "chart", "id", "7")))).getMessage()
                .contains("Nicht bekannt: id, window."));
        assertEquals("Es fehlt panel (The window.). Es nimmt: panel, rows.", assertThrows(IllegalArgumentException.class, () -> read.call(null)).getMessage());
    }

    @Test void aToolThatAsksForAnIsinAlsoTakesTheName() throws Exception {
        List<DeskTool.Parameter> isin = List.of(new DeskTool.Parameter("isin", "ISIN of the share.", DeskTool.Kind.TEXT, true));
        DeskToolbox toolbox = new DeskToolbox()
                .register(new DeskTool("statistics_security", "How much a share fluctuates.", isin, arguments -> DeskToolResult.text(arguments.toString())))
                .isinByName(words -> switch (words) {
                    case "Demo Chemie AG" -> "XX00DEMOS043";
                    case "Demo" -> throw new IllegalArgumentException("Das können mehrere sein: Demo Chemie AG; Demo Bank AG.");
                    default -> "";
                });
        DeskTool statistics = toolbox.find("statistics_security").orElseThrow();
        assertEquals("{isin=XX00DEMOS043}", text(statistics.call(Map.of("isin", " Demo Chemie AG "))));
        assertEquals("{isin=XX00DEMOS035}", text(statistics.call(Map.of("isin", "XX00DEMOS035"))));
        // What nobody knows goes to the tool as it came: it says best what it cannot do with it.
        assertEquals("{isin=Zeitmaschine}", text(statistics.call(Map.of("isin", "Zeitmaschine"))));
        assertEquals("Das können mehrere sein: Demo Chemie AG; Demo Bank AG.",
                assertThrows(IllegalArgumentException.class, () -> statistics.call(Map.of("isin", "Demo"))).getMessage());
    }

    private static String text(DeskToolResult result) {
        return ((DeskToolResult.Text) result).text();
    }
}
