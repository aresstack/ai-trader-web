package com.aresstack.aitrader.application.tools;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No tool tells a language model the number of a depot; a model still can say which depot it means. */
class DiscretionTest {
    private final List<Object> asked = new ArrayList<>();
    private final DeskToolbox toolbox = new DeskToolbox();

    private DeskTool tool(DeskTool.Handler handler) {
        toolbox.register(DeskTool.of("view_read", "Reads a window.", arguments -> {
            asked.add(arguments);
            return handler.call(arguments);
        }));
        return toolbox.find("view_read").orElseThrow();
    }

    @Test void anAnswerNamesTheDepotByItsEnd() throws Exception {
        DeskTool read = tool(arguments -> DeskToolResult.text("Depot = DEMO4567890 · zur Wahl: DEMO4567890, DEMO4567891, Übungskonto\nDepot DEMO4567890\nXDEMO45678901"));
        // Known only after the tool was registered, as after a login.
        toolbox.discretion().keep("Depot", "DEMO4567890");
        toolbox.discretion().keep("Depot", "DEMO4567891");
        assertEquals(DeskToolResult.text("Depot = Depot …890 · zur Wahl: Depot …890, Depot …891, Übungskonto\nDepot …890\nXDEMO45678901"), read.call(Map.of()));
    }

    @Test void whatAModelSendsBackIsUnderstood() throws Exception {
        DeskTool set = tool(arguments -> DeskToolResult.text("Depot steht jetzt auf „" + arguments.get("value") + "“."));
        toolbox.discretion().keep("Depot", "DEMO4567890");
        assertEquals(DeskToolResult.text("Depot steht jetzt auf „Depot …890“."), set.handler().call(Map.of("value", "Depot …890")));
        for (String meant : List.of("…890", "...890", "depot ... 890", "Depot …890")) set.handler().call(Map.of("value", meant));
        assertTrue(asked.stream().allMatch(Map.of("value", "DEMO4567890")::equals), asked.toString());

        asked.clear();
        set.handler().call(Map.of("target", "Optionen > Depot …890", "steps", List.of(Map.of("say", "Nimm das Depot …890.", "value", "Depot …890")), "rows", 3));
        assertEquals(List.of(Map.of("target", "Optionen > DEMO4567890",
                "steps", List.of(Map.of("say", "Nimm das Depot …890.", "value", "DEMO4567890")), "rows", 3)), asked, "in a sentence it stays");
    }

    @Test void whatAToolComplainsAboutSaysNoMore() {
        DeskTool read = tool(arguments -> {
            if (arguments.isEmpty()) throw new IllegalArgumentException("Zur Wahl: DEMO4567890.");
            throw new java.io.IOException("Konto DEMO4567890 antwortet nicht.");
        });
        toolbox.discretion().keep("Depot", "DEMO4567890");
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> read.call(Map.of()));
        assertEquals("Zur Wahl: Depot …890.", refused.getMessage());
        Exception failed = assertThrows(Exception.class, () -> read.handler().call(Map.of("rows", 1)));
        assertEquals("Konto Depot …890 antwortet nicht.", failed.getMessage());
    }

    @Test void whatHasNothingToHideStaysAsItIs() throws Exception {
        DeskToolResult said = DeskToolResult.text("Übungskonto"), picture = new DeskToolResult.Picture(new byte[] {1}, "Fenster DEMO4567890");
        DeskTool read = tool(arguments -> arguments.isEmpty() ? said : picture);
        assertSame(said, read.call(Map.of()));
        toolbox.discretion().keep("Depot", "DEMO4567890");
        assertSame(said, read.call(Map.of()));
        assertEquals("Fenster Depot …890", ((DeskToolResult.Picture) read.handler().call(Map.of("rows", 1))).caption());
        RuntimeException broken = new IllegalStateException("kaputt");
        DeskToolbox other = new DeskToolbox().register(DeskTool.of("view_set", "Sets.", arguments -> {
            throw broken;
        }));
        assertSame(broken, assertThrows(IllegalStateException.class, () -> other.tools().get(0).call(Map.of())));
    }

    @Test void twoWithTheSameEndAreToldApartAndAShortOneIsNotKept() {
        Discretion discretion = new Discretion();
        for (String number : List.of("100000000890", "200000001890", "200000001890", "12345", " ")) discretion.keep("Depot", number);
        discretion.keep("Depot", null);
        discretion.keep("Depot", "300000001890");
        assertEquals("Depot …890, Depot …1890, Depot …01890, 12345", discretion.hide("100000000890, 200000001890, 300000001890, 12345"));
        assertEquals("200000001890", discretion.reveal("…1890"));
        assertFalse(discretion.in("Depot …890"));
        assertTrue(discretion.in("Depot 100000000890"));
        assertEquals("100000000890123", discretion.hide("100000000890123"), "part of something longer");
    }
}
