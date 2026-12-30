package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.ModelPrice;
import com.aresstack.aitrader.application.background.PlainModel;
import com.aresstack.aitrader.application.news.NewsInGerman.Kept;
import com.aresstack.aitrader.application.news.NewsInGerman.Texts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Foreign headlines appear in German where a window shows them, once paid for, and never with other numbers. */
class NewsInGermanTest {
    private static final Instant NOW = Instant.parse("2026-12-30T07:00:00Z");
    private static final String BEATS = "Demo Chip beats quarterly estimates", OIL = "Oil rises as tankers avoid the strait";

    /** Answers every line with the German text of the map, in the form that was asked for. */
    private static final class Model implements PlainModel {
        final List<Question> asked = Collections.synchronizedList(new ArrayList<>());
        volatile Function<String, String> german = line -> "Deutsch: " + line;
        volatile String obstacle = "";
        volatile boolean silent;

        @Override public Offer offer(boolean thorough) {
            return obstacle.isEmpty() ? new Offer("fast/one", new ModelPrice(1, 5), "") : Offer.none(obstacle);
        }

        @Override public Reply ask(Question question, BooleanSupplier cancelled) {
            asked.add(question);
            if (silent) throw new AdvisorModelException("Der Dienst antwortet nicht.");
            StringBuilder answer = new StringBuilder();
            for (String line : question.material().split("\n")) {
                int bar = line.indexOf('|');
                answer.append(bar < 0 ? german.apply(line) : line.substring(0, bar + 1) + german.apply(line.substring(bar + 1))).append('\n');
            }
            return new Reply(answer.toString(), 100, 100, 0.001);
        }
    }

    private static final class Memory implements NewsInGerman.Store {
        volatile boolean on = true;
        volatile Texts texts = Texts.none();

        @Override public boolean on() {
            return on;
        }

        @Override public void on(boolean wanted) {
            on = wanted;
        }

        @Override public Texts load() {
            return texts;
        }

        @Override public void save(Texts kept) {
            texts = kept;
        }
    }

    private static final class Purse implements BackgroundModel.Store {
        volatile BackgroundModel.State state = BackgroundModel.State.fresh();

        @Override public BackgroundModel.State load() {
            return state;
        }

        @Override public void save(BackgroundModel.State kept) {
            state = kept;
        }
    }

    private final Model model = new Model();
    private final Memory memory = new Memory();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final BackgroundModel background = new BackgroundModel(model, new Purse(), BackgroundModel.Shelf.none(), BackgroundModel.Teller.silent(), clock);
    private final Semaphore told = new Semaphore(0);
    private NewsInGerman news = open();

    private NewsInGerman open() {
        NewsInGerman opened = new NewsInGerman(() -> background, memory, clock);
        opened.onChange(told::release);
        return opened;
    }

    @AfterEach void close() {
        news.close();
        background.close();
    }

    private void waitForNews() throws InterruptedException {
        assertTrue(told.tryAcquire(10, TimeUnit.SECONDS), "nobody told that something new can be shown");
        told.drainPermits();
    }

    @Test
    void manyHeadlinesAreOneQuestionAndAreKeptForTheNextStart() throws Exception {
        assertEquals(Optional.empty(), news.headline(BEATS));
        news.wish(List.of(BEATS, "Demo Industrie hebt Prognose an"));
        news.wish(List.of(OIL));
        waitForNews();
        assertEquals(1, model.asked.size(), "one question for all that is on screen");
        assertEquals("1|" + BEATS + "\n2|" + OIL + "\n", model.asked.getFirst().material(), "German headlines are not asked about");
        assertEquals("Deutsch: " + BEATS, news.headline(BEATS).orElseThrow());
        assertEquals("Deutsch: " + OIL, news.shown(OIL));
        assertEquals("Demo Industrie hebt Prognose an", news.shown("Demo Industrie hebt Prognose an"));

        news.close();
        news = open();
        assertEquals("Deutsch: " + BEATS, news.headline("  Demo Chip  beats quarterly estimates ").orElseThrow());
        news.wish(List.of(BEATS, OIL));
        Thread.sleep(700);
        assertEquals(1, model.asked.size(), "nothing is paid for twice");
        assertEquals("0,1 US-Cent", news.spentToday().orElseThrow());
    }

