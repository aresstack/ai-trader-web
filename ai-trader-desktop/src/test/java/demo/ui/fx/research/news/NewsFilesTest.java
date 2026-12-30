package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.ExternalNewsStore;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.news.story.NewsLook;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the news keep on disk: the reports of the last months, the last look at them, and how the user reads them. */
class NewsFilesTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 30);
    private static final Instant TIME = Instant.parse("2026-12-30T07:30:00Z");

    @TempDir Path folder;

    private static NewsReport report(String id, String title, List<String> categories) {
        return new NewsReport(id, title, "Ein erfundener Anriss.", "de", TIME, NewsTimePrecision.EXACT, TIME.plusSeconds(60), NewsKind.NEWS,
                List.of(new NewsReport.Carrier(NewsMerger.COMDIRECT, id, "Agentur", ""), new NewsReport.Carrier("wire", "7", "Beispielblatt", "https://demo.invalid/7")),
                List.of("DE000DEMO015"), List.of(NewsLink.company("DE000DEMO015", true)), List.of("DE"), categories);
    }

    @Test void aReportComesBackAsItWas() {
        NewsArchiveFiles archive = new NewsArchiveFiles(folder.resolve("archive"));
        NewsReport full = report("n1", "Mustermotoren hebt Prognose an", List.of("Adhoc", "Top News"));
        NewsReport plain = new NewsReport("n2", "Synthetische Marktmeldung", "", "", TIME, NewsTimePrecision.OBSERVED, TIME, NewsKind.BLOG, List.of(), List.of(), List.of(), List.of());
        archive.add(DAY, List.of(full, plain));
        assertEquals(List.of(full, plain), new NewsArchiveFiles(folder.resolve("archive")).read(DAY));
        assertEquals(List.of(), archive.read(DAY.minusDays(1)));
    }

    @Test void theLaterLineHoldsAndADamagedOneCostsOnlyItself() throws Exception {
        NewsArchiveFiles archive = new NewsArchiveFiles(folder);
        archive.add(DAY, List.of(report("n1", "Mustermotoren hebt Prognose an", List.of())));
        Files.writeString(folder.resolve(DAY + ".jsonl"), "{\"id\":\"n2\",\"title\":\"Abgeschn\n", StandardOpenOption.APPEND);
        // The category was only learned later.
        NewsReport later = report("n1", "Mustermotoren hebt Prognose an", List.of("Top News"));
        archive.add(DAY, List.of(later));
        assertEquals(List.of(later), archive.read(DAY));
    }

    @Test void whatIsTooOldIsForgottenAndForeignFilesStay() throws Exception {
        NewsArchiveFiles archive = new NewsArchiveFiles(folder);
        archive.forgetBefore(DAY);
        for (LocalDate day : List.of(DAY.minusDays(90), DAY.minusDays(1), DAY)) archive.add(day, List.of(report("n" + day, "Synthetische Meldung", List.of())));
        Files.writeString(folder.resolve("notiz.jsonl"), "von Hand");
        archive.forgetBefore(DAY.minusDays(30));
        assertTrue(archive.read(DAY.minusDays(90)).isEmpty());
        assertEquals(1, archive.read(DAY.minusDays(1)).size());
        assertTrue(Files.exists(folder.resolve("notiz.jsonl")));
    }

    @Test void aListingOfASourceKeepsTheSentenceBelowTheHeadline() {
        ExternalNewsItem with = new ExternalNewsItem("wire", NewsKind.NEWS, "Mustermotoren hebt Prognose an", "Beispielblatt", "de", "https://demo.invalid/7", TIME, null, TIME,
                List.of(NewsLink.market()), "Ein erfundener Anriss.");
        ExternalNewsItem without = new ExternalNewsItem("wire", NewsKind.NEWS, "Synthetische Marktmeldung", "Beispielblatt", "de", "https://demo.invalid/8", TIME, null, TIME, List.of());
        ExternalNewsStore.Listing listing = new ExternalNewsStore.Listing(TIME, List.of(with, without));
        new JsonIntelStore(folder).news().write("market", listing);
        assertEquals(Optional.of(listing), new JsonIntelStore(folder).news().read("market"));
        assertEquals("Ein erfundener Anriss.", new JsonIntelStore(folder).news().read("market").orElseThrow().items().getFirst().summary());
    }

    @Test void theLastLookIsKnownAfterARestart() throws Exception {
        Path file = folder.resolve("look.json");
        assertEquals(Optional.empty(), new NewsLookFile(file).load());
        NewsLookFile store = new NewsLookFile(file);
        store.save(new NewsLook.State(null, TIME.minusSeconds(7200), Set.of()));
        NewsLook.State state = new NewsLook.State(TIME.minusSeconds(7200), TIME, Set.of("n1", "n2"));
        store.save(state);
        until(() -> new NewsLookFile(file).load().filter(state::equals).isPresent());
        // Whether there is a copy of the first state depends on whether it was written before the second one came.
        for (String name : List.of("look.json", "look.json.bak")) Files.writeString(folder.resolve(name), "kaputt");
        assertEquals(Optional.empty(), new NewsLookFile(file).load());
    }

    @Test void theWayTheUserReadsIsKnownAfterARestart() throws Exception {
        Path file = folder.resolve("window.json");
        NewsWindowMemory memory = new NewsWindowMemory(file);
        assertEquals(NewsWindowMemory.State.FIRST, memory.state());
        int[] told = new int[1];
        memory.onChange(() -> told[0]++);
        memory.change(state -> state.right(0.35).textSize(16));
        memory.change(state -> state.closed(true));
        memory.change(state -> state);
        assertEquals(2, told[0], "nothing is told when nothing changed");
        until(() -> new NewsWindowMemory(file).state().equals(memory.state()));
        // Another place for the article opens it as well: whoever chooses one wants to read.
        memory.change(state -> state.reading(NewsWindowMemory.Reading.BELOW));
        assertFalse(memory.state().closed());
        until(() -> new NewsWindowMemory(file).state().equals(memory.state()));
        // A width that leaves no room for the list is not taken over.
        assertEquals(0.5, memory.state().right(0.99).right());
        assertEquals(13, memory.state().textSize(200).textSize());
    }

    private static void until(java.util.function.BooleanSupplier done) throws InterruptedException {
        for (int k = 0; k < 200 && !done.getAsBoolean(); k++) Thread.sleep(20);
        assertTrue(done.getAsBoolean(), "not written");
    }
}
