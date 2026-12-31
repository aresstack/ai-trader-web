package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.context.ArticleReader.Article;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The texts behind the headlines, for a window as well as an advisor: fetched once, and never without a word on why there is none. */
class StoryTextsTest {
    private static final Instant TIME = Instant.parse("2026-12-28T07:00:00Z");
    /** What the broker and the publishers have; a missing entry is a refusal. */
    private final Map<String, String> articles = new HashMap<>(), publishers = new HashMap<>();
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private volatile boolean connected = true;
    private volatile Runnable meanwhile = () -> { };
    private String obstacle = "";
    private final StoryTexts texts = new StoryTexts(new ReadNewsArticle(id -> {
        asked.add(id);
        meanwhile.run();
        if (!articles.containsKey(id)) throw new IllegalStateException("Der Broker kennt den Artikel nicht mehr.");
        return articles.get(id);
    }), () -> connected, new StoryTexts.Pages() {
        @Override public String obstacle(String url) {
            return obstacle;
        }

        @Override public Article read(String url) {
            asked.add(url);
            if (!publishers.containsKey(url)) throw new IllegalStateException("Der Verlag lässt das nicht zu.");
            return new Article(url, "Seite", publishers.get(url), "Gekürzt.");
        }
    });

    /** A report of the broker, or with an address one of a publisher. */
    private static NewsReport report(String id, String url) {
        return new NewsReport(id, "Mustermotoren hebt Prognose an", "", "de", TIME, NewsTimePrecision.EXACT, TIME, NewsKind.NEWS,
                List.of(new NewsReport.Carrier(url.isEmpty() ? NewsMerger.COMDIRECT : "wire", id, "Agentur", url)), List.of(), List.of(), List.of());
    }

    private static NewsStory story(NewsReport... reports) {
        return new NewsStory(reports[0].id(), Arrays.asList(reports), reports[0], TIME, "", false, Set.of(), Set.of(), List.of(), Set.of(), Set.of(), 0, List.of());
    }

    @Test void aTextIsFetchedOnceAndStaysWithoutTheBroker() {
        articles.put("a", " Der Umsatz wächst. ");
        NewsStory story = story(report("a", ""));
        assertEquals(Optional.empty(), texts.known(story));
        assertTrue(texts.reachable(story));
        assertEquals("Der Umsatz wächst.", texts.read(story).text());
        connected = false;
        assertEquals("Der Umsatz wächst.", texts.read(story).text());
        assertEquals("a", texts.known(story).orElseThrow().report().id());
        assertEquals(List.of("a"), asked);
        assertFalse(texts.reachable(story(report("b", ""))));
    }

    @Test void whoAsksForATextThatIsOnItsWayWaitsForTheSameAnswer() throws Exception {
        articles.put("a", "Der Umsatz wächst.");
        NewsStory story = story(report("a", ""));
        CountDownLatch reading = new CountDownLatch(1), go = new CountDownLatch(1);
        meanwhile = () -> {
            reading.countDown();
            try {
                go.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };
        CompletableFuture<StoryTexts.Text> window = CompletableFuture.supplyAsync(() -> texts.read(story));
        assertTrue(reading.await(10, TimeUnit.SECONDS));
        CompletableFuture<StoryTexts.Text> advisor = CompletableFuture.supplyAsync(() -> texts.read(story));
        Thread.sleep(50);
        go.countDown();
        assertSame(window.get(10, TimeUnit.SECONDS), advisor.get(10, TimeUnit.SECONDS));
        assertEquals(List.of("a"), asked);
    }

    @Test void whatTheBrokerDoesNotGiveIsReadAtThePublisher() {
        publishers.put("https://demo.invalid/b", "Mustermotoren erwartet mehr.");
        StoryTexts.Text text = texts.read(story(report("a", ""), report("b", "https://demo.invalid/b")));
        assertEquals(new StoryTexts.Text("Mustermotoren erwartet mehr.", "Gekürzt.", report("b", "https://demo.invalid/b")), text);
        assertEquals(List.of("a", "https://demo.invalid/b"), asked);
    }

    @Test void aRefusalIsToldAndNotRemembered() {
        NewsStory story = story(report("a", ""));
        assertEquals(new StoryTexts.Text("", "Der Broker kennt den Artikel nicht mehr.", null), texts.read(story));
        articles.put("a", "Doch noch da.");
        assertEquals("Doch noch da.", texts.read(story).text(), "the next one asks again");
    }

    /** Whoever kept only the id of the broker's article, e.g. the reasons of a fall from last week. */
    @Test void anArticleIsReadByItsIdAlone() {
        articles.put("a", " Der Umsatz wächst. ");
        assertEquals(new StoryTexts.Text("Der Umsatz wächst.", "", null), texts.article("a"));
        assertEquals("Der Umsatz wächst.", texts.read(story(report("a", ""))).text(), "and the window has it as well");
        assertEquals(List.of("a"), asked);
        assertEquals("Der Broker kennt den Artikel nicht mehr.", texts.article("b").note());
        connected = false;
        assertEquals("Der Umsatz wächst.", texts.article("a").text());
        assertEquals(new StoryTexts.Text("", "Artikel von comdirect gibt es nach der Anmeldung.", null), texts.article("c"));
        assertEquals(List.of("a", "b"), asked);
    }

    @Test void whyThereIsNoTextIsSaidInWords() {
        NewsStory brokers = story(report("a", "")), publishers = story(report("b", "https://demo.invalid/b"));
        assertEquals("Die Quelle liefert nicht mehr.", texts.whyNot(List.of(brokers)));
        connected = false;
        obstacle = "Argos ist nicht eingerichtet";
        assertEquals("Artikel von comdirect gibt es nach der Anmeldung.", texts.whyNot(List.of(brokers)));
        assertEquals("Die Seiten der Herausgeber kann das Programm nicht lesen: Argos ist nicht eingerichtet.", texts.whyNot(List.of(publishers)));
        assertSame(StoryTexts.Text.NONE, texts.read(publishers));
        assertEquals(List.of(), asked, "nobody is asked who cannot answer");
    }
}
