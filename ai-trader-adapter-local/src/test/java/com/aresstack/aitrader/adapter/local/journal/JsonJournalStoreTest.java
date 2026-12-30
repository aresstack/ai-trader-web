package com.aresstack.aitrader.adapter.local.journal;

import com.aresstack.aitrader.application.journal.JournalBook;
import com.aresstack.aitrader.application.journal.JournalStore;
import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalNote;
import com.aresstack.aitrader.domain.journal.JournalProduct;
import com.aresstack.aitrader.domain.journal.JournalReason;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonJournalStoreTest {
    @TempDir Path folder;

    @Test void whatIsWrittenIsReadAgain() throws Exception {
        Path file = folder.resolve("journal.json");
        JournalExecution bought = new JournalExecution("o1#1", "u1", new InstrumentRef("i1", "DEMO01", "", "Demo Industrie AG"), JournalProduct.SHARE,
                JournalExecution.Kind.BUY, Instant.parse("2026-01-05T09:00:00Z"), true, new BigDecimal("10"), new BigDecimal("12.34"), "EUR",
                new BigDecimal("123.4"), null, "Idee: Rücksetzer", new BigDecimal("11.5"), null);
        JournalStore.Content content = new JournalStore.Content(List.of(new JournalStore.Kept(new JournalBook("u1", "Übungskonto", true, false), List.of(bought))),
                Map.of("u1/DEMO01/2026-01-05", new JournalNote("gefallen", "", JournalReason.PULLBACK, new BigDecimal("11.5"), null)));
        new JsonJournalStore(file).save(content);
        assertEquals(content, new JsonJournalStore(file).load());

        Files.writeString(file, Files.readString(file).replace("\"PULLBACK\"", "\"LATER\""));
        assertEquals(1, new JsonJournalStore(file).load().books().size(), "one unreadable note does not take the trades with it");
        assertEquals(JournalStore.Content.EMPTY, new JsonJournalStore(folder.resolve("none.json")).load());
    }
}
