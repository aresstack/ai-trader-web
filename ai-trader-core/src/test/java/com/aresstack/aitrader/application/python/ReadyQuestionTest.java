package com.aresstack.aitrader.application.python;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReadyQuestionTest {
    /** What the scripts themselves bring out is tried in the Python room, see its ReadyQuestionsTest. */
    @ParameterizedTest @EnumSource(ReadyQuestion.class) void everyScriptSaysWhatItAnswers(ReadyQuestion question) {
        assertTrue(question.text().endsWith("?") && question.text().length() <= 80, question.text());
        assertTrue(question.explanation().endsWith(".") && question.explanation().length() >= 60 && question.explanation().length() <= 260, question.explanation());
        String script = question.script("DE0007164600", "SAP SE");
        String subject = question.about() == ReadyQuestion.About.LIST ? "liste" : "wert";
        assertTrue(script.startsWith("# " + question.text() + "\n# "), script);
        assertTrue(script.contains("\n" + subject + " = \"DE0007164600\"  # SAP SE\n"), script);
        assertFalse(script.contains("\r"));
        assertEquals(question, ReadyQuestion.find(question.id()).orElseThrow());
        assertEquals(question, ReadyQuestion.find(" " + question.text().toUpperCase() + " ").orElseThrow());
        assertEquals("SAP: " + question.text(), question.title(" SAP "));
    }

    @Test void theQuestionsAreTold() {
        assertEquals(ReadyQuestion.values().length, Arrays.stream(ReadyQuestion.values()).map(ReadyQuestion::text).distinct().count());
        assertTrue(ReadyQuestion.find("unknown").isEmpty());
        assertTrue(ReadyQuestion.find(null).isEmpty());
    }

    @Test void theSameNameIsNotRepeatedBesideItself() {
        assertTrue(ReadyQuestion.SETBACKS.script("Gold", "Gold").contains("\nwert = \"Gold\"\n"));
        assertTrue(ReadyQuestion.TOGETHER.script("Mein Depot", "Mein Depot").contains("\nliste = \"Mein Depot\"\n"));
        assertTrue(ReadyQuestion.SETBACKS.script("EUR/USD", null).contains("\nwert = \"EUR/USD\"\n"));
    }

    /** Whatever a list is called, it stays a text in one line of the script and never becomes a part of it. */
    @Test void aNameCannotBecomeCode() {
        for (String name : List.of("\"; import os #", "Zeile\nimport os", "back\\", "\u2028import os", "a\r\nb", "\t\"\"\"")) {
            String script = ReadyQuestion.TOGETHER.script(name, name);
            String line = script.lines().filter(one -> one.startsWith("liste = ")).findFirst().orElseThrow();
            assertTrue(Pattern.matches("liste = \"(?:[^\"\\\\]|\\\\.)*\"(?:  # .*)?", line), line);
            assertEquals(ReadyQuestion.TOGETHER.script("x", "x").lines().count(), script.lines().count(), "no line more than before");
        }
        assertEquals("\"Größe „A“ \\\"B\\\" \\\\\"", ReadyQuestion.literal("Größe „A“ \"B\" \\"));
    }
}
