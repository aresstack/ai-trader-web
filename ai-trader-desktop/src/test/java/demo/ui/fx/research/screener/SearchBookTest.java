package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.ReadySearches;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The user's own searches are kept with their conditions, names and bells. */
class SearchBookTest {
    private static StockSearch search(String name, String... conditions) {
        return new StockSearch(SearchBook.newId(), name, "", ConditionText.readAll(String.join("\n", conditions)), ConditionText.operand("change"), false);
    }

    @Test void ownSearchesSurviveARestart(@TempDir Path folder) {
        Path file = folder.resolve("searches.json");
        SearchBook book = new SearchBook(file);
        assertEquals(ReadySearches.all(), book.all());
        StockSearch kept = book.save(search("Tief gefallen", "rsi(14) <= 30", "price > sma(200)"), "sp500");
        assertTrue(book.isOwn(kept.id()));
        assertFalse(book.isOwn(ReadySearches.FALLEN.id()));
        book.ring(ReadySearches.PULLBACK.id(), "dax", true);
        assertEquals(Set.of("sp500", "dax"), book.watched());

        SearchBook again = new SearchBook(file);
        assertEquals(List.of(kept), again.own(), "conditions, order and name as they were");
        assertEquals(new SearchBook.Bell("sp500", true), again.bell(kept.id()).orElseThrow());
        assertEquals(new SearchBook.Bell("dax", true), again.bell(ReadySearches.PULLBACK.id()).orElseThrow());
        assertTrue(again.bell(ReadySearches.FALLEN.id()).isEmpty());
        assertEquals(kept, again.named("tief GEFALLEN").orElseThrow());

        again.ring(kept.id(), "sp500", false);
        again.save(kept.asking(ConditionText.readAll("rsi(14) <= 20")), "dax");
        assertEquals(new SearchBook.Bell("sp500", false), again.bell(kept.id()).orElseThrow(), "changing a search leaves its bell alone");
        again.delete(kept.id());
        assertTrue(new SearchBook(file).own().isEmpty());
        assertEquals(Set.of("dax"), new SearchBook(file).watched());
    }

    @Test void noTwoSearchesHaveTheSameName() {
        SearchBook book = new SearchBook(null);
        assertEquals("Stark gefallen 2", book.save(search(ReadySearches.FALLEN.name(), "change <= -4"), null).name());
        StockSearch first = book.save(search("Meine", "change <= -4"), null);
        StockSearch second = book.save(search("meine", "change <= -5"), null);
        assertEquals("meine 2", second.name());
        book.rename(second.id(), "Meine");
        assertEquals("Meine 2", book.find(second.id()).orElseThrow().name());
        book.rename(first.id(), "Andere");
        book.rename(second.id(), "Meine");
        assertEquals("Meine", book.find(second.id()).orElseThrow().name(), "the name is free again");
        book.rename(first.id(), " ");
        assertEquals("Andere", book.find(first.id()).orElseThrow().name(), "no search without a name");
        assertThrows(IllegalArgumentException.class, () -> book.save(search("Leer"), null));
        assertThrows(IllegalArgumentException.class, () -> book.save(ReadySearches.FALLEN, null));
    }

    @Test void aHitIsToldOncePerDay() {
        SearchBook book = new SearchBook(null);
        LocalDate monday = LocalDate.of(2031, 3, 10);
        assertEquals(Set.of("A", "B"), book.tell("x", monday, Set.of("A", "B")));
        assertEquals(Set.of(), book.tell("x", monday, Set.of("A")));
        assertEquals(Set.of("C"), book.tell("x", monday, Set.of("B", "C")));
        assertEquals(Set.of(), book.tell("x", monday, Set.of("A", "B", "C")), "those that left and came back are no news");
        assertEquals(Set.of("A"), book.tell("x", monday.plusDays(1), Set.of("A")));
    }

    @Test void aConditionFromALaterVersionDoesNotTakeTheOtherSearchesWithIt(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("searches.json");
        SearchBook book = new SearchBook(file);
        book.save(search("Eins", "rsi(14) <= 30"), null);
        book.save(search("Zwei", "change_week <= -4"), null);
        Files.writeString(file, Files.readString(file).replace("rsi(14)", "mondphase(14)"));
        assertEquals(List.of("Zwei"), new SearchBook(file).own().stream().map(StockSearch::name).toList());
    }
}
