package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The search over a broker that names its hits without saying how well they fit. Hits are invented. */
@Timeout(20)
class RankedInstrumentSearchTest {
    private static final String DAX = "DE0008469008";
    private static final Instrument STANDARD_DAX = instrument(DAX, "GERMANY DAX(TR)", "846900", "Index");
    private static final Instrument INDICATION = instrument("DE000GVEDAX4", "DAX", "GVEDAX", "Index");
    private static final Instrument MDAX = instrument("DE0008467416", "GERMANY MDAX(TR)", "846741", "Index");

    private static Instrument instrument(String id, String name, String wkn, String type) {
        return new Instrument(id, name, "", "", "", wkn, BigDecimal.ONE, List.of(), "", type);
    }

    private static Instrument demo(int number, String name, String type) {
        return instrument("DEMO" + number, name, "DEMO0" + number, type);
    }

    /** Answers like the broker: hits in any order, details by number, nothing about how well a hit fits. */
    private static class Broker implements InstrumentSearchPort {
        final Map<String, InstrumentSearchResult> answers = new HashMap<>();
        final Map<String, Instrument> details = new HashMap<>();
        final List<String> searched = Collections.synchronizedList(new ArrayList<>());
        final List<String> resolved = Collections.synchronizedList(new ArrayList<>());

        Broker lists(String text, Instrument... hits) {
            answers.put(text, InstrumentSearchResult.of(List.of(hits)));
            return this;
        }

        Broker knows(Instrument... instruments) {
            for (Instrument instrument : instruments) details.put(instrument.id(), instrument);
            return this;
        }

        @Override public List<Instrument> search(String query) {
            return find(query).instruments();
        }

        @Override public InstrumentSearchResult find(String query) {
            searched.add(query);
            return answers.getOrDefault(query, InstrumentSearchResult.of(List.of()));
        }

        @Override public Optional<Instrument> resolve(String instrumentId) {
            resolved.add(instrumentId);
            return Optional.ofNullable(details.get(instrumentId));
        }
    }

    private static RankedInstrumentSearch over(InstrumentSearchPort broker) {
        return new RankedInstrumentSearch(broker, InstrumentDirectory::bundled);
    }

    private static List<String> names(InstrumentSearchResult result) {
        return result.instruments().stream().map(Instrument::name).toList();
    }

    /** What the search showed on 2026-12-30 for "dax": hits that only contain the letters somewhere, no DAX. */
    private static Instrument[] strangeHits() {
        return new Instrument[]{demo(1, "Wolkenbau N.V.", "Aktie"), demo(2, "Daxor Beispiel Corp.", "Aktie"),
                demo(3, "GERMANY PRIME IG/TRANSPORT SVS", "Index"), demo(4, "Turbo Long DAX 24.100", "Strukturiertes Produkt")};
    }

    @Test
    void theStandardDaxComesFirstAlthoughTheBrokerDoesNotListIt() {
        var broker = new Broker().lists("dax", strangeHits()).knows(STANDARD_DAX, INDICATION, MDAX);
        InstrumentSearchResult result = over(broker).find("dax");
        assertEquals(List.of("GERMANY DAX(TR)", "DAX", "GERMANY MDAX(TR)", "Turbo Long DAX 24.100", "Daxor Beispiel Corp.",
                "GERMANY PRIME IG/TRANSPORT SVS", "Wolkenbau N.V."), names(result));
        assertEquals(7, result.totalHits());
        assertTrue(result.complete());
    }

    @Test
    void theStandardDaxComesFirstWhenTheBrokerListsItLast() {
        List<Instrument> hits = new ArrayList<>(List.of(strangeHits()));
        hits.add(INDICATION);
        hits.add(STANDARD_DAX);
        var broker = new Broker().lists("dax", hits.toArray(Instrument[]::new));
        InstrumentSearchResult result = over(broker).find("dax");
        assertEquals(List.of("GERMANY DAX(TR)", "DAX"), names(result).subList(0, 2));
        assertEquals(6, result.totalHits(), "nothing is counted twice");
        assertEquals("Wolkenbau N.V.", names(result).getLast(), "a hit without anything in common comes last");
    }

