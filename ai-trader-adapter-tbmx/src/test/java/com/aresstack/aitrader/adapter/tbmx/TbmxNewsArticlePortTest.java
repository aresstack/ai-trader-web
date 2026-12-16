package com.aresstack.aitrader.adapter.tbmx;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TbmxNewsArticlePortTest {
    @Test void preservesOpaqueIdAndBuildsArticleTopic() throws Exception {
        var port = new TbmxNewsArticlePort(null);
        var id = "provider:\"quoted\"";
        var topic = new ObjectMapper().readTree(port.topic(id));
        assertEquals("newsBody", topic.path("type").asText());
        assertEquals("-", topic.path("token").asText());
        assertEquals(id, topic.path("id").asText());
    }
}
