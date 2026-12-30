package com.aresstack.aitrader.adapter.warehouse;

import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.ideas.TypicalProducts;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.HeldProduct;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ProductOutcome;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.RefusedIdea;
import com.aresstack.aitrader.domain.ideas.ScoreLine;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The idea book on disk: what goes in comes out again, and the same idea is never open twice. */
class H2IdeaStoreTest {
    private static final Instant WRITTEN = Instant.parse("2026-12-28T17:05:09.123456Z");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 28);
    private static final IdeaSecurity SHARE = new IdeaSecurity("XX0000000001", "demo-1", "DEMO", "Demo Werke AG", "USD", "us", "Maschinenbau");

    @TempDir Path folder;

    private static TradeIdea idea(String id, Instant at) {
        PriceLevels levels = PriceLevels.of(103, 98, 115);
        // Ideas from the time before warrants were reckoned have no such result.
        WarrantOutcome warrant = id.equals("a") ? new WarrantOutcome(200, 3.5, 44, -1.5, 41) : null;
        TrackRecord record = new TrackRecord(214, null, 120, 1.2, 0.4, 0.3, 10, 80, DAY.minusYears(3), DAY, "Regel", warrant);
        return new TradeIdea(id, SHARE, Horizon.WEEKS, at, DAY, new BigDecimal("103.0"), levels, "Der Kurs dreht.",
                List.of(new IdeaReason("pullback", ReasonOrigin.CHART, "Der Kurs dreht.", "Tageskurse", 30)),
                List.of(new IdeaReason("news", ReasonOrigin.NEWS, "Ein Großkunde ist weg.", "Demo-Nachrichten", 5)), "Schluss unter 98 $",
                List.of(new IdeaDate(DAY.plusDays(20), "Quartalszahlen", true)), record, List.of("pullback", "news"), TradeIdea.RULES,
                List.of(new ScoreLine("Chart: Rücksetzer", 30)), List.of("Umsatz 210 Mio. $ am Tag"),
                TypicalProducts.all(new TypicalProducts.Need(levels, "USD", DAY, DAY.plusDays(42), 0.35, 0.9, 0.04)));
    }

    @Test void everythingIsThereAgainAfterARestart() {
        IdeaEntry first = IdeaEntry.open(idea("a", WRITTEN));
        IdeaOutcome won = new IdeaOutcome(IdeaOutcome.State.TARGET, DAY.plusDays(9), new BigDecimal("115.25"), 11.9, 11.4, null, 6,
                List.of(new ProductOutcome(TraderProfile.Product.WARRANT, "", 1.61, 58.5)));
        IdeaBoard board = new IdeaBoard(WRITTEN, DAY, List.of(first), List.of(new PositionAdvice(new HeldPosition(SHARE, "Demo-Call", new BigDecimal("400"), -3.5,
                new BigDecimal("96.5"), null, DAY.minusDays(4), true, "Übungskonto", new HeldProduct(true, "der Call", DAY.plusDays(60), 60L, 0.8, 4.2, 1.5, null, false,
                "Läuft noch 60 Tage."), new BigDecimal("102.9")), PositionAdvice.Action.LET_RUN, "Der Trend trägt.", List.of(), List.of(), null, new BigDecimal("103"), DAY,
                List.of())), List.of(), List.of(new RefusedIdea(SHARE, "Pennystock", "Zu billig", List.of("pullback"))), 500, 12, List.of("Ein Hinweis"));
        try (H2IdeaStore store = H2IdeaStore.open(folder)) {
            assertTrue(store.entries().isEmpty());
            assertTrue(store.add(first));
            store.update(first.with(won).aside(Dislike.NOT_NOW, WRITTEN.plusSeconds(60)));
            assertTrue(store.add(IdeaEntry.open(idea("b", WRITTEN.plusSeconds(90)))));
            store.keep("board", board);
            store.keep("sources", new TradeIdeas.Choices(Map.of()));
        }
        try (H2IdeaStore store = H2IdeaStore.open(folder)) {
            assertEquals(List.of("b", "a"), store.entries().stream().map(entry -> entry.idea().id()).toList(), "newest first");
            assertEquals(first.with(won).aside(Dislike.NOT_NOW, WRITTEN.plusSeconds(60)), store.entries().get(1));
            assertEquals(idea("b", WRITTEN.plusSeconds(90)), store.entries().getFirst().idea());
            assertEquals(board, store.value("board", IdeaBoard.class).orElseThrow());
            assertTrue(store.value("nothing", IdeaBoard.class).isEmpty());
        }
    }

    @Test void aCopyMadeWhileTheBookIsOpenHoldsEverything() throws Exception {
        Path other = Files.createDirectories(folder.resolve("other"));
        try (H2IdeaStore store = H2IdeaStore.open(folder.resolve("it's open"))) {
            String empty = store.fingerprint();
            IdeaEntry first = IdeaEntry.open(idea("a", WRITTEN));
            store.add(first);
            String one = store.fingerprint();
            assertNotEquals(empty, one);
            assertEquals(one, store.fingerprint());
            store.copyTo(other.resolve(H2IdeaStore.FILE));
            store.update(first.aside(Dislike.NOT_NOW, WRITTEN.plusSeconds(60)));
            assertNotEquals(one, store.fingerprint());
            try (H2IdeaStore copy = H2IdeaStore.open(other)) {
                assertEquals(List.of(first.idea()), copy.entries().stream().map(IdeaEntry::idea).toList());
                assertNull(copy.entries().getFirst().dislike(), "put aside after the copy was made");
                assertEquals(one, copy.fingerprint());
            }
        }
    }

    @Test void whatIsWrittenAfterTheEndIsLeftOut() {
        H2IdeaStore store = H2IdeaStore.open(folder);
        IdeaEntry first = IdeaEntry.open(idea("a", WRITTEN));
        store.add(first);
        store.close();

        // A run that was still at it when the program ended.
        assertFalse(store.add(IdeaEntry.open(idea("b", WRITTEN))));
        store.update(first.aside(Dislike.NOT_NOW, WRITTEN));
        store.keep("board", "halb fertig");
        assertTrue(store.value("board", String.class).isEmpty());

        try (H2IdeaStore again = H2IdeaStore.open(folder)) {
            assertEquals(List.of("a"), again.entries().stream().map(entry -> entry.idea().id()).toList());
            assertNull(again.entries().getFirst().dislike());
            assertTrue(again.value("board", String.class).isEmpty());
        }
    }

    /** A window that closes calls off what still reads for it. */
    @Test void aReaderThatIsCalledOffLeavesTheBookUsable() {
        try (H2IdeaStore store = H2IdeaStore.open(folder)) {
            for (int i = 0; i < 400; i++) {
                TradeIdea one = idea("n" + i, WRITTEN.plusSeconds(i));
                IdeaEntry entry = IdeaEntry.open(one);
                store.add(entry);
                store.update(entry.with(new IdeaOutcome(IdeaOutcome.State.EXPIRED, DAY.plusDays(9), new BigDecimal("104"), 1, 0.5, null, 6, List.of())));
            }
        }
        try (H2IdeaStore store = H2IdeaStore.open(folder)) {
            Thread.currentThread().interrupt();
            try {
                assertEquals(400, store.entries().size());
            } finally {
                assertTrue(Thread.interrupted(), "whoever called the reader off is still heard");
            }
            assertTrue(store.add(IdeaEntry.open(idea("a", WRITTEN))));
        }
    }

    @Test void theSameIdeaIsOpenOnlyOnce() {
        try (H2IdeaStore store = H2IdeaStore.inMemory("twice")) {
            IdeaEntry first = IdeaEntry.open(idea("a", WRITTEN));
            assertTrue(store.add(first));
            assertFalse(store.add(IdeaEntry.open(idea("b", WRITTEN))), "still open");
            assertFalse(store.add(first), "an id is used once");
            assertEquals(1, store.entries().size());

            store.update(first.with(new IdeaOutcome(IdeaOutcome.State.EXPIRED, DAY, new BigDecimal("104"), 1, 0.5, 2.0, 30)));
            assertTrue(store.add(IdeaEntry.open(idea("b", WRITTEN))), "the first one has ended");
            assertEquals(2.0, store.entries().stream().filter(entry -> entry.idea().id().equals("a")).findFirst().orElseThrow().outcome().market());
        }
    }

    @Test void anIdeaIsNeverRewritten() {
        try (H2IdeaStore store = H2IdeaStore.inMemory("fixed")) {
            store.add(IdeaEntry.open(idea("a", WRITTEN)));
            store.update(IdeaEntry.open(idea("a", WRITTEN).by("jemand anderes")));
            assertEquals(TradeIdea.RULES, store.entries().get(0).idea().author());
        }
    }

    @Test void aValueCanBeReplacedAndRemoved() {
        try (H2IdeaStore store = H2IdeaStore.inMemory("values")) {
            store.keep("n", "eins");
            store.keep("n", "zwei");
            assertEquals("zwei", store.value("n", String.class).orElseThrow());
            store.keep("n", null);
            assertTrue(store.value("n", String.class).isEmpty());
        }
    }
}