    @Test
    void switchedOffTheOriginalStaysEverywhere() throws Exception {
        news.wish(List.of(BEATS));
        waitForNews();
        news.on(false);
        waitForNews();
        assertFalse(memory.on);
        assertEquals(Optional.empty(), news.headline(BEATS));
        assertEquals(BEATS, news.shown(BEATS));
        news.wish(List.of(OIL));
        Thread.sleep(700);
        assertEquals(1, model.asked.size());
        news.on(true);
        assertEquals("Deutsch: " + BEATS, news.shown(BEATS), "what was paid for is still there");
    }

    @Test
    void aTranslationWithOtherNumbersIsNotShown() throws Exception {
        String wrong = "Demo Chip profit rises 12% to $1.5 billion";
        model.german = line -> line.contains("profit") ? "Demo Chip: Gewinn steigt um 21 % auf 1,5 Milliarden Dollar" : "Der Ölpreis steigt";
        news.wish(List.of(wrong, OIL));
        waitForNews();
        assertEquals(wrong, news.shown(wrong));
        assertEquals("Der Ölpreis steigt", news.shown(OIL));
        news.wish(List.of(wrong));
        waitForNews();
        news.wish(List.of(wrong));
        Thread.sleep(700);
        assertEquals(2, model.asked.size(), "tried twice, then the original stays for good");
        assertEquals(wrong, news.shown(wrong));
    }

    @Test
    void numbersMayBeWrittenTheGermanWay() {
        assertTrue(NewsInGerman.faithful("Demo Chip profit rises 12% to $1.5 billion", "Demo Chip: Gewinn steigt um 12 % auf 1,5 Milliarden Dollar"));
        assertTrue(NewsInGerman.faithful("Demo Air cuts 10,000 jobs in FY26", "Demo Air streicht im Geschäftsjahr 2026 10.000 Stellen"));
        assertTrue(NewsInGerman.faithful("Demo Chip Q3 sales up 0.5%", "Demo Chip: Umsatz im dritten Quartal um 0.5 Prozent höher"));
        assertTrue(NewsInGerman.faithful("Index ends at 5,012.30 points", "Index schließt bei 5.012,30 Punkten"));
        assertTrue(NewsInGerman.faithful("Demo Chip worth $3 trillion", "Demo Chip 3 Billionen Dollar wert"));
        assertFalse(NewsInGerman.faithful("Demo Chip profit rises to $1.5 billion", "Gewinn von Demo Chip steigt auf 1,5 Billionen Dollar"));
        assertFalse(NewsInGerman.faithful("Demo Chip worth $3 trillion", "Demo Chip 3 Milliarden Dollar wert"));
        assertFalse(NewsInGerman.faithful("Demo Chip profit rises to $1.5 billion", "Gewinn von Demo Chip steigt auf 15 Milliarden Dollar"));
        assertFalse(NewsInGerman.faithful("Demo Chip profit rises", "Gewinn von Demo Chip steigt um 5 Prozent"));
        assertFalse(NewsInGerman.faithful("Demo Chip profit rises", "Hier ist die Übersetzung: " + "Gewinn steigt und steigt ".repeat(8)));
        assertFalse(NewsInGerman.faithful("Demo Chip profit rises", " "));
    }

