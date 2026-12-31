package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Part;
import com.aresstack.aitrader.domain.MarketScope.Place;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which dates are left when a country, an index or a line of business is chosen. The companies are real ones; their dates are made up. */
class CalendarScopeTest {
    private static final LocalDate DAY = LocalDate.of(2027, 1, 27);
    private static final Instant NOW = Instant.parse("2027-01-25T10:00:00Z");
    private static final String NVIDIA = "US67066G1040", SAP = "DE0007164600", AIRBUS = "NL0000235190", ACCENTURE = "IE00B4BNMY34";
    private static final String DAX = "DE0008469008", NASDAQ = "US6311011026";
    private static final Place JAPAN = Place.country("JP", "Japan"), GERMANY = Place.country("DE", "Deutschland"), USA = Place.country("US", "USA"),
            IRELAND = Place.country("IE", "Irland");
    private static final Branch CHIPS = Branch.of(Sector.TECHNOLOGY, "Halbleiter");

    private final List<MarketEvent> events = new ArrayList<>();
    private final Map<String, String> tickers = Map.of("NVDA", NVIDIA, "NVT", "IE00BDVJJQ56", "FN", "KYG3323L1005");
    private final Map<String, Set<String>> indexes = Map.of(DAX, Set.of(SAP, AIRBUS), NASDAQ, Set.of(NVIDIA, "US5949181045", "US0378331005", ACCENTURE));
    private final CalendarScope scope = new CalendarScope(new CalendarScope.Knowledge(tickers::get, new StockSectors()::find, CalendarScope::shipped,
            index -> indexes.getOrDefault(index, Set.of()), warrants()));

    // ── The dates ───────────────────────────────────────────────

    /** A report as Finviz knows it: by its ticker, with an English industry. */
    private void american(String ticker, String name, String industry) {
        events.add(MarketEvent.earnings(EventSubject.company(ticker, "", name).withClassification("", industry), EventTiming.us(DAY, MarketPhase.AFTER_CLOSE),
                EventStatus.CONFIRMED, EventSource.of("Finviz", NOW)));
    }

    /** A report as comdirect knows it: by its ISIN. */
    private void german(String isin, String name) {
        events.add(MarketEvent.earnings(EventSubject.company("", isin, name), EventTiming.on(DAY, MarketPhase.UNKNOWN, MarketSession.BERLIN),
                EventStatus.CONFIRMED, EventSource.of("comdirect", NOW)));
    }

    private void economic(EventKind kind, String country, String title) {
        events.add(MarketEvent.of(kind, EventSubject.country(country), EventTiming.on(DAY, MarketPhase.UNKNOWN, MarketSession.BERLIN), EventStatus.CONFIRMED,
                EventSource.of("comdirect", NOW)).withDetails(new EventDetails.Economic(title, null, null, null)));
    }