    @Test
    void aHitWithoutDetailsIsReplacedByTheDirectAnswer() {
        var broker = new Broker().knows(STANDARD_DAX);
        broker.answers.put("dax", new InstrumentSearchResult(List.of(strangeHits()), 6, List.of(DAX, "DEMO9"), 0));
        InstrumentSearchResult result = over(broker).find("dax");
        assertEquals("GERMANY DAX(TR)", names(result).getFirst());
        assertEquals(List.of("DEMO9"), result.unresolvedIds());
        assertEquals(6, result.totalHits());
    }

    @Test
    void aNumberTheBrokerFindsNeedsNothingElse() {
        var broker = new Broker().lists("846900", STANDARD_DAX).lists(DAX, STANDARD_DAX);
        assertEquals(List.of(STANDARD_DAX), over(broker).search("846900"));
        assertEquals(List.of(STANDARD_DAX), over(broker).search("WKN 846900"));
        assertEquals(List.of(STANDARD_DAX), over(broker).search("de 0008 4690 08"));
        assertEquals(List.of("846900", "846900", DAX), broker.searched);
        assertEquals(List.of(), broker.resolved);
    }

    @Test
    void aNumberTheBrokerDoesNotFindIsAskedForDirectly() {
        var broker = new Broker().knows(STANDARD_DAX, instrument("DE000DEMO015", "Beispiel AG", "DEMO01", "Aktie"));
        assertEquals(List.of(STANDARD_DAX), over(broker).search("846900"));
        assertEquals(List.of(STANDARD_DAX), over(broker).search(DAX));
        assertEquals(List.of("Beispiel AG"), names(over(broker).find("DE000DEMO015")), "an ISIN the directory does not know");
    }

    @Test
    void aShortNameInTheShapeOfAWknIsStillAName() {
        var broker = new Broker().lists("mdax50", demo(1, "Wolkenbau N.V.", "Aktie")).knows(MDAX);
        assertEquals(List.of("GERMANY MDAX(TR)", "Wolkenbau N.V."), names(over(broker).find("mdax50")));
        assertEquals(List.of("mdax50"), broker.searched, "the broker is asked once");
    }

    @Test
    void whatTheBrokerDoesNotKnowIsNotShownAndNotAskedForAgain() {
        var broker = new Broker().lists("volkswagen", demo(1, "Volkswagen Beispiel AG", "Aktie"));
        var search = over(broker);
        assertEquals(List.of("Volkswagen Beispiel AG"), names(search.find("volkswagen")));
        int asked = broker.resolved.size();
        assertTrue(asked > 0);
        search.find("volkswagen");
        assertEquals(asked, broker.resolved.size());
    }

    @Test
    void aFailedDirectRequestIsMadeASecondTime() {
        var broker = new Broker() {
            @Override public Optional<Instrument> resolve(String instrumentId) {
                boolean first = !resolved.contains(instrumentId);
                super.resolve(instrumentId);
                if (first) throw new IllegalStateException("TBMX-Abonnement vom Server abgelehnt.");
                return super.resolve(instrumentId);
            }
        };
        broker.lists("dax", strangeHits()).knows(STANDARD_DAX);
        assertEquals("GERMANY DAX(TR)", names(over(broker).find("dax")).getFirst());
    }

    @Test
    void aSlowDirectAnswerDoesNotHoldUpTheHitsAndIsUsedNextTime() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch answered = new CountDownLatch(1);
        var broker = new Broker() {
            @Override public Optional<Instrument> resolve(String instrumentId) {
                if (!instrumentId.equals(DAX)) return Optional.empty();
                try {
                    assertTrue(release.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    throw new AssertionError("A request to the broker must never be interrupted.", interrupted);
                }
                details.put(DAX, STANDARD_DAX);
                answered.countDown();
                return Optional.of(STANDARD_DAX);
            }
        };
        broker.lists("dax", strangeHits());
        var search = new RankedInstrumentSearch(broker, InstrumentDirectory.bundled(), Duration.ofMillis(50));
        assertEquals("Turbo Long DAX 24.100", names(search.find("dax")).getFirst());
        release.countDown();
        assertTrue(answered.await(10, TimeUnit.SECONDS));
        assertEquals("GERMANY DAX(TR)", names(new RankedInstrumentSearch(broker, InstrumentDirectory.bundled(), Duration.ofSeconds(10))
                .find("dax")).getFirst());
    }

