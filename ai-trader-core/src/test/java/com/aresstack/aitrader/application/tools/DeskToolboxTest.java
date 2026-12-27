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
}
