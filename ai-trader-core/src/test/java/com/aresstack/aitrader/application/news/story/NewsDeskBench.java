package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.ExternalNewsStore;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.news.story.StoryWeight.Stake;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import org.junit.jupiter.api.AfterEach;

import java.math.BigDecimal;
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
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** A news desk over invented sources: what they hold, whether they answer, and how often they were asked. */
public abstract class NewsDeskBench {
    protected static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    protected static final String MOTOREN = "DEMOMUSTER01";
    protected static final Instrument SHARE = new Instrument(MOTOREN, "Mustermotoren", "", "EUR", "DE0000000009", "", BigDecimal.ONE, List.of(), "", "Aktie");

    /** A clock the test moves on. */
    protected static final class Hands extends Clock {
        public volatile Instant now = Instant.parse("2026-12-28T07:00:00Z");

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

    protected static final class Shelf implements NewsArchive {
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

    protected final Hands clock = new Hands();
    protected final Shelf shelf = new Shelf();
    protected final List<NewsHeadline> broker = new ArrayList<>();
    /** What the source beside the broker has in general and on Mustermotoren. */
    protected final List<ExternalNewsItem> outside = new ArrayList<>(), company = new ArrayList<>();
    protected volatile boolean online = true;
    /** Why the source beside the broker does not answer; empty while it does. */
    protected volatile String outsideRefuses = "";
    /** Further sources beside the broker; to be said before the desk begins. */
    protected final List<Agency> agencies = new ArrayList<>();
    /** What the broker lists about single securities by their id, and which of them it was asked about. */
    protected final Map<String, List<NewsHeadline>> brokerAbout = new ConcurrentHashMap<>();
    protected final List<String> brokerAsked = new CopyOnWriteArrayList<>();
    /** How often the broker was asked for its list, and the source beside it for one of its lists. */
    protected final AtomicInteger brokerRead = new AtomicInteger(), wireRead = new AtomicInteger();
    /** The broker's public pages: the headlines of one security page by page, and the lists that are due. */
    protected final List<List<PublicNews.Headline>> pages = new CopyOnWriteArrayList<>();
    protected final Queue<PublicNews.Listing> lists = new ConcurrentLinkedQueue<>();
    protected final List<Integer> pagesRead = new CopyOnWriteArrayList<>();
    /** What was read of the site, one after the other, and what happens while the next list is read. */
    protected final List<String> order = new CopyOnWriteArrayList<>();
    protected final AtomicReference<Runnable> meanwhile = new AtomicReference<>(() -> { });
    /** Why the public pages do not answer; empty while they do. */
    protected volatile String refusal = "";
    /** The user's subscriptions; null for none. */
    protected NewsSubscriptions orders;
    private final List<NewsDesk> open = new ArrayList<>();

    private final PublicNews site = new PublicNews() {
        @Override public Page about(String isin, Kind kind, int page) {
            if (!refusal.isEmpty()) throw new IllegalStateException(refusal);
            pagesRead.add(page);
            order.add("security");
            return page < pages.size() ? new Page(pages.get(page), page + 1 < pages.size()) : new Page(List.of(), false);
        }

        @Override public Optional<Listing> next(boolean everything) {
            Listing list = lists.poll();
            if (list != null) order.add(list.category());
            meanwhile.getAndSet(() -> { }).run();
            return Optional.ofNullable(list);
        }
    };

    private final ExternalNewsPort wire = new ExternalNewsPort() {
        @Override public String provider() {
            return "wire";
        }

        @Override public String label() {
            return "Drahtdienst";
        }

        @Override public List<ExternalNewsItem> marketNews(Instant now) {
            return answer(outside);
        }

        @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
            return answer(company);
        }

        private List<ExternalNewsItem> answer(List<ExternalNewsItem> items) {
            wireRead.incrementAndGet();
            if (!outsideRefuses.isEmpty()) throw new IllegalStateException(outsideRefuses);
            return List.copyOf(items);
        }
    };

    @AfterEach protected void close() {
        open.forEach(NewsDesk::close);
    }

