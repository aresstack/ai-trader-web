package demo.ui.fx;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * There is one stock of news in the program, and only the news desk fills it. This test reads the compiled classes of all
 * modules and turns red when any other class begins to ask a source of news itself. Then the class in question gets its
 * news the way all others do: {@code SecurityNews} for those about a security, {@code NewsDesk} for whoever shows a list,
 * {@code StoryTexts} for the text of an article. {@code docs/architecture/nachrichten-bestand.md} says more.
 */
class NewsPathsTest {
    private static final String APPLICATION = "com.aresstack.aitrader.application.";
    private static final String DESK = "NewsDesk";
    /** Stands between a source and whoever asks it, to know whether it answers. */
    private static final String WATCHED = "Watched";

    private static CompiledProgram program;

    @BeforeAll static void read() throws Exception {
        program = CompiledProgram.read();
        assertTrue(program.size() > 2_000, "only " + program.size() + " classes were read");
    }

    /** Who calls one of these methods on this type or anything that is one, besides itself and those that only pass the question on. */
    private static Set<String> asking(String type, String... methods) {
        Set<String> asking = new TreeSet<>(program.callers(program.kindsOf(type), methods));
        asking.removeIf(name -> name.startsWith(WATCHED + "$"));
        asking.remove(type.substring(type.lastIndexOf('.') + 1));
        return asking;
    }

    @Test void onlyTheNewsDeskReadsTheHeadlinesOfTheBroker() {
        assertEquals(Set.of(DESK), asking(APPLICATION + "LiveNews", "fresh", "about"));
        // The invented public pages show what the invented broker reports.
        assertEquals(Set.of("LiveNews", "DemoPublicNews"), asking(APPLICATION + "port.NewsPort", "loadNews", "about"));
        assertEquals(Set.of(DESK), asking(APPLICATION + "news.PublicNews", "about", "next"));
    }

    @Test void onlyTheNewsDeskReadsThePublishers() {
        assertEquals(Set.of(DESK), asking(APPLICATION + "news.CombinedNews", "combine", "combineAgain", "about"));
        // Where the sources are put together each of them can be checked and switched off; the filings of a company are a look-up of their own.
        assertEquals(Set.of("CombinedNews", "MarketIntel", "MarketIntel$1", "MarketContext"),
                asking(APPLICATION + "news.ExternalNewsPort", "marketNews", "companyNews"));
        assertEquals(Set.of("MarketIntel"), asking(APPLICATION + "news.CombinedNews", "shared", "<init>"));
    }

    @Test void articlesAreReadInOnePlace() {
        assertEquals(Set.of("StoryTexts"), asking(APPLICATION + "ReadNewsArticle", "load"));
        assertEquals(Set.of("ReadNewsArticle"), asking(APPLICATION + "port.NewsArticlePort", "loadBody"));
        assertEquals(Set.of("PublisherPages"), asking(APPLICATION + "context.MarketContext", "article"));
    }
}
