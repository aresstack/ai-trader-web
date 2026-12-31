package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Three hundred sentences worded the way language models do. A rule that catches one more mistake is worth nothing when it
 * throws away what is right, because then a paid report falls back to the program's own words.
 */
class ModelSentencesTest {
    private static final Pattern MARKS = Pattern.compile("\\[([^]]+)]$");

    @Test
    void theRightOnesStayAndTheWrongOnesFall() throws IOException {
        List<String> surprises = new ArrayList<>();
        DailyDraft draft = null;
        SentenceCheck check = null;
        String before = "";
        int sentences = 0;
        for (String line : lines()) {
            if (line.startsWith("[")) {
                DailyInputs in = inputs(DailyKind.valueOf(line.substring(1, line.length() - 1)));
                draft = DailyFixtures.draft(in, DailyFixtures.draft(DailyFixtures.morning()).points(), List.of());
                List<String> strangers = new ArrayList<>(DatePart.FIGURES);
                strangers.addAll(List.of("Dow Jones", "MDAX", "Demo Fremdling"));
                check = new SentenceCheck(draft.shareable(), strangers, in.today(), DailyFixtures.PLACES::countries);
            }
            if (line.startsWith("#")) before = "";
            if (!line.startsWith("+ ") && !line.startsWith("- ")) continue;
            boolean right = line.startsWith("+");
            String sentence = marked(line.substring(2), draft);
            List<String> dropped = check.part((before + " " + sentence).strip()).dropped();
            if (right != dropped.isEmpty()) surprises.add(draft.kind() + (right ? " lost: " + dropped.getLast() : " kept: " + sentence));
            else if (right) before = sentence;
            sentences++;
        }
        assertEquals(List.of(), surprises);
        assertTrue(sentences > 300, "sentences read: " + sentences);
    }

    private static List<String> lines() throws IOException {
        try (InputStream in = ModelSentencesTest.class.getResourceAsStream("model-sentences.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
    }

    private static DailyInputs inputs(DailyKind kind) {
        return switch (kind) {
            case MORNING -> DailyFixtures.morning();
            case BEFORE_NEW_YORK -> DailyFixtures.beforeNewYork();
            case EVENING -> DailyFixtures.evening();
            case WEEK -> DailyFixtures.week();
        };
    }

    /** Puts the numbers of the statements in the place of their first words. */
    private static String marked(String sentence, DailyDraft draft) {
        Matcher marks = MARKS.matcher(sentence);
        assertTrue(marks.find(), sentence);
        return marks.replaceFirst("[" + Arrays.stream(marks.group(1).split("; ")).map(words -> id(words, draft)).collect(Collectors.joining(", ")) + "]");
    }

    private static String id(String words, DailyDraft draft) {
        List<DailyFact> found = draft.shareable().stream().filter(fact -> DailyText.plain(fact.statement()).startsWith(words)).toList();
        assertEquals(1, found.size(), () -> draft.kind() + ": statements that begin with „" + words + "“");
        return found.getFirst().id();
    }
}