    @Test
    void searchesAtTheSameTimeShareOneRequest() throws Exception {
        CountDownLatch first = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var broker = new Broker() {
            @Override public Optional<Instrument> resolve(String instrumentId) {
                resolved.add(instrumentId);
                first.countDown();
                try {
                    assertTrue(release.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    throw new AssertionError(interrupted);
                }
                return Optional.of(MDAX);
            }
        };
        var search = new RankedInstrumentSearch(broker, InstrumentDirectory.of(InstrumentDirectory.parse(
                List.of("DE0008467416\tIndex\t93\tMDAX\t"))), Duration.ofSeconds(10));
        var one = CompletableFuture.supplyAsync(() -> names(search.find("mdax")));
        assertTrue(first.await(10, TimeUnit.SECONDS));
        var two = CompletableFuture.supplyAsync(() -> names(search.find("mda")));
        while (broker.searched.size() < 2) Thread.onSpinWait();
        release.countDown();
        assertEquals(List.of("GERMANY MDAX(TR)"), one.get(10, TimeUnit.SECONDS));
        assertEquals(List.of("GERMANY MDAX(TR)"), two.get(10, TimeUnit.SECONDS));
    }

    @Test
    void knownInstrumentsAppearEvenWhenTheTextSearchFails() {
        IllegalStateException failure = new IllegalStateException("Es gibt Treffer, aber der Broker liefert keine Angaben dazu.");
        var broker = new Broker() {
            @Override public InstrumentSearchResult find(String query) {
                throw failure;
            }
        };
        broker.knows(STANDARD_DAX);
        assertEquals(List.of("GERMANY DAX(TR)"), names(over(broker).find("dax")));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> over(broker).find("wolkenbau")));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> over(broker).find("DEMO01")));
    }

    @Test
    void aWordThatIsNoNameIsLeftOutWhenNothingIsFound() {
        var broker = new Broker().lists("wolkenbau", demo(1, "Wolkenbau N.V.", "Aktie"));
        assertEquals(List.of("Wolkenbau N.V."), names(over(broker).find("Wolkenbau Aktie")));
        assertEquals(List.of("Wolkenbau Aktie", "wolkenbau"), broker.searched);
    }

    @Test
    void whatIsCalledLikeTheTextComesBeforeWhatOnlyContainsIt() {
        Instrument named = demo(1, "Wolkenbau AG", "Aktie");
        Instrument begins = demo(2, "Wolkenbaustoffe SE", "Aktie");
        Instrument contains = demo(3, "Himmel & Wolkenbau Gruppe", "Aktie");
        Instrument inside = demo(4, "Grosswolkenbau", "Aktie");
        Instrument certificate = demo(5, "Wolkenbau", "Strukturiertes Produkt");
        Instrument bond = demo(6, "Wolkenbau", "Anleihe");
        Instrument misspelt = demo(7, "Wolkenbao", "Aktie");
        Instrument other = demo(8, "Nebel", "Aktie");
        var broker = new Broker().lists("wolkenbau", other, misspelt, inside, certificate, bond, contains, begins, named);
        assertEquals(List.of(named, contains, bond, certificate, begins, inside, misspelt, other),
                new RankedInstrumentSearch(broker, InstrumentDirectory::empty).search("wolkenbau"));
        assertEquals(List.of(), broker.resolved, "without a directory nothing is asked for besides the search");
    }

    @Test
    void equallyGoodHitsKeepTheOrderOfTheBroker() {
        Instrument first = demo(1, "Nebel Nord", "Aktie");
        Instrument second = demo(2, "Nebel Ost", "Aktie");
        Instrument third = demo(3, "Nebel West", "Aktie");
        var broker = new Broker().lists("nebel", second, first, third);
        assertEquals(List.of(second, first, third), over(broker).search("nebel"));
    }

    @Test
    void theTickerCountsToo() {
        Instrument named = demo(1, "Nebula Something", "Aktie");
        Instrument ticker = new Instrument("DEMO2", "Wolkenbau AG", "", "", "", "DEMO02", BigDecimal.ONE, List.of(), "NEB", "Aktie");
        assertEquals(List.of(ticker, named), new RankedInstrumentSearch(new Broker().lists("neb", named, ticker),
                InstrumentDirectory::empty).search("neb"));
    }

    @Test
    void withoutTheListTheBrokersHitsAreStillThere() {
        var search = new RankedInstrumentSearch(new Broker().lists("daxor", strangeHits()), () -> {
            throw new IllegalStateException("damaged");
        });
        assertEquals("Daxor Beispiel Corp.", names(search.find("daxor")).getFirst());
        assertEquals(Optional.of("DAX"), search.commonName(STANDARD_DAX), "indexes have a list of their own");
        assertEquals(Optional.empty(), search.commonName(instrument("US0378331005", "APPLE INC.", "", "Aktie")));
    }

    @Test
    void knowsWhenATextLeavesNoDoubt() {
        var search = over(new Broker());
        for (String text : List.of("dax", "DAX", " Dax ", "DAX 40", "dax index", "846900", "WKN 846900", "DE0008469008", "GERMANY DAX")) {
            assertTrue(search.means(text, STANDARD_DAX), text);
        }
        for (String text : List.of("da", "dax 4", "mdax", "germany", "", "  ")) assertFalse(search.means(text, STANDARD_DAX), text);
        assertFalse(search.means("dax", INDICATION), "the index is better known by this name");
        assertTrue(search.means("DAX Indikation", INDICATION));
        assertTrue(search.means("mdax", MDAX));

        Instrument siemens = instrument("DE0007236101", "SIEMENS AG NA O.N.", "723610", "Aktie");
        assertTrue(search.means("Siemens", siemens));
        assertTrue(search.means("siemens ag", siemens));
        Instrument common = instrument("DE000PAG9113", "DR.ING.H.C.F.PORSCHE VZ", "PAG911", "Aktie");
        assertFalse(search.means("porsche", common), "the holding is just as well known by this name");
        assertTrue(search.means("P911", common));
        assertFalse(search.means("wolkenbau", demo(1, "Wolkenbau N.V.", "Aktie")), "nothing is known about it");
        assertTrue(search.means("demo01", demo(1, "Wolkenbau N.V.", "Aktie")));
    }

    @Test
    void anEmptyTextIsLeftToTheBroker() {
        var broker = new Broker();
        assertEquals(List.of(), over(broker).search("  "));
        assertEquals(List.of("  "), broker.searched);
        assertEquals(List.of(), broker.resolved);
    }

    @Test
    void namesInstrumentsTheWayPeopleDo() {
        var search = over(new Broker());
        assertEquals(Optional.of("DAX"), search.commonName(STANDARD_DAX), "as in the list of all indexes");
        assertEquals(Optional.of("Apple"), search.commonName(new Instrument("DEMO1", "APPLE INC.", "", "", "US0378331005", "",
                BigDecimal.ONE, List.of())));
        assertEquals(Optional.empty(), search.commonName(demo(1, "Wolkenbau N.V.", "Aktie")));
        assertEquals(Optional.empty(), search.commonName(demo(1, "WOLKENBAU CALL 12/26", "Optionsschein")), "only the name of a listed company is written anew");
    }

    @Test
    void aCompanyThatIsOnlyListedIsNamedInReadableLetters() {
        var search = new RankedInstrumentSearch(new Broker(), () -> InstrumentDirectory.of(List.of(new KnownInstrument("XX000DEMO018", "Aktie", 34, "WOLKENBAU THERAP. DL-,01", List.of()))));
        assertEquals(Optional.of("Wolkenbau Therap."), search.commonName(instrument("XX000DEMO018", "WOLKENBAU THERAP. DL-,01", "", "Aktie")));
    }

    /** "Every index that is in the list of the market overview has its name from there": no window calls it differently. */
    @Test
    void everyIndexOfTheGuideHasOneName() {
        var search = over(new Broker());
        for (var about : com.aresstack.aitrader.application.indexes.IndexGuide.bundled().all()) {
            assertEquals(Optional.of(about.name()), search.commonName(instrument(about.isin(), "INDEX", "", "Index")), about.isin());
        }
    }
}
