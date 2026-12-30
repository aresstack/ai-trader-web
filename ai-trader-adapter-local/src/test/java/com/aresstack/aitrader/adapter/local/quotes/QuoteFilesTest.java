package com.aresstack.aitrader.adapter.local.quotes;

import com.aresstack.aitrader.application.exchanges.OrderAmount;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.exchanges.SpreadMemory.Day;
import com.aresstack.aitrader.application.exchanges.SpreadMemory.Kept;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class QuoteFilesTest {
    @TempDir Path folder;

    @Test void theChoicesAreThereAgainAfterARestart() {
        Path file = folder.resolve("choices.json");
        QuoteChoices choices = new QuoteChoices(new JsonQuoteChoices(file), Runnable::run);
        assertEquals(QuoteChoices.Values.FIRST, choices.current());
        List<QuoteChoices.Values> told = new ArrayList<>();
        choices.onChange(told::add);
        choices.change(values -> values.withSide(Side.SELL).withAmount(OrderAmount.pieces(new BigDecimal("250"))));
        choices.change(values -> values.withCurrentOnly(true).withDepthTimes(true));
        choices.change(values -> values);
        assertEquals(2, told.size(), "nothing changed the third time");

        QuoteChoices.Values again = new QuoteChoices(new JsonQuoteChoices(file), Runnable::run).current();
        assertEquals(Side.SELL, again.side());
        assertEquals(Optional.of(OrderAmount.pieces(new BigDecimal("250"))), again.amount());
        assertTrue(again.currentOnly() && again.depthTimes());
        assertFalse(again.depthOrders());
    }

    @Test void aDamagedAmountDoesNotTakeTheOtherChoicesAlong() throws IOException {
        Path file = folder.resolve("choices.json");
        Files.writeString(file, "{\"schema\":1,\"data\":{\"side\":\"SELL\",\"amount\":\"viel\",\"unit\":\"PIECES\",\"currentOnly\":true}}");
        QuoteChoices.Values read = new JsonQuoteChoices(file).load().orElseThrow();
        assertEquals(Side.SELL, read.side());
        assertTrue(read.amount().isEmpty());
        assertTrue(read.currentOnly());
    }

    @Test void usualSpreadsAreKeptByListingAndDay() {
        JsonSpreadMemory file = new JsonSpreadMemory(folder.resolve("spreads.json"));
        assertEquals(List.of(), file.load());
        List<Kept> kept = List.of(new Kept("DEMO-A", List.of(new Day(LocalDate.of(2026, 1, 13), 4.5, 6), new Day(LocalDate.of(2026, 1, 14), 1.25, 2)), List.of()),
                new Kept("DEMO-B", List.of(), List.of(new Day(LocalDate.of(2026, 1, 14), 9, 3))));
        file.save(kept);
        assertEquals(kept, new JsonSpreadMemory(folder.resolve("spreads.json")).load());
    }
}
