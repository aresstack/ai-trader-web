package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The conversations with the advisors are on the disk after every message and come back with the next start. */
class ConversationFilesTest {
    @TempDir Path home;

    @Test
    void aConversationIsThereAgainAfterARestartAlsoBehindALineCutOffByACrash() throws Exception {
        Path folder = home.resolve("assistant").resolve("conversations");
        Clock clock = Clock.fixed(Instant.parse("2026-12-28T21:15:00Z"), ZoneOffset.UTC);
        AdvisorDesk before = new AdvisorDesk(Advisor.staff(), clock);
        before.keepIn(new ConversationFiles(folder));
        before.ask(Advisor.POLITICS, "Was bedeutet der Zoll?\nUnd für wen: „Autobauer“?");
        before.say(Advisor.POLITICS, "Er drückt auf die Margen.\n---\n| a | b |");
        before.ask(Advisor.TRADE, "Und der Markt?");
        assertTrue(Files.exists(folder.resolve("politik.jsonl")) && Files.exists(folder.resolve("handel.jsonl")));

        // The program died while it wrote a line.
        Files.writeString(folder.resolve("politik.jsonl"), "\n{\"number\":9,\"time\":\"2026-12-2", StandardCharsets.UTF_8,
                StandardOpenOption.APPEND);

        AdvisorDesk after = new AdvisorDesk(Advisor.staff(), clock);
        after.keepIn(new ConversationFiles(folder));
        List<AdvisorMessage> politics = after.conversation(Advisor.POLITICS);
        assertEquals(before.conversation(Advisor.POLITICS), politics);
        assertEquals(1, after.conversation(Advisor.TRADE).size());
        assertEquals(4, after.say(Advisor.POLITICS, "Noch etwas.").number());

        AdvisorDesk again = new AdvisorDesk(Advisor.staff(), clock);
        again.keepIn(new ConversationFiles(folder));
        assertEquals("Noch etwas.", again.conversation(Advisor.POLITICS).get(2).text(), "the cut line swallowed nothing");
    }
}
