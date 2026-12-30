package com.aresstack.aitrader.adapter.local.product;

import com.aresstack.aitrader.application.product.ProductMemory;
import com.aresstack.aitrader.application.product.ProductReminders;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class JsonProductMemoryStoreTest {
    @TempDir Path folder;

    private JsonProductMemoryStore store() {
        return new JsonProductMemoryStore(folder.resolve("product/settings.json"));
    }

    @Test void whatWasSetComesBack() {
        assertEquals(Optional.empty(), store().load());
        ProductMemory.State state = new ProductMemory.State(Map.of("DEMO01", true, "DEMO04", false), new ProductReminders(10, 2.5, 0, 1, false),
                Map.of("expiry:DEMO01:2027-03-19:10", LocalDate.of(2027, 3, 9)));
        store().save(state);
        assertEquals(Optional.of(state), store().load());
    }

    @Test void aFileFromAnotherVersionCostsNothingItDoesNotSay() throws Exception {
        store().save(new ProductMemory.State(Map.of("DEMO01", true), new ProductReminders(0, 0, 0, 0, false), null));
        Path file = folder.resolve("product/settings.json");
        Files.writeString(file, Files.readString(file).replace("\"marks\"", "\"later\"").replace("\"reminders\"", "\"before\"").replace("\"told\"", "\"said\""));
        assertEquals(new ProductMemory.State(Map.of(), ProductReminders.USUAL, Map.of()), store().load().orElseThrow());
    }
}