    private List<CalendarItem> items() {
        EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, ZoneId.of("Europe/Berlin")));
        calendar.record(events);
        List<CalendarItem> items = new ArrayList<>(new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(calendar.all()));
        items.sort(CalendarItems.BY_TIME.thenComparing(CalendarItem::title));
        return items;
    }

    private Set<String> left(MarketScope chosen) {
        return scope.narrow(items(), chosen).stream().map(CalendarItem::title).collect(Collectors.toSet());
    }

    private Set<String> left(Place place) {
        return left(MarketScope.ALL.withPlace(place));
    }

    private Set<String> left(Branch branch) {
        return left(MarketScope.ALL.withBranch(branch));
    }

    /** "DE000DEMO109" is a warrant on NVIDIA, "DE000DEMO117" one nobody has looked at yet. */
    private static InstrumentLinks warrants() {
        return new InstrumentLinks() {
            @Override public Link of(Instrument instrument) {
                return new Link(InstrumentLinks.keys(instrument), null, instrument.isin().startsWith("DE000DEMO"), true);
            }

            @Override public EventSubject company(Instrument instrument) {
                return instrument.isin().equals("DE000DEMO109") ? EventSubject.company("NVDA", NVIDIA, "NVIDIA") : InstrumentLinks.super.company(instrument);
            }

            @Override public AutoCloseable onChange(Runnable listener) { return () -> { }; }
        };
    }

    private static OwnValue own(String name, String isin) {
        return new OwnValue(name, Set.of(isin), OwnValue.Relation.WATCHED, "", new Instrument(isin, name, "", "", isin, "", null, List.of()));
    }

    // ── Places ──────────────────────────────────────────────────

    @Test void aCompanyBelongsWhereItIsRunFromAndWhereItsShareIsAtHome() {
        american("NVDA", "NVIDIA Corp", "Semiconductors");
        american("FN", "Fabrinet", "Electronic Components");
        german(SAP, "SAP SE");
        german(AIRBUS, "Airbus SE");
        german(ACCENTURE, "Accenture plc");

        assertEquals(Set.of("NVIDIA", "Fabrinet", "Accenture"), left(USA), "the ISIN of Accenture is Irish, that of Fabrinet from the Caymans");
        assertEquals(Set.of("SAP", "Airbus"), left(GERMANY));
        assertEquals(Set.of("Airbus"), left(Place.country("FR", "Frankreich")), "it is run from Toulouse");
        assertEquals(Set.of("SAP", "Airbus"), left(CalendarScope.named("Europa", "").place()));
        assertEquals(Set.of(), left(IRELAND));
    }

    @Test void whereNobodyHasLookedTheIsinAndTheExchangeDecide() {
        american("NVT", "nVent Electric", "Electrical Equipment & Parts");
        american("ZZZZ", "Demo Unknown Inc", "");

        assertEquals(Set.of("nVent Electric", "Demo Unknown"), left(USA), "traded in New York");
        assertEquals(Set.of("nVent Electric"), left(IRELAND));
    }

    @Test void aDateOfTheEuroAreaConcernsEachOfItsCountries() {
        economic(EventKind.CENTRAL_BANK, "Euroraum", "Zinsentscheid der EZB");
        economic(EventKind.CENTRAL_BANK, "Japan", "Zinsentscheid der Bank of Japan");
        economic(EventKind.POLITICS, "USA und China", "Zollgespräche");
        economic(EventKind.EXCHANGE_HOLIDAY, "Großbritannien", "Bankfeiertag");

        assertEquals(Set.of("Zinsentscheid der EZB"), left(GERMANY));
        assertEquals(Set.of("Zinsentscheid der Bank of Japan"), left(JAPAN));
        assertEquals(Set.of("Zollgespräche"), left(USA));
        assertEquals(Set.of("Zollgespräche"), left(Place.country("CN", "China")));
        assertEquals(2, left(CalendarScope.named("Europa", "").place()).size(), "London is in Europe as well");
    }

    @Test void anIndexTakesInItsCompaniesAndTheFiguresOfItsCountry() {
        american("NVDA", "NVIDIA Corp", "Semiconductors");
        american("ZZZZ", "Demo Unknown Inc", "");
        german(SAP, "SAP SE");
        german("DE0007100000", "Mercedes-Benz Group AG");
        economic(EventKind.CENTRAL_BANK, "Euroraum", "Zinsentscheid der EZB");
        economic(EventKind.CENTRAL_BANK, "USA", "Zinsentscheid der Fed");
        economic(EventKind.POLITICS, "Irland", "Wahl in Irland");

        assertEquals(Set.of("SAP", "Zinsentscheid der EZB"), left(Place.index(DAX, "DAX", Set.of("DE", "NL"))));
        assertEquals(Set.of("NVIDIA", "Zinsentscheid der Fed"), left(Place.index(NASDAQ, "Nasdaq 100", Set.of("US", "IE"))),
                "one Irish seat does not make the index wait for Dublin");
        assertEquals(Set.of("SAP", "Mercedes-Benz", "Zinsentscheid der EZB"), left(Place.index("DE0008467416", "MDAX", Set.of("DE"))),
                "whose members nobody knows: all of its country");
    }

    @Test void aWarrantBelongsWhereItsShareDoes() {
        OwnValue call = own("NVIDIA Call", "DE000DEMO109"), open = own("Rätselhafter Schein", "DE000DEMO117");
        List<CalendarItem> ends = List.of(ProductEnd.of(call.name(), "DE000DEMO109", DAY, call, NOW), ProductEnd.of(open.name(), "DE000DEMO117", DAY, open, NOW));

        assertEquals(List.of("NVIDIA Call"), scope.narrow(ends, MarketScope.ALL.withPlace(USA)).stream().map(CalendarItem::title).toList());
        assertEquals(List.of("NVIDIA Call"), scope.narrow(ends, MarketScope.ALL.withBranch(CHIPS)).stream().map(CalendarItem::title).toList());
        assertEquals(List.of(), scope.narrow(ends, MarketScope.ALL.withPlace(GERMANY)), "every warrant has a German number, that says nothing");
    }

    // ── Lines of business ───────────────────────────────────────

    @Test void aCompanyIsFoundByWhatTheProgramKnowsOrByTheWordsOfTheSource() {
        american("NVDA", "NVIDIA Corp", "");
        american("ZCHP", "Demo Chips Inc", "Semiconductor Equipment & Materials");
        american("ZBNK", "Demo Bancorp", "Banks - Regional");
        american("ZFND", "Demo Income Fund", "Closed-End Fund - Debt");
        german(SAP, "SAP SE");
        economic(EventKind.CENTRAL_BANK, "USA", "Zinsentscheid der Fed");

        assertEquals(Set.of("NVIDIA", "Demo Chips"), left(CHIPS));
        assertEquals(Set.of("NVIDIA", "Demo Chips", "SAP"), left(Branch.of(Sector.TECHNOLOGY)), "a whole sector");
        assertEquals(Set.of("Demo Bancorp"), left(CalendarScope.named("", "Banken und Börsen").branch()));
        assertEquals(Set.of("NVIDIA", "Demo Chips"), left(new MarketScope(USA, CHIPS)));
        assertEquals(Set.of(), left(new MarketScope(GERMANY, CHIPS)));
        assertEquals("Software", items().stream().filter(item -> item.title().equals("SAP")).map(scope::industry).findFirst().orElseThrow());
    }

    // ── What there is to choose ─────────────────────────────────

    @Test void theMenuNamesThePlacesOfTheDatesWithTheirNumber() {
        american("NVDA", "NVIDIA Corp", "Semiconductors");
        american("ZBNK", "Demo Bancorp", "Banks - Regional");
        german(SAP, "SAP SE");
        german(AIRBUS, "Airbus SE");
        economic(EventKind.CENTRAL_BANK, "Euroraum", "Zinsentscheid der EZB");
        economic(EventKind.CENTRAL_BANK, "Japan", "Zinsentscheid der Bank of Japan");

        assertEquals(List.of("USA 2", "Deutschland 3", "Europa 3", "Frankreich 2", "Japan 1"),
                scope.places(items(), item -> true).stream().map(option -> option.name() + " " + option.dates()).toList(), "and not all twenty countries with the euro");
        assertEquals(List.of("USA 2", "Deutschland 2", "Europa 2", "Frankreich 1", "Japan 0"),
                scope.places(items(), CalendarSelection.REPORTS::shows).stream().map(option -> option.name() + " " + option.dates()).toList());
        List<CalendarScope.Option<Branch>> branches = scope.branches(items(), item -> true);
        assertEquals(List.of("Banken und Börsen 1", "Halbleiter 1", "Luftfahrt und Rüstung 1", "Software und Internet 1"),
                branches.stream().filter(option -> option.dates() > 0).map(option -> option.name() + " " + option.dates()).toList());
        assertEquals(CHIPS, branches.stream().filter(option -> option.name().equals("Halbleiter")).findFirst().orElseThrow().value(), "what the other windows call it as well");
        assertEquals(List.of("USA", "Deutschland", "Europa"), scope.places(List.of(), item -> true).stream().map(CalendarScope.Option::name).toList(), "they are always there");
        List<String> all = scope.branches(List.of(), item -> true).stream().map(CalendarScope.Option::name).toList();
        assertEquals("Autos", all.getFirst());
        assertTrue(all.contains("Versicherungen") && !all.contains("Mischkonzerne"), all.toString());
    }

    // ── What has no effect ──────────────────────────────────────

    @Test void aRateDecisionBelongsToNoIndustryAndTheWindowSaysSo() {
        MarketScope chosen = new MarketScope(JAPAN, CHIPS);
        assertEquals(Map.of(Part.BRANCH, "Notenbanken und Konjunktur gelten für alle Branchen."), scope.gaps(chosen, CalendarSelection.ECONOMY));
        assertEquals(MarketScope.ALL.withPlace(JAPAN), CalendarScope.without(chosen, scope.gaps(chosen, CalendarSelection.ECONOMY)));
        assertEquals(Map.of(), scope.gaps(chosen, CalendarSelection.REPORTS));
        assertTrue(scope.gaps(MarketScope.ALL.withPlace(Place.index("XC0000000000", "Demo-Index", Set.of())), CalendarSelection.ALL).get(Part.PLACE)
                .startsWith("Welche Firmen im Index Demo-Index sind"));
    }

    @Test void whetherTheUserOwnsSomethingFromThereIsToldForWarrantsAsWell() {
        List<OwnValue> own = List.of(own("NVIDIA Call", "DE000DEMO109"), own("SAP", SAP));
        assertFalse(scope.owns(MarketScope.ALL.withPlace(JAPAN), own));
        assertTrue(scope.owns(new MarketScope(USA, CHIPS), own), "the warrant is one on a chip maker");
        assertFalse(scope.owns(new MarketScope(GERMANY, CHIPS), own), "from Germany comes the software, from the USA the chips");
        assertTrue(scope.owns(MarketScope.ALL.withPlace(Place.index(DAX, "DAX", Set.of("DE"))), own));
        assertTrue(scope.owns(MarketScope.ALL, List.of()));
    }

    // ── Words ───────────────────────────────────────────────────

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"Japan|aus Japan", "USA|aus den USA", "CH|aus der Schweiz", "Europa|aus Europa", "Euroraum|aus dem Euroraum",
            "Naher Osten|aus „Naher Osten“", "Skandinavien|aus Skandinavien"})
    void aPlaceStandsInASentence(String words, String sentence) {
        assertEquals(sentence, CalendarScope.from(CalendarScope.named(words, "")));
        assertEquals(sentence + " und der Branche Autos", CalendarScope.from(CalendarScope.named(words, "autos")));
    }

    @Test void whatNobodyKnowsIsAnsweredWithWhatThereIs() {
        assertEquals(MarketScope.ALL, CalendarScope.named("", ""));
        assertEquals("aus dem Index DAX", CalendarScope.from(MarketScope.ALL.withPlace(Place.index(DAX, "DAX", Set.of("DE")))));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> CalendarScope.named("Mordor", "")).getMessage().contains("„Mordor“"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> CalendarScope.named("", "Zauberei")).getMessage().contains("Halbleiter"));
    }
}
