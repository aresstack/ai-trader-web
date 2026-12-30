package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.ExternalNewsStore;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.news.story.StoryWeight.Stake;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.NewsPeriod;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The one place all news come together: what stays, what is new, what a filter finds. Everything is invented. */
class NewsDeskTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final String MOTOREN = "DEMOMUSTER01";

    /** A clock the test moves on. */
    private static final class Hands extends Clock {
        private volatile Instant now = Instant.parse("2026-12-28T07:00:00Z");

        @Override public ZoneId getZone() {
            return BERLIN;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }

    private static final class Shelf implements NewsArchive {
        private final Map<LocalDate, Map<String, NewsReport>> days = new ConcurrentHashMap<>();

        @Override public List<NewsReport> read(LocalDate day) {
            return List.copyOf(days.getOrDefault(day, Map.of()).values());
        }

        @Override public void add(LocalDate day, Collection<NewsReport> reports) {
            reports.forEach(report -> days.computeIfAbsent(day, key -> new LinkedHashMap<>()).put(report.id(), report));
        }

        @Override public void forgetBefore(LocalDate day) {
            days.keySet().removeIf(kept -> kept.isBefore(day));
        }
    }

    private final Hands clock = new Hands();
    private final Shelf shelf = new Shelf();
    private final List<NewsHeadline> broker = new ArrayList<>();
    private final List<ExternalNewsItem> outside = new ArrayList<>();
    private final List<NewsDesk> open = new ArrayList<>();
    private volatile boolean online = true;

    @AfterEach void close() {
        open.forEach(NewsDesk::close);
    }

    private NewsDesk desk(NewsLook look) {
        LiveNews feed = new LiveNews(new NewsPort() {
            @Override public List<NewsHeadline> loadNews() {
                if (!online) throw new IllegalStateException("Nicht angemeldet");
                return List.copyOf(broker);
            }
        });
        CombinedNews combined = new CombinedNews(new ExternalNewsPort() {
            @Override public String provider() {
                return "wire";
            }

            @Override public String label() {
                return "Drahtdienst";
            }

            @Override public List<ExternalNewsItem> marketNews(Instant now) {
                return List.copyOf(outside);
            }

            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
                return List.of(item("Muster Motors opens a design studio", "https://demo.invalid/studio", clock.now.minus(Duration.ofHours(3))));
            }
        }, ExternalNewsStore.inMemory(), instrument -> new SymbolMatch("MUST", true, ""), clock, Duration.ZERO);
        NewsDesk desk = new NewsDesk(() -> feed, () -> combined, StoryMakerTest.reader(), id -> id.startsWith("DEMO") ? id : "", shelf, look,
                () -> Map.of(MOTOREN, Stake.WATCHED), NewsInGerman::none, clock, BERLIN).start();
        open.add(desk);
        await(() -> !desk.board().loading());
        return desk;
    }

    private static NewsLook look() {
        return new NewsLook(NewsLook.Store.inMemory(NewsLook.State.none()));
    }

    private ExternalNewsItem item(String title, String url, Instant time) {
        return new ExternalNewsItem("wire", NewsKind.NEWS, title, "Newswire", "en", url, time, null, clock.now, List.of(), "One more sentence.");
    }

    private static void await(BooleanSupplier done) {
        long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "nothing happened in time");
            try {
                Thread.sleep(15);
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
        }
    }

    private void headline(String id, String title, Duration ago, String... tags) {
        broker.add(new NewsHeadline(id, clock.now.minus(ago), title, "Agentur", List.of(tags)));
    }

    @Test void reportsOfAllSourcesBecomeStoriesAndKeepTheTeaser() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        outside.add(item("Muster Motors raises full-year outlook", "https://demo.invalid/outlook", clock.now.minus(Duration.ofMinutes(12))));
        NewsDesk desk = desk(look());
        assertEquals(1, desk.board().stories().size());
        NewsStory story = desk.board().stories().getFirst();
        assertEquals(List.of("Agentur", "Newswire"), story.publishers());
        assertEquals("One more sentence.", story.teaser());
        assertTrue(story.reasons().contains("auf deiner Watchlist"));
        assertEquals(List.of("comdirect", "Drahtdienst"), desk.board().sources().stream().map(NewsDesk.Source::name).toList());
        assertEquals(clock.now, desk.board().readAt());
    }

    @Test void whatWasReadStaysWithoutTheBrokerAndOverARestart() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofHours(2), MOTOREN);
        desk(look()).close();
        online = false;
        broker.clear();
        NewsDesk later = desk(look());
        assertEquals("Mustermotoren hebt Prognose an", later.board().stories().getFirst().title());
        assertTrue(later.board().sources().getFirst().failed());
        assertEquals("Nicht angemeldet", later.board().sources().getFirst().trouble());
    }

    @Test void whatCameInSinceTheLastLookIsNewUntilItIsOpened() {
        headline("old", "Mustermotoren baut Werk in Portugal", Duration.ofHours(1), MOTOREN);
        NewsLook look = look();
        NewsDesk desk = desk(look);
        look.look(clock.now);
        assertTrue(desk.board().stories().stream().noneMatch(look::isNew), "nothing is new on the very first look");
        clock.now = clock.now.plus(Duration.ofHours(9));
        headline("new", "Mustermotoren senkt Prognose", Duration.ofMinutes(5), MOTOREN);
        desk.read();
        await(() -> desk.board().stories().size() == 2);
        assertTrue(look.look(clock.now), "after nine hours this is another look");
        assertEquals(List.of("new"), desk.board().stories().stream().filter(look::isNew).map(NewsStory::id).toList());
        clock.now = clock.now.plus(Duration.ofMinutes(10));
        assertFalse(look.look(clock.now), "the same look goes on");
        look.opened(List.of("new"));
        assertTrue(desk.board().stories().stream().noneMatch(look::isNew));
    }

    @Test void aCompanyIsAskedAboutWhenAWindowShowsIt() {
        NewsDesk desk = desk(look());
        assertTrue(desk.board().stories().isEmpty());
        desk.about(new Instrument(MOTOREN, "Mustermotoren", "MUST", "EUR"));
        await(() -> !desk.board().stories().isEmpty());
        assertTrue(desk.board().stories().getFirst().concerns(MOTOREN, ""));
    }

    @Test void olderDaysComeWhenAskedFor() {
        Instant long_ago = clock.now.minus(Duration.ofDays(40));
        shelf.add(long_ago.atZone(BERLIN).toLocalDate(), List.of(NewsReport.of(new NewsHeadline("a", long_ago, "Mustermotoren eröffnet Museum", "Agentur"), long_ago)));
        Instant forgotten = clock.now.minus(Duration.ofDays(200));
        shelf.add(forgotten.atZone(BERLIN).toLocalDate(), List.of(NewsReport.of(new NewsHeadline("b", forgotten, "Mustermotoren schließt Museum", "Agentur"), forgotten)));
        NewsDesk desk = desk(look());
        assertTrue(desk.board().stories().isEmpty());
        desk.reachBack(LocalDate.of(2020, 1, 1));
        await(() -> !desk.board().stories().isEmpty());
        assertEquals(List.of("a"), desk.board().stories().stream().map(NewsStory::id).toList());
        assertEquals(LocalDate.of(2026, 9, 30), desk.board().reach());
    }

    @Test void filtersNarrowByScopeThemePeriodAndWords() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        headline("n2", "EZB senkt Leitzins um 25 Basispunkte", Duration.ofHours(3));
        headline("n3", "Stadtfest in Musterhausen gut besucht", Duration.ofHours(30));
        List<NewsStory> all = desk(look()).board().stories();
        Focus focus = new Focus(MOTOREN, "", "", "", Set.of(MOTOREN), "Muster Motoren");
        assertEquals(List.of("n1", "n2", "n3"), ids(StoryFilter.of(Scope.ALL), all, focus));
        assertEquals(List.of("n1", "n2"), ids(StoryFilter.of(Scope.IMPORTANT), all, focus));
        assertEquals(List.of("n1"), ids(StoryFilter.of(Scope.MINE), all, focus));
        assertEquals(List.of("n1"), ids(StoryFilter.of(Scope.THIS), all, focus));
        assertEquals(List.of("n1", "n2", "n3"), ids(StoryFilter.of(Scope.THIS), all, Focus.none()));
        assertEquals(List.of("n2"), ids(StoryFilter.of(Scope.ALL).withThemes(Set.of("Zinsen")), all, focus));
        assertEquals(List.of("n1", "n2"), ids(StoryFilter.of(Scope.ALL).withPeriod(NewsPeriod.TODAY), all, focus));
        assertEquals(List.of("n3"), ids(StoryFilter.of(Scope.ALL).withText("musterhausen BESUCHT"), all, focus));
        assertEquals(List.of("n2"), ids(StoryFilter.of(Scope.ALL).withRegions(Set.of(StoryRegion.EUROPE)).withText("leitzins"), all, focus));
        assertEquals(List.of("n2"), ids(StoryFilter.of(Scope.THIS), all, new Focus("X", "", "Leitzins", "", Set.of(), "Leitzins")));
    }

    private List<String> ids(StoryFilter filter, List<NewsStory> stories, Focus focus) {
        return filter.apply(stories, focus, NewsInGerman.none(), clock.now, BERLIN).stream().map(NewsStory::id).toList();
    }
}
