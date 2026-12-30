package com.aresstack.aitrader.application.tools;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolOfferTest {
    private final List<String> used = new ArrayList<>();
    private final DeskToolbox toolbox = new DeskToolbox();

    ToolOfferTest() {
        toolbox.register(new DeskTool("view_read", "What a window shows.", List.of(new DeskTool.Parameter("panel", "The window.", DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text("view_read " + arguments)));
        for (String name : List.of("chart_draw", "chart_read", "world_news", "alarm_list")) {
            toolbox.register(DeskTool.of(name, "What " + name + " does.", arguments -> DeskToolResult.text(name + " " + arguments)));
        }
        toolbox.topic(ToolTopic.of("chart", "draw into a chart", "Im Chart erklärst du am Bild.", "trendlinie"));
        toolbox.topic(ToolTopic.of("world", "the news of the world", "Frag dort zuerst.", "weltlage"));
    }

    private ToolOffer offer(List<String> open) {
        return new ToolOffer(toolbox.tools(), toolbox.topics(), List.of("view"), open, used::add);
    }

    private static List<String> names(ToolOffer offer) {
        return offer.tools().stream().map(DeskTool::name).toList();
    }

    private static String call(ToolOffer offer, String tool, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) offer.call(tool, arguments)).text();
    }

    @Test
    void whatIsNotOpenIsOnlyNamedAndComesWithItsGuideWhenAsked() throws Exception {
        ToolOffer offer = offer(List.of());
        assertEquals(List.of("view_read", "tools_open"), names(offer));
        String list = offer.tools().get(1).description();
        assertTrue(list.contains("\nchart: draw into a chart\nworld: the news of the world\nalarm: What alarm_list does."), list);
        assertFalse(list.contains("view:"), list);
        assertFalse(offer.guide().contains("Im Chart"), offer.guide());

        String opened = call(offer, "tools_open", Map.of("topics", "chart, alarm"));

        assertEquals("Das Thema chart ist offen, mit chart_draw, chart_read.\nIm Chart erklärst du am Bild.\n\nDas Thema alarm ist offen, mit alarm_list.", opened);
        assertEquals(List.of("view_read", "tools_open", "chart_draw", "chart_read", "alarm_list"), names(offer));
        // The list of the topics stays word for word, so a service recognises the beginning of the next request.
        assertEquals(list, offer.tools().get(1).description());
        assertTrue(offer.guide().endsWith("Im Chart erklärst du am Bild."), offer.guide());
        assertEquals(List.of(), used, "opening is not using");
    }

    @Test
    void aTopicIsUnderstoodByItsToolsAndItsWordsToo() throws Exception {
        assertTrue(call(offer(List.of()), "tools_open", Map.of("topics", "chart_draw")).startsWith("Das Thema chart ist offen"));
        assertTrue(call(offer(List.of()), "tools_open", Map.of("topics", "[\"Weltlage\"]")).startsWith("Das Thema world ist offen"));
        assertTrue(call(offer(List.of()), "tools_open", Map.of("topic", "world")).startsWith("Das Thema world ist offen"));
        assertEquals("Kein Thema heißt Wetter. Es gibt: view, chart, world, alarm.", call(offer(List.of()), "tools_open", Map.of("topics", "Wetter")));
    }

    @Test
    void aWordCountsInsideOthersUnlessItIsShortOrHasToStandAlone() {
        ToolTopic topic = ToolTopic.of("product", "", "", "muster", "rsi", "=Schein", "wie oft").and(ToolTopic.of("product", "", "", "=Scheine"));
        assertEquals(1, topic.meant("Ist das ein Umkehrmuster?"));
        assertEquals(1, topic.meant("Welcher Schein ist besser?"));
        assertEquals(1, topic.meant("Habe ich Scheine?"));
        assertEquals(1, topic.meant("RSI?"));
        assertEquals(0, topic.meant("Wahrscheinlich steht das kursiv da, so scheint es."));
        assertEquals(1, topic.meant("Wie oft, ungefähr?"));
    }

    @Test
    void aStarIsAnyWordAndSmallWordsInBetweenChangeNothing() {
        ToolTopic topic = ToolTopic.of("school", "", "", "wie * ich", "was ist ein", "halt mich").and(ToolTopic.of("school", "", ""));
        assertEquals(1, topic.meant("Wie gebe ich eine Order auf?"));
        assertEquals(0, topic.meant("Irgendwie habe ich das anders in Erinnerung."));
        assertEquals(0, topic.meant("Wie weit habe ich noch?"), "one word, not two");
        assertEquals(1, topic.meant("Was ist denn eigentlich ein Put?"));
        assertEquals(0, topic.meant("Was ist kein Put?"));
        assertEquals(1, topic.meant("Wie kann denn ich das?"));
        assertEquals(1, topic.meant("Bitte halt mich fest."));
    }

    @Test
    void aToolOfAClosedTopicWorksAllTheSameAndOpensIt() throws Exception {
        ToolOffer offer = offer(List.of("world"));
        assertEquals(List.of("view_read", "tools_open", "world_news"), names(offer));
        assertEquals("chart_draw {}", call(offer, "chart_draw", Map.of()));
        assertEquals("view_read {}", call(offer, "view_read", Map.of()));
        assertEquals(List.of("view_read", "tools_open", "world_news", "chart_draw", "chart_read"), names(offer));
        assertEquals(List.of("chart"), used, "what is always there is not worth remembering");
    }

    @Test
    void whoLooksAtAWindowGetsTheToolsThatWorkInIt() throws Exception {
        ToolOffer offer = offer(List.of());
        assertEquals("view_read {panel=chart-3}\n\nDas Thema chart ist offen, mit chart_draw, chart_read.\nIm Chart erklärst du am Bild.",
                call(offer, "view_read", Map.of("panel", "chart-3")));
        assertEquals("view_read {panel=chart-3}", call(offer, "view_read", Map.of("panel", "chart-3")), "said once");
        assertEquals("view_read {panel=news}", call(offer, "view_read", Map.of("panel", "news")));
        assertEquals("view_read {panel=view}", call(offer, "view_read", Map.of("panel", "view")));
        assertEquals(List.of("view_read", "tools_open", "chart_draw", "chart_read"), names(offer));
    }

    @Test
    void aToolThatIsNotThereIsAnsweredWithTheOnesNearby() {
        assertEquals("Das Werkzeug chart_zoom gibt es nicht. Meinst du eines davon: chart_draw, chart_read?",
                assertThrows(IllegalArgumentException.class, () -> offer(List.of()).call("chart_zoom", Map.of())).getMessage());
        assertEquals("Das Werkzeug google gibt es nicht. tools_open öffnet weitere nach Themen.",
                assertThrows(IllegalArgumentException.class, () -> offer(List.of()).call("google", Map.of())).getMessage());
    }

    @Test
    void aFewToolsAreThereAllAtOnceWithoutAWordAboutTopics() throws Exception {
        ToolOffer offer = ToolOffer.everything(toolbox.tools());
        assertEquals(toolbox.tools(), offer.tools());
        assertEquals("", offer.guide());
        assertEquals("world_news {}", call(offer, "world_news", Map.of()));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> offer.call("tools_open", Map.of("topics", "chart"))).getMessage().contains("Es gibt: view_read"));
        assertEquals(List.of(), ToolOffer.everything(List.of()).tools());
    }
}
