package com.aresstack.aitrader.application.advisors;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolOffer;
import com.aresstack.aitrader.application.tools.ToolTopic;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvisorToolsTest {
    private static final String BRIEF = "Du siehst nach mit view_read und market_quote.";
    private final DeskToolbox toolbox = new DeskToolbox();
    private final AdvisorTools tools = new AdvisorTools(() -> toolbox, tool -> !tool.name().startsWith("desk"));

    AdvisorToolsTest() {
        for (String name : List.of("desk_screenshot", "conversation_read", "world_news", "view_read", "chart_draw", "plan_write", "market_quote", "evidence_ask", "python_run",
                "pullback_list", "whiteboard_draw")) {
            toolbox.register(DeskTool.of(name, "What " + name + " does.", arguments -> DeskToolResult.text(name)));
        }
        toolbox.topic(ToolTopic.of("chart", "charts", "", "chart", "trendlinie", "muster"));
        toolbox.topic(ToolTopic.of("evidence", "how often", "", "wie oft", "muster"));
        toolbox.topic(ToolTopic.of("whiteboard", "drawing", "", "zeichne"));
        toolbox.topic(ToolTopic.of("pullback", "falls", "", "rücksetzer"));
    }

    private ToolOffer offer(String advisor, String brief, String... said) {
        List<AdvisorModel.Turn> turns = new ArrayList<>();
        for (int i = 0; i < said.length; i++) turns.add(new AdvisorModel.Turn((said.length - i) % 2 == 1, said[i]));
        return tools.offer(new AdvisorModel.Request(advisor, brief, turns));
    }

    private static String names(ToolOffer offer) {
        return String.join(" ", offer.tools().stream().map(DeskTool::name).toList());
    }

    @Test
    void anAdvisorHasWhatItsBriefNamesAndTheToolsOfItsField() {
        assertEquals("view_read market_quote tools_open world_news", names(offer("politik", BRIEF, "Hallo")));
        assertEquals("view_read market_quote tools_open plan_write", names(offer("handel", BRIEF, "Hallo")));
        assertEquals("view_read market_quote tools_open python_run evidence_ask", names(offer("forschung", BRIEF, "Hallo")));
        // The part of the conversation that is not sent along is named in the brief, so it can be read at once.
        assertEquals("conversation_read view_read market_quote tools_open", names(offer("test", BRIEF + " Lies es mit conversation_read nach.", "Hallo")));
    }

    @Test
    void theUsersWordsOpenWhatTheyAreAboutTheClearestFirst() {
        assertEquals("view_read market_quote tools_open evidence_ask chart_draw", names(offer("test", BRIEF, "Wie oft war so ein Muster richtig?")));
        assertEquals("view_read market_quote tools_open", names(offer("test", BRIEF, "Was kostet Siemens?")));
        // Yes: to what the advisor offered with its last words.
        assertEquals("view_read market_quote tools_open chart_draw whiteboard_draw",
                names(offer("test", BRIEF, "Was siehst du?", "Der Kurs dreht. Soll ich dir eine Trendlinie zeichnen?", "Ja, mach das.")));
    }

    @Test
    void whatTheConversationWorkedWithStaysOpenUntilANewOneBegins() throws Exception {
        ToolOffer first = offer("test", BRIEF, "Gibt es Rücksetzer?");
        first.call("pullback_list", Map.of());
        first.call("chart_draw", Map.of());
        first.call("whiteboard_draw", Map.of());
        assertEquals("view_read market_quote tools_open whiteboard_draw chart_draw", names(offer("test", BRIEF, "Gibt es Rücksetzer?", "Zwei.", "Und bei Siemens?")));
        assertEquals("view_read market_quote tools_open", names(offer("andere", BRIEF, "Eins", "Zwei", "Drei")), "every conversation has its own");
        assertEquals("view_read market_quote tools_open", names(offer("test", BRIEF, "Hallo")));
    }

    @Test
    void withoutToolsThereIsNothingToOffer() {
        assertEquals(List.of(), new AdvisorTools(() -> null, tool -> true).offer(new AdvisorModel.Request("politik", BRIEF, List.of())).tools());
    }

    @Test
    void theToolsTheRealBriefSpeaksOfAreThereFromTheStart() {
        for (Advisor advisor : Advisor.staff()) {
            String names = names(offer(advisor.id(), AdvisorBrief.of(advisor, LocalDate.of(2026, 12, 30), true), "Hallo"));
            assertTrue(names.contains("view_read") && names.contains("market_quote"), names);
            assertEquals(advisor.id().equals(Advisor.RESEARCH), names.contains("python_run"), names);
        }
    }
}
