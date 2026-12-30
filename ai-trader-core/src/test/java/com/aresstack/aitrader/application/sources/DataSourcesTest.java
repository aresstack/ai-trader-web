package com.aresstack.aitrader.application.sources;

import com.aresstack.aitrader.application.context.CompanyFactsPort;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.application.sources.SourceStatus.State;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** What the program says about its providers has to be what really happened with them. */
class DataSourcesTest {
    private static final Instant NOW = Instant.parse("2026-12-30T04:00:00Z");

    private Instant now = NOW;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    };
    private final DataSources sources = new DataSources(clock);
    private final Logger logger = Logger.getLogger("com.aresstack.aitrader.sources");
    private final List<String> log = new ArrayList<>();
    private final Handler listener = new Handler() {
        @Override public void publish(LogRecord record) {
            log.add(record.getLevel() + " " + record.getMessage());
        }

        @Override public void flush() {
        }

        @Override public void close() {
        }
    };

    @BeforeEach void listen() {
        logger.addHandler(listener);
    }

    @AfterEach void stop() {
        logger.removeHandler(listener);
    }

    private static DataSource source(String id, DataSource.Group group) {
        return new DataSource(id, "Anbieter " + id, group, "etwas", "frei");
    }

    private static ExternalNewsItem item(String title) {
        return new ExternalNewsItem("eins", NewsKind.NEWS, title, "Verlag", "en", "https://a.example.com/" + title.hashCode(),
                NOW, null, NOW, List.of(NewsLink.market("US")), "");
    }

    /** A provider whose answers the test decides. */
    private static final class Provider implements ExternalNewsPort {
        private List<ExternalNewsItem> answer = List.of();
        private RuntimeException failure;

        @Override public String provider() {
            return "eins";
        }

        @Override public String label() {
            return "Eins";
        }

        @Override public String accessNote() {
            return "Hinweis";
        }

        @Override public List<ExternalNewsItem> marketNews(Instant now) {
            if (failure != null) throw failure;
            return answer;
        }

        @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
            return marketNews(now);
        }
    }

    @Test void theStateFollowsWhatTheRequestsReallyBrought() {
        Provider provider = new Provider();
        ExternalNewsPort watched = Watched.news(sources, "eins", Watched.NEWS, provider);
        sources.add(source("eins", DataSource.Group.NEWS), null, () -> watched.marketNews(NOW));
        assertEquals(State.UNTRIED, sources.of("eins").orElseThrow().state());
        assertEquals(List.of("eins"), sources.untried());
        assertEquals("Hinweis", watched.accessNote(), "everything else of the port is untouched");

        assertEquals(State.EMPTY, sources.check("eins").orElseThrow().state(), "an empty list is no delivery");
        provider.answer = List.of(item("a"), item("b"));
        SourceStatus delivers = sources.check("eins").orElseThrow();
        assertEquals(State.DELIVERS, delivers.state());
        assertEquals(2, delivers.parts().get(0).items());
        assertEquals(NOW, delivers.delivered());
        assertTrue(sources.untried().isEmpty());

        now = NOW.plusSeconds(600);
        provider.answer = List.of();
        assertEquals(State.DELIVERS, sources.check("eins").orElseThrow().state(), "a quiet hour is no outage");
        assertEquals(NOW, sources.of("eins").orElseThrow().delivered(), "and no new delivery either");

        provider.failure = new IllegalStateException("Eins ist nicht erreichbar");
        SourceStatus failed = sources.check("eins").orElseThrow();
        assertEquals(State.FAILED, failed.state());
        assertEquals("liefert nicht: Eins ist nicht erreichbar", failed.text());
        assertEquals(NOW, failed.delivered(), "when it last worked stays known");
        assertTrue(failed.troubled());
    }

    @Test void whatWaitsForTheUserIsNotAskedAndSaysWhatHelps() {
        AtomicInteger asked = new AtomicInteger();
        SourceNeed[] need = {new SourceNeed(SourceNeed.Kind.KEY, "in KeePass fehlt der Eintrag „Eins“")};
        sources.add(source("eins", DataSource.Group.NEWS), () -> need[0], asked::incrementAndGet);
        SourceStatus waits = sources.check("eins").orElseThrow();
        assertEquals(State.WAITS, waits.state());
        assertEquals("wartet: in KeePass fehlt der Eintrag „Eins“", waits.text());
        assertEquals(SourceNeed.Kind.KEY, waits.help());
        assertEquals(0, asked.get(), "without a key there is nothing to ask");
        assertTrue(sources.untried().isEmpty(), "and a check would not change that");

        need[0] = SourceNeed.NOTHING;
        sources.look();
        assertEquals(State.UNTRIED, sources.of("eins").orElseThrow().state());
        sources.check("eins");
        assertEquals(1, asked.get());

        need[0] = new SourceNeed(SourceNeed.Kind.SWITCHED_OFF, "ausgeschaltet");
        sources.look();
        SourceStatus off = sources.of("eins").orElseThrow();
        assertEquals(State.OFF, off.state());
        assertEquals("ausgeschaltet", off.text());
        assertFalse(off.troubled(), "the user's choice is no trouble");
        sources.answered("eins", Watched.NEWS, 3, Duration.ofMillis(200));
        assertEquals(State.OFF, sources.of("eins").orElseThrow().state(), "the answer to a request sent before that switches nothing on");
        need[0] = SourceNeed.NOTHING;
        sources.look();
        assertEquals(State.DELIVERS, sources.of("eins").orElseThrow().state());
    }

    @Test void aRefusalNamesTheStepThatHelpsAndAnUnknownCompanySaysNothingAboutTheSource() {
        Provider provider = new Provider();
        ExternalNewsPort watched = Watched.news(sources, "eins", Watched.NEWS, provider);
        sources.add(source("eins", DataSource.Group.NEWS), null, () -> watched.marketNews(NOW));
        provider.answer = List.of(item("a"));
        watched.marketNews(NOW);

        provider.failure = new NotCovered("zu XYZ ist kein Firmenname bekannt");
        assertThrows(NotCovered.class, () -> watched.companyNews("XYZ", NOW));
        assertEquals(State.DELIVERS, sources.of("eins").orElseThrow().state(), "the question was the problem");

        provider.failure = SourceTrouble.refused(SourceNeed.Kind.KEY, "Eins lehnt den Schlüssel ab");
        assertThrows(SourceTrouble.class, () -> watched.marketNews(NOW));
        SourceStatus refused = sources.of("eins").orElseThrow();
        assertEquals(State.FAILED, refused.state());
        assertEquals(SourceNeed.Kind.KEY, refused.help());

        provider.failure = SourceTrouble.waiting(SourceNeed.Kind.KEEPASS, "KeePass ist nicht geöffnet");
        assertThrows(SourceTrouble.class, () -> watched.marketNews(NOW));
        assertEquals("wartet: KeePass ist nicht geöffnet", sources.of("eins").orElseThrow().text());

        provider.failure = new ExternalNewsPort.SwitchedOff("ausgeschaltet");
        assertThrows(ExternalNewsPort.SwitchedOff.class, () -> watched.marketNews(NOW));
        assertEquals("wartet: KeePass ist nicht geöffnet", sources.of("eins").orElseThrow().text(), "nothing was asked, nothing changed");
    }

    @Test void aCompanyTheProviderDoesNotKeepIsNoWordAboutItsService() {
        sources.add(source("amt", DataSource.Group.COMPANY), null, null);
        assertEquals(List.of(), Watched.about(sources, "amt", Watched.FIGURES, () -> List.of(), List::size));
        assertThrows(NotCovered.class, () -> Watched.about(sources, "amt", Watched.FIGURES, () -> { throw new NotCovered("führt kein Unternehmen XYZ"); }, found -> 1));
        assertEquals(State.UNTRIED, sources.of("amt").orElseThrow().state());

        assertEquals(List.of("Umsatz"), Watched.about(sources, "amt", Watched.FIGURES, () -> List.of("Umsatz"), List::size));
        assertEquals(State.DELIVERS, sources.of("amt").orElseThrow().state());
        assertThrows(IllegalStateException.class, () -> Watched.about(sources, "amt", Watched.FIGURES, () -> { throw new IllegalStateException(); }, found -> 1));
        assertEquals("liefert nicht: Abruf fehlgeschlagen (IllegalStateException)", sources.of("amt").orElseThrow().text(), "a failure without words has a reason, too");
    }

    @Test void theFiguresOfAMarketCountWithThoseKnownBefore() {
        sources.add(source("amt", DataSource.Group.COMPANY), null, null);
        String[] outage = {""};
        StockFiguresPort port = Watched.market(sources, "amt", new StockFiguresPort() {
            @Override public Map<String, StockFigures> shipped() {
                return Map.of();
            }

            @Override public void load(Collection<String> isins, Map<String, StockFigures> known, Consumer<StockFigures> found) {
                found.accept(figures("C"));
                if (!outage[0].isEmpty()) throw new IllegalStateException(outage[0]);
            }
        });
        List<StockFigures> found = new ArrayList<>();
        Map<String, StockFigures> known = Map.of("A", figures("A"), "B", figures("B"), "Z", figures("Z"));
        port.load(List.of("A", "B", "C", "D"), known, found::add);
        assertEquals(List.of(figures("C")), found);
        assertEquals(Watched.MARKET_FIGURES + " 3", sources.of("amt").orElseThrow().parts().getFirst().text(), "A and B have not reported since, D is unknown there");

        outage[0] = "Die SEC antwortet nicht.";
        assertThrows(IllegalStateException.class, () -> port.load(List.of("A"), known, found::add));
        assertEquals("liefert nicht: Die SEC antwortet nicht.", sources.of("amt").orElseThrow().text());
        assertEquals(2, found.size(), "what came before the failure counts");
    }

    private static StockFigures figures(String isin) {
        return new StockFigures(isin, "USD", LocalDate.of(2026, 9, 30), 1_000, Double.NaN, 1, 5, 3, 2, 0.5, 4, "Test");
    }

    @Test void onePartAWithheldOneMeansPartly() {
        sources.add(source("fakten", DataSource.Group.COMPANY), null, null);
        CompanyFactsPort facts = Watched.facts(sources, new CompanyFactsPort() {
            @Override public String provider() {
                return "fakten";
            }

            @Override public String label() {
                return "Fakten";
            }

            @Override public List<Part> facts(String symbol) {
                return List.of(new Part("Zahlen", List.of("a", "b"), ""), new Part("Kursziele", List.of(), "gehört nicht zum Tarif"));
            }
        });
        facts.facts("DEMO");
        SourceStatus status = sources.of("fakten").orElseThrow();
        assertEquals(State.PARTLY, status.state());
        assertEquals("liefert teilweise: Kursziele: gehört nicht zum Tarif", status.text());
    }

    @Test void theLogSaysEveryChangeOnceAndNoAddress() {
        Provider provider = new Provider();
        ExternalNewsPort watched = Watched.news(sources, "eins", Watched.NEWS, provider);
        sources.add(source("eins", DataSource.Group.NEWS), null, () -> watched.marketNews(NOW));
        provider.answer = List.of(item("a"));
        for (int i = 0; i < 5; i++) watched.marketNews(NOW);
        provider.failure = new IllegalStateException("Eins antwortet mit Status 500");
        for (int i = 0; i < 5; i++) assertThrows(IllegalStateException.class, () -> watched.marketNews(NOW));
        provider.failure = null;
        watched.marketNews(NOW);
        assertEquals(3, log.size(), log.toString());
        assertEquals("INFO Datenquelle Anbieter eins: liefert (Nachrichten)", log.get(0));
        assertEquals("WARNING Datenquelle Anbieter eins: liefert nicht: Eins antwortet mit Status 500", log.get(1));
        assertEquals("INFO Datenquelle Anbieter eins: liefert (Nachrichten)", log.get(2));
        sources.answered("eins", "Termine", 12, Duration.ofMillis(1_260));
        sources.keepOutOfLog();
        sources.failed("eins", "Termine", "erfunden", null, Duration.ZERO);
        assertEquals(3, log.size(), "what is the same state is not said again, and invented states not at all");
    }

    @Test void aProviderWithSeveralAddressesShowsWhichOfThemFails() {
        sources.add(source("abo", DataSource.Group.NEWS), null, null);
        sources.parts("abo", List.of(new SourceStatus.Part("Zölle", State.DELIVERS, "", null, 12, NOW, NOW, null),
                new SourceStatus.Part("Chips", State.FAILED, "Die Adresse antwortet nicht", null, 0, NOW, null, null)));
        assertEquals("liefert teilweise: Chips: Die Adresse antwortet nicht", sources.of("abo").orElseThrow().text());
        assertEquals(NOW, sources.of("abo").orElseThrow().delivered());
        sources.parts("abo", List.of(new SourceStatus.Part("Zölle", State.DELIVERS, "", null, 12, NOW, NOW, null)));
        assertEquals("liefert", sources.of("abo").orElseThrow().text(), "the cancelled one is gone");
        sources.forget("abo");
        assertEquals(State.UNTRIED, sources.of("abo").orElseThrow().state());
    }

    @Test void reportsThatBelongTogetherAreOneChangeAndASharedReasonIsSaidOnce() {
        sources.add(source("feeds", DataSource.Group.NEWS), null, null);
        List<SourceStatus> changes = new ArrayList<>();
        sources.observe(changes::add);
        sources.together("feeds", () -> {
            sources.failed("feeds", "Alpha", "nicht erreichbar", null, Duration.ZERO);
            sources.failed("feeds", "Beta", "nicht erreichbar", null, Duration.ZERO);
            sources.answered("feeds", "Gamma", 7, Duration.ZERO);
            sources.failed("feeds", "Delta", "verlangt eine Kontaktangabe", SourceNeed.Kind.CONTACT, Duration.ZERO);
        });
        assertEquals(1, changes.size(), "one load of several feeds is one change");
        assertEquals("liefert teilweise: Alpha, Beta: nicht erreichbar; Delta: verlangt eine Kontaktangabe", changes.get(0).text());
        assertEquals(SourceNeed.Kind.CONTACT, changes.get(0).help());
        assertEquals(1, log.size(), log.toString());
        sources.answered("feeds", "Alpha", 3, Duration.ZERO);
        assertEquals(2, changes.size(), "afterwards every report counts again");
        assertDoesNotThrow(() -> sources.together("unbekannt", () -> { }));
    }

    /** A finder reports a failed search in its page, not as an exception; the register hears of it all the same. */
    @Test void aFailedSearchForWarrantsIsAFailedRequest() {
        sources.add(source("seiten", DataSource.Group.COMPANY), null, null);
        String[] error = {null};
        FinderQuery query = new FinderQuery(FinderKind.WARRANTS, "", Map.of(), 1, "");
        DerivativeFinderPort finders = Watched.finders(sources, "seiten", new DerivativeFinderPort() {
            @Override public FinderForm form(FinderKind kind, String productType) {
                throw new IllegalStateException("comdirect ist nicht erreichbar.");
            }

            @Override public FinderResultPage search(FinderQuery wanted) {
                return new FinderResultPage(wanted, List.of(), Map.of(), "", List.of(), 1, 1, null, NOW, "Finder", "", error[0]);
            }

            @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
                return List.of();
            }
        });
        assertFalse(finders.search(query).failed());
        assertEquals(State.EMPTY, sources.of("seiten").orElseThrow().state(), "a search without hits is an answer");
        error[0] = "Die Suchfelder wurden auf der Seite von comdirect nicht gefunden.";
        assertTrue(finders.search(query).failed());
        assertEquals("liefert nicht: Die Suchfelder wurden auf der Seite von comdirect nicht gefunden.", sources.of("seiten").orElseThrow().text());
        assertThrows(IllegalStateException.class, () -> finders.form(FinderKind.WARRANTS, ""));
        assertEquals("liefert nicht: comdirect ist nicht erreichbar.", sources.of("seiten").orElseThrow().text());
    }

    /** Windows ask as soon as they are open, also before the login. The broker was not asked then, so it cannot have failed. */
    @Test void aQuestionBeforeTheLoginIsNoFailureOfTheBroker() {
        AtomicBoolean open = new AtomicBoolean();
        List<NewsHeadline> news = new ArrayList<>();
        NewsPort port = Watched.headlines(sources, "broker", open::get, new NewsPort() {
            @Override public List<NewsHeadline> loadNews() {
                if (!open.get()) throw new IllegalStateException("Keine aktive TBMX-Verbindung.");
                if (news.isEmpty()) throw new IllegalStateException("Zeitüberschreitung beim TBMX-Abruf.");
                return news;
            }
        });
        assertThrows(IllegalStateException.class, port::loadNews, "nobody knows the broker yet");
        sources.add(source("broker", DataSource.Group.PRICES), () -> open.get() ? SourceNeed.NOTHING : new SourceNeed(SourceNeed.Kind.LOGIN, "nicht angemeldet"), null);
        assertEquals(State.UNTRIED, sources.of("broker").orElseThrow().state());

        assertThrows(IllegalStateException.class, port::loadNews);
        assertEquals("wartet: nicht angemeldet", sources.of("broker").orElseThrow().text());
        assertEquals(List.of(), sources.of("broker").orElseThrow().parts());

        open.set(true);
        sources.look();
        assertThrows(IllegalStateException.class, port::loadNews);
        assertEquals("liefert nicht: Zeitüberschreitung beim Abruf.", sources.of("broker").orElseThrow().text(), "the protocol's name says nothing to the user");
        news.add(null);
        port.loadNews();
        assertEquals(State.DELIVERS, sources.of("broker").orElseThrow().state());

        open.set(false);
        assertThrows(IllegalStateException.class, port::loadNews);
        assertEquals("wartet: nicht angemeldet", sources.of("broker").orElseThrow().text(), "the connection is lost");
        assertEquals(List.of("INFO Datenquelle Anbieter broker: wartet: nicht angemeldet",
                "WARNING Datenquelle Anbieter broker: liefert nicht: Zeitüberschreitung beim Abruf.",
                "INFO Datenquelle Anbieter broker: liefert (Nachrichten)", "INFO Datenquelle Anbieter broker: wartet: nicht angemeldet"), log);
    }

    @Test void aStreamOfQuotesIsToldOnceInAWhileAndOneSilentListingIsNoOutage() {
        sources.add(source("broker", DataSource.Group.PRICES), null, null);
        List<Consumer<MarketDataSnapshot>> quotes = new ArrayList<>();
        List<Consumer<Throwable>> errors = new ArrayList<>();
        MarketDataPort port = Watched.quotes(sources, "broker", () -> true, new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing listing) {
                throw new IllegalStateException("kein Kurs");
            }

            @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                quotes.add(onSnapshot);
                errors.add(onError);
                return () -> { };
            }
        });
        List<Throwable> seen = new ArrayList<>();
        AtomicInteger ticks = new AtomicInteger();
        port.subscribe(null, tick -> ticks.incrementAndGet(), seen::add);
        errors.get(0).accept(new IllegalStateException("nicht freigeschaltet"));
        assertEquals("liefert nicht: nicht freigeschaltet", sources.of("broker").orElseThrow().text());
        AtomicInteger changes = new AtomicInteger();
        sources.observe(status -> changes.incrementAndGet());
        for (int i = 0; i < 100; i++) quotes.get(0).accept(null);
        assertEquals(State.DELIVERS, sources.of("broker").orElseThrow().state());
        assertEquals(100, ticks.get(), "every quote reaches the window");
        assertEquals(1, changes.get(), "the register hears of the first");
        errors.get(0).accept(new IllegalStateException("kein Kurs an diesem Platz"));
        assertThrows(IllegalStateException.class, () -> port.load(null));
        assertEquals(State.DELIVERS, sources.of("broker").orElseThrow().state(), "others deliver");
        assertEquals(2, seen.size());
    }

    @Test void whyNothingAnsweredIsSaidInWordsAndWithoutTheAddress() {
        assertEquals("Die SEC ist nicht erreichbar.", Unreached.describe("Die SEC", new IOException("https://x.example/?key=geheim")));
        assertEquals("GDELT ist nicht erreichbar (keine Antwort in der erlaubten Zeit).",
                Unreached.describe("GDELT", new IOException(new java.net.http.HttpTimeoutException("request timed out"))));
        assertEquals("keine Verbindung in der erlaubten Zeit", Unreached.cause(new java.net.http.HttpConnectTimeoutException("x")));
        java.net.ConnectException unknown = new java.net.ConnectException();
        unknown.initCause(new java.nio.channels.UnresolvedAddressException());
        assertEquals("Adresse nicht gefunden, vielleicht besteht keine Internetverbindung", Unreached.cause(unknown));
        assertEquals("die Verbindung wurde nicht angenommen", Unreached.cause(new java.net.ConnectException("Connection refused")));
        assertEquals("die Verbindung brach ab", Unreached.cause(new IOException("Connection reset")));
        assertEquals("die sichere Verbindung kam nicht zustande", Unreached.cause(new javax.net.ssl.SSLHandshakeException("PKIX")));
    }

    @Test void aRefusedRequestNamesTheAnswersStatus() {
        assertEquals("Die Bank hat den Abruf abgelehnt (HTTP 503).", Unreached.describe("Die Bank", new Unreached.Refused(503)));
    }

    @Test void theLastDeliveryIsKnownAfterARestart() {
        Map<String, Instant> file = new HashMap<>();
        DataSources.History history = new DataSources.History() {
            @Override public Map<String, Instant> load() {
                return Map.copyOf(file);
            }

            @Override public void save(Map<String, Instant> delivered) {
                file.putAll(delivered);
            }
        };
        sources.remember(history);
        sources.add(source("eins", DataSource.Group.NEWS), null, null);
        sources.answered("eins", Watched.NEWS, 3, Duration.ofMillis(10));
        assertEquals(NOW, file.get("eins"));

        DataSources later = new DataSources(clock);
        later.remember(history);
        later.add(source("eins", DataSource.Group.NEWS), null, null);
        assertEquals(NOW, later.of("eins").orElseThrow().delivered());
        assertEquals(State.UNTRIED, later.of("eins").orElseThrow().state());
        later.answered("eins", Watched.NEWS, 0, Duration.ZERO);
        assertEquals(State.DELIVERS, later.of("eins").orElseThrow().state(), "nothing new since yesterday is an answer");
        later.failed("eins", Watched.NEWS, "nicht erreichbar", null, Duration.ZERO);
        assertEquals(State.FAILED, later.of("eins").orElseThrow().state());
    }

    @Test void publicAndCustomerPagesOfTheBrokerAreTwoSources() {
        sources.add(source("offen", DataSource.Group.COMPANY), null, null);
        sources.add(source("kunde", DataSource.Group.COMPANY), null, null);
        boolean[] login = {false};
        SecurityInfoPort pages = Watched.pages(sources, "offen", "kunde", new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                return new SecurityFundamentals(isin, "", "Demo", NOW, "Seiten", "", DataAvailability.AVAILABLE, login[0], CompanyProfile.empty(),
                        List.of(), List.of(), DataAvailability.LOGIN_REQUIRED, List.of(), null);
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                if (!login[0]) return new AnalystOpinions(isin, "", NOW, "Seiten", "", DataAvailability.LOGIN_REQUIRED, false, null, List.of(), null);
                return new AnalystOpinions(isin, "Demo", NOW, "Seiten", "", DataAvailability.AVAILABLE, true,
                        new AnalystConsensus(3, 2, 1, null, null, null, null, "", LocalDate.of(2026, 12, 29), false), List.of(), null);
            }
        });
        pages.collectFundamentals("DE0000000001");
        pages.collectAnalysts("DE0000000001");
        assertEquals(State.EMPTY, sources.of("offen").orElseThrow().state(), "the page was read but held no figure");
        assertEquals(State.UNTRIED, sources.of("kunde").orElseThrow().state(), "without a login nothing was asked there");
        login[0] = true;
        pages.collectAnalysts("DE0000000001");
        assertEquals(State.DELIVERS, sources.of("kunde").orElseThrow().state());
        pages.collectFundamentals("DE0000000001");
        assertEquals(State.PARTLY, sources.of("kunde").orElseThrow().state(), "the forecast page refused the login");
        assertEquals(SourceNeed.Kind.LOGIN, sources.of("kunde").orElseThrow().help());
    }

    @Test void whatStandsBehindARatingBelongsToTheCustomerPages() {
        sources.add(source("offen", DataSource.Group.COMPANY), null, null);
        sources.add(source("kunde", DataSource.Group.COMPANY), null, null);
        RuntimeException[] failure = {SourceTrouble.waiting(SourceNeed.Kind.LOGIN, "Dafür musst du bei comdirect angemeldet sein.")};
        AnalystRating rating = new AnalystRating("Demo Bank", null, null, "Kaufen", null, null, "", "");
        SecurityInfoPort pages = Watched.pages(sources, "offen", "kunde", new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                throw new UnsupportedOperationException();
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                throw new UnsupportedOperationException();
            }

            @Override public AnalystReport collectReport(String isin, AnalystRating rating) {
                if (failure[0] != null) throw failure[0];
                return new AnalystReport("Titel", "Text", "", "Demo Bank AG", null, null, null, NOW);
            }
        });
        assertThrows(SourceTrouble.class, () -> pages.collectReport("DE0000000001", rating));
        assertEquals(State.UNTRIED, sources.of("kunde").orElseThrow().state(), "without a login nothing was asked");
        failure[0] = new NotCovered("Zu dieser Bewertung gibt es keinen Bericht.");
        assertThrows(NotCovered.class, () -> pages.collectReport("DE0000000001", rating));
        assertEquals(State.UNTRIED, sources.of("kunde").orElseThrow().state(), "a call without a page says nothing about the source");
        failure[0] = null;
        pages.collectReport("DE0000000001", rating);
        assertEquals(State.DELIVERS, sources.of("kunde").orElseThrow().state());
        pages.compareHouses("DE0000000001", rating);
        assertEquals(State.PARTLY, sources.of("kunde").orElseThrow().state(), "the comparison was not recognised");
        assertTrue(sources.of("kunde").orElseThrow().text().contains(Watched.HOUSES), sources.of("kunde").orElseThrow().text());
    }

    @Test void aCalendarWithoutEventsAnswersAndARefusalIsOne() {
        sources.add(source("termine", DataSource.Group.CALENDAR), null, null);
        EventFeed[] feed = {new EventFeed(List.of(), List.of(), List.of(), true, false)};
        EventCalendarSource calendar = Watched.calendar(sources, "termine", new EventCalendarSource() {
            @Override public String name() {
                return "Termine";
            }

            @Override public EventFeed load(EventQuery query) {
                if (feed[0] == null) throw new IllegalStateException("HTTP 403");
                return feed[0];
            }
        });
        EventQuery days = EventQuery.between(LocalDate.of(2026, 12, 30), LocalDate.of(2026, 12, 31));
        EventFeed nothingDue = feed[0];
        calendar.load(days);
        assertEquals(State.EMPTY, sources.of("termine").orElseThrow().state());
        feed[0] = null;
        assertThrows(IllegalStateException.class, () -> calendar.load(days));
        assertEquals("liefert nicht: HTTP 403", sources.of("termine").orElseThrow().text());

        // Too soon after that the calendar asks nobody and gives an empty answer; the provider is still not there.
        feed[0] = nothingDue;
        calendar.load(days);
        assertEquals("liefert nicht: HTTP 403", sources.of("termine").orElseThrow().text());
        feed[0] = EventFeed.of(List.of(MarketEvent.earnings(EventSubject.ofSymbol("DEMO"), EventTiming.us(LocalDate.of(2026, 12, 31), MarketPhase.BEFORE_OPEN),
                EventStatus.CONFIRMED, EventSource.of("Termine", NOW))));
        calendar.load(days);
        assertEquals(State.DELIVERS, sources.of("termine").orElseThrow().state());
        feed[0] = nothingDue;
        calendar.load(days);
        assertEquals(State.DELIVERS, sources.of("termine").orElseThrow().state());
    }

    /** The exchange rates are read while the program is still being put together, before anybody knows the bank. */
    @Test void aReaderMayBeginBeforeItsProviderIsKnown() {
        RequestReport rates = Watched.requests(sources, "bank", Watched.EXCHANGE);
        rates.answered(30, Duration.ofSeconds(1));
        rates.failed("Die Bank ist nicht erreichbar.", Duration.ofSeconds(2));
        assertTrue(sources.all().isEmpty() && log.isEmpty());

        List<String> asked = new ArrayList<>();
        sources.add(source("bank", DataSource.Group.RATES), null, () -> asked.add("Zinssätze"));
        assertEquals("liefert nicht: Die Bank ist nicht erreichbar.", sources.of("bank").orElseThrow().text());
        assertEquals(List.of("WARNING Datenquelle Anbieter bank: liefert nicht: Die Bank ist nicht erreichbar."), log);

        // Whoever checks the bank means everything that is read there.
        sources.alsoCheck("bank", () -> {
            asked.add("Wechselkurse");
            rates.answered(30, Duration.ofSeconds(1));
        });
        sources.alsoCheck("bank", () -> {
            throw new IllegalStateException("eine Frage scheitert, die anderen nicht");
        });
        assertEquals(State.DELIVERS, sources.check("bank").orElseThrow().state());
        assertEquals(List.of("Zinssätze", "Wechselkurse"), asked);

        sources.add(source("emittent", DataSource.Group.PRICES), null, null);
        assertTrue(sources.canCheck("bank"));
        assertFalse(sources.canCheck("emittent") || sources.canCheck("unbekannt"));
    }

    @Test void checksRunSideBySideAndNeverTwiceAtOnce() throws Exception {
        CountDownLatch both = new CountDownLatch(2);
        AtomicInteger runs = new AtomicInteger();
        for (String id : List.of("a", "b")) {
            sources.add(source(id, DataSource.Group.NEWS), null, () -> {
                runs.incrementAndGet();
                both.countDown();
                try {
                    assertTrue(both.await(10, java.util.concurrent.TimeUnit.SECONDS), "both have to run at the same time");
                } catch (InterruptedException interrupted) {
                    throw new IllegalStateException(interrupted);
                }
                sources.answered(id, Watched.NEWS, 1, Duration.ZERO);
            });
        }
        sources.check(List.of("a", "b", "unbekannt"), Duration.ofSeconds(20));
        assertEquals(2, runs.get());
        assertEquals("2 von 2 Datenquellen liefern.", sources.summary());
    }

    @Test void theListIsOrderedByWhatASourceIsFor() {
        sources.add(source("termine", DataSource.Group.CALENDAR), null, null);
        sources.add(source("kurse", DataSource.Group.PRICES), null, null);
        sources.add(source("meldungen", DataSource.Group.NEWS), () -> new SourceNeed(SourceNeed.Kind.LOGIN, "nicht angemeldet"), null);
        sources.look();
        assertEquals(List.of("kurse", "meldungen", "termine"), sources.ids());
        String text = SourceTools.describe(sources.all(), ZoneOffset.UTC);
        assertTrue(text.startsWith("0 von 3 Datenquellen liefern."), text);
        assertTrue(text.contains("- Anbieter meldungen [meldungen]: wartet: nicht angemeldet | Schritt für den Nutzer: bei comdirect anmelden"), text);
    }
}