    @Test
    void withoutAModelNobodyIsAskedAndTheReasonIsKnown() throws Exception {
        model.obstacle = "Es ist noch kein Sprachmodell eingerichtet.";
        news.wish(List.of(BEATS));
        waitForNews();
        assertEquals("Es ist noch kein Sprachmodell eingerichtet.", news.obstacle());
        assertEquals(BEATS, news.shown(BEATS));
        news.wish(List.of(OIL));
        Thread.sleep(700);
        assertEquals(0, model.asked.size());
        news.on(false);
        assertEquals("", news.obstacle(), "switched off, nothing is missing");
    }

    @Test
    void theDailyLimitStopsItAndAHigherOneLetsItGoOn() throws Exception {
        background.limit(new BackgroundModel.Limits(true, 0));
        news.wish(List.of(BEATS));
        waitForNews();
        assertEquals(0, model.asked.size());
        assertTrue(news.obstacle().contains("Tagesgrenze"), news.obstacle());
        background.limit(new BackgroundModel.Limits(true, 10));
        waitForNews();
        assertEquals("", news.obstacle());
        news.wish(List.of(BEATS));
        waitForNews();
        assertEquals("Deutsch: " + BEATS, news.shown(BEATS));
    }

    @Test
    void aFailedQuestionIsNotRepeatedAtOnce() throws Exception {
        model.silent = true;
        news.wish(List.of(BEATS));
        waitForNews();
        assertEquals("Der Dienst antwortet nicht.", news.obstacle());
        news.wish(List.of(BEATS, OIL));
        Thread.sleep(700);
        assertEquals(1, model.asked.size());
    }

    @Test
    void theOpenedTextIsSummedUpInGerman() throws Exception {
        String text = "The company said on Tuesday that sales rose 8 percent in the third quarter, helped by strong demand for its chips.";
        model.german = line -> line.isBlank() ? "" : line.startsWith("The company") ? "Der Umsatz stieg im dritten Quartal um 8 Prozent." : "";
        news.wishSummary(BEATS, text);
        waitForNews();
        assertEquals("Der Umsatz stieg im dritten Quartal um 8 Prozent.", news.summary(text).orElseThrow());
        news.wishSummary("Demo Industrie", "Das Unternehmen hat am Dienstag mitgeteilt, dass der Umsatz um 8 Prozent gestiegen ist.");
        Thread.sleep(700);
        assertEquals(1, model.asked.size(), "a German text needs no summary");
    }

    @Test
    void oldTranslationsAreForgotten() {
        Map<String, Kept> headlines = new HashMap<>();
        headlines.put(BEATS, new Kept("Alt", NOW.minusSeconds(61 * 86_400L)));
        headlines.put(OIL, new Kept("Neu", NOW.minusSeconds(86_400L)));
        memory.texts = new Texts(headlines, Map.of());
        news.close();
        news = open();
        assertEquals(BEATS, news.shown(BEATS));
        assertEquals("Neu", news.shown(OIL));
    }

    @Test
    void withoutTheFeatureEveryHeadlineStays() {
        NewsInGerman none = NewsInGerman.none();
        none.wish(List.of(BEATS));
        assertEquals(BEATS, none.shown(BEATS));
        none.close();
    }

    @Test
    void manyWindowsMayWishAtTheSameTime() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> windows = new ArrayList<>();
        for (int window = 0; window < 4; window++) {
            int own = window;
            windows.add(Thread.ofVirtual().start(() -> {
                try {
                    start.await();
                } catch (InterruptedException stopped) {
                    return;
                }
                for (int row = 0; row < 12; row++) news.wish(List.of("Demo company " + own + " reports results, part " + row));
            }));
        }
        start.countDown();
        for (Thread window : windows) window.join();
        for (int waited = 0; waited < 100 && news.headline("Demo company 0 reports results, part 0").isEmpty(); waited++) Thread.sleep(50);
        for (int waited = 0; waited < 100 && memory.texts.headlines().size() < 48; waited++) Thread.sleep(50);
        assertEquals(48, memory.texts.headlines().size());
        assertEquals(2, model.asked.size(), "48 headlines, at most 25 in a question");
    }
}