    /** One more source beside the broker that notes what it is asked. */
    protected static final class Agency implements ExternalNewsPort {
        public final List<ExternalNewsItem> market = new CopyOnWriteArrayList<>(), company = new CopyOnWriteArrayList<>();
        /** The symbol of a company, or "alles" for its general list, one after the other. */
        public final List<String> asked = new CopyOnWriteArrayList<>();
        /** Why it does not answer; empty while it does. */
        public volatile String refuses = "";
        /** What happens while it is asked. */
        public volatile Consumer<String> meanwhile = what -> { };
        private final String name;
        private final boolean scarce;

        /** @param scarce whether it allows few questions */
        public Agency(String name, boolean scarce) {
            this.name = name;
            this.scarce = scarce;
        }

        @Override public String provider() {
            return name.toLowerCase(java.util.Locale.ROOT);
        }

        @Override public String label() {
            return name;
        }

        @Override public boolean scarce() {
            return scarce;
        }

        @Override public List<ExternalNewsItem> marketNews(Instant now) {
            return answer("alles", market);
        }

        @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
            return answer(symbol, company);
        }

        private List<ExternalNewsItem> answer(String what, List<ExternalNewsItem> items) {
            asked.add(what);
            meanwhile.accept(what);
            if (!refuses.isEmpty()) throw new IllegalStateException(refuses);
            return List.copyOf(items);
        }
    }

    protected Agency agency(String name, boolean scarce) {
        Agency agency = new Agency(name, scarce);
        agencies.add(agency);
        return agency;
    }

    /** The symbol the sources beside the broker know a security by. */
    protected String symbol(Instrument instrument) {
        return "MUST";
    }

    /** A desk that has read its sources once. */
    protected NewsDesk desk() {
        return desk(look());
    }

    protected NewsDesk desk(NewsLook look) {
        NewsDesk desk = begin(look);
        await(() -> !desk.board().loading());
        return desk;
    }

    /** A desk that has just begun. */
    protected NewsDesk begin(NewsLook look) {
        LiveNews feed = new LiveNews(new NewsPort() {
            @Override public List<NewsHeadline> loadNews() {
                brokerRead.incrementAndGet();
                if (!online) throw new IllegalStateException("Nicht angemeldet");
                return List.copyOf(broker);
            }

            @Override public List<NewsHeadline> about(String instrumentId) {
                brokerAsked.add(instrumentId);
                return brokerAbout.getOrDefault(instrumentId, List.of());
            }
        });
        List<ExternalNewsPort> others = new ArrayList<>(agencies);
        if (orders != null) others.add(orders.asSource());
        CombinedNews combined = new CombinedNews(wire, others, ExternalNewsStore.inMemory(), instrument -> new SymbolMatch(symbol(instrument), true, ""), clock, Duration.ZERO);
        NewsDesk desk = new NewsDesk(() -> feed, () -> combined, StoryMakerTest.reader(), id -> id.startsWith("DEMO") ? id : "", shelf, look,
                () -> Map.of(MOTOREN, Stake.WATCHED), NewsInGerman::none, clock, BERLIN).with(site).with(orders).start();
        open.add(desk);
        return desk;
    }

    protected static NewsLook look() {
        return new NewsLook(NewsLook.Store.inMemory(NewsLook.State.none()));
    }

    /** A headline of the broker. */
    protected void headline(String id, String title, Duration ago, String... tags) {
        broker.add(new NewsHeadline(id, clock.now.minus(ago), title, "Agentur", List.of(tags)));
    }

    /** An article of the source beside the broker. */
    protected ExternalNewsItem item(String title, String url, Instant time, NewsLink... links) {
        return new ExternalNewsItem("wire", NewsKind.NEWS, title, "Newswire", "en", url, time, null, clock.now, List.of(links), "One more sentence.");
    }

    /** A headline of the broker's public pages. */
    protected PublicNews.Headline listed(String id, String title, Duration ago) {
        return new PublicNews.Headline(id, title, clock.now.minus(ago), "https://demo.invalid/inf/news/" + id);
    }

    /** A report of the broker from days ago, as the program kept it. */
    protected NewsReport kept(String id, String title, Duration ago, String... tags) {
        Instant time = clock.now.minus(ago);
        NewsReport report = NewsReport.of(new NewsHeadline(id, time, title, "Agentur", List.of(tags)), time);
        shelf.add(time.atZone(BERLIN).toLocalDate(), List.of(report));
        return report;
    }

    protected static void await(BooleanSupplier done) {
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
}
