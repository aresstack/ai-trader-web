package com.aresstack.aitrader.application.ideas.depots;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.ideas.IdeaFacts;
import com.aresstack.aitrader.application.ideas.IdeaFixtures;
import com.aresstack.aitrader.application.ideas.TypicalProducts;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome.State;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ProductOutcome;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.bar;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.reason;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DepotReplayTest {
    /** A Monday. */
    private static final LocalDate MONDAY = LocalDate.of(2026, 1, 5);
    private static final IdeaReason CHART = reason("ruecksetzer", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend.", 30);
    private static final IdeaReason NEWS = reason("nachrichten", ReasonOrigin.NEWS, "Ein Förderprogramm hilft.", 10);
    private static final IdeaReason COMPANY = reason("unternehmen", ReasonOrigin.COMPANY, "Der Gewinn wächst.", 12);
    private static final TrackRecord PROVEN = new TrackRecord(214, 90, 110, 1.4, 0.3, 0.2, 0, 60, MONDAY.minusYears(4), MONDAY.minusDays(30), "Rücksetzer");

    private final IdeaFixtures.Markets markets = new IdeaFixtures.Markets();

    // ---- making a book

    /** An idea to buy at 100 with the stop at 95 and the target at 112, written down at noon. */
    private static TradeIdea idea(String id, IdeaSecurity share, LocalDate day, String author, TrackRecord record, List<IdeaProduct> products, IdeaReason... reasons) {
        return new TradeIdea(id, share, Horizon.WEEKS, day.atTime(LocalTime.NOON).toInstant(ZoneOffset.UTC), day.minusDays(day.equals(MONDAY) ? 3 : 1), d(100),
                PriceLevels.of(100, 95, 112), "", List.of(reasons), List.of(), "", List.of(), record, List.of("ruecksetzer"), author, List.of(), List.of(), products);
    }

    private static TradeIdea idea(String letter, LocalDate day, IdeaReason... reasons) {
        return idea("idee-" + letter + "-" + day, share(letter, "Technik"), day, TradeIdea.RULES, null, List.of(), reasons);
    }

    private static IdeaEntry open(TradeIdea idea) {
        return IdeaEntry.open(idea);
    }

    private static IdeaEntry ended(TradeIdea idea, State state, LocalDate day, double percent) {
        return open(idea).with(new IdeaOutcome(state, day, d(100 + percent), percent, percent - 0.5, null, 5));
    }

    private AdvisorDepots replay(List<IdeaEntry> book) {
        return DepotReplay.of(book, markets, IdeaFacts.none(), Product.WARRANT, ZoneOffset.UTC);
    }

    private static AdvisorDepot of(AdvisorDepots all, String advisor) {
        return all.of(advisor).orElseThrow();
    }

    private static List<String> names(AdvisorDepot depot) {
        return depot.trades().stream().map(trade -> trade.security().name()).sorted().toList();
    }

    // ---- what they buy

    @Test void eachBuysWhatSpeaksToItsOwnFieldAndSaysWhy() {
        TradeIdea measured = idea("gemessen", share("D", "Technik"), MONDAY, TradeIdea.RULES, PROVEN, List.of(), reason("ruecksetzer", ReasonOrigin.CHART, "Gemessen.", 25));
        AdvisorDepots all = replay(List.of(open(idea("A", MONDAY, CHART)), open(idea("B", MONDAY, reason("x", ReasonOrigin.CHART, "Ausbruch.", 20), NEWS)),
                open(idea("C", MONDAY, reason("x", ReasonOrigin.CHART, "Ausbruch.", 20), COMPANY)), open(measured)));

        assertEquals(List.of("Demo A AG", "Demo D AG"), names(of(all, Advisor.TRADE)), "the two strongest charts");
        assertEquals(List.of("Demo B AG"), names(of(all, Advisor.POLITICS)));
        assertEquals(List.of("Demo C AG", "Demo D AG"), names(of(all, Advisor.RESEARCH)));
        assertEquals("Ein Förderprogramm hilft.", of(all, Advisor.POLITICS).trades().getFirst().why().text());
        List<String> why = of(all, Advisor.RESEARCH).trades().stream().map(trade -> trade.why().text()).toList();
        assertTrue(why.contains("Der Gewinn wächst."), why.toString());
        assertTrue(why.contains("Dieselbe Regel brachte an alten Kursen in 214 Fällen im Mittel +1,4 % nach Kosten."), why.toString());
        for (AdvisorDepot depot : all.depots()) assertEquals(1, all.place(depot), "nobody is ahead before anything has moved");
        assertTrue(DepotText.says(all, of(all, Advisor.TRADE)).startsWith("Ich liege gleichauf vorn: Aus 10.000 € sind 9.980 € geworden."), DepotText.says(all, of(all, Advisor.TRADE)));
    }

    @Test void anAdvisorBuysItsOwnProposalBeforeAllOthers() {
        TradeIdea own = idea("eigene", share("E", "Technik"), MONDAY, Advisor.TRADE, null, List.of(), reason("berater", ReasonOrigin.SECTOR, "Die Branche zieht an.", 5));
        AdvisorDepots all = replay(List.of(open(idea("A", MONDAY, CHART)), open(idea("B", MONDAY, CHART)), open(own)));
        AdvisorDepot depot = of(all, Advisor.TRADE);
        assertTrue(names(depot).contains("Demo E AG"), names(depot).toString());
        assertEquals("Die Branche zieht an.", depot.trades().stream().filter(trade -> trade.entry().idea().equals(own)).findFirst().orElseThrow().why().text());
    }

    @Test void moneyAndPlacesAreLimitedAndTheSameForAll() {
        List<IdeaEntry> book = new ArrayList<>();
        String letters = "ABCDEFGHJKLM";
        for (int i = 0; i < letters.length(); i++) book.add(open(idea(letters.substring(i, i + 1), MONDAY.plusDays(i / 3), CHART, NEWS, COMPANY)));
        AdvisorDepots all = replay(book);
        for (AdvisorDepot depot : all.depots()) {
            // Six pieces of news on four days: two a day, then the money or the places are used up.
            assertTrue(depot.trades().size() >= 4 && depot.trades().size() <= DepotReplay.PLACES, depot.toString());
            assertTrue(depot.cash() >= 0, "nobody borrows: " + depot.cash());
            for (LocalDate day = MONDAY; day.isBefore(MONDAY.plusDays(5)); day = day.plusDays(1)) {
                LocalDate that = day;
                assertTrue(depot.trades().stream().filter(trade -> trade.bought().equals(that)).count() <= DepotReplay.A_DAY, "too much on " + day);
            }
            for (DepotTrade trade : depot.trades()) {
                assertTrue(trade.pieces() == 20 || trade.pieces() == 19 && depot.cash() < 100, "a fifth of the money, not the 36 pieces the stop would allow: " + trade.pieces());
                assertEquals(trade.pieces() * 100 + 9.90, trade.paid(), 1e-6);
            }
        }
    }

    @Test void aPlaceIsFreeTheDayAfterTheSaleAndTheSameShareIsNotBoughtTwice() {
        List<IdeaEntry> book = new ArrayList<>();
        book.add(ended(idea("A", MONDAY, CHART), State.STOP, MONDAY.plusDays(7), -5));
        for (String letter : List.of("B", "C", "D")) book.add(open(idea(letter, MONDAY.plusDays(book.size() / 2), CHART)));
        // Held already: it cannot be had a second time, whoever wrote it down.
        book.add(open(idea("noch-einmal", share("B", "Technik"), MONDAY.plusDays(3), TradeIdea.RULES, null, List.of(), CHART)));
        // Five purchases of 2,010 € are more than 10,000 €, so the fifth is a little smaller.
        book.add(open(idea("E", MONDAY.plusDays(4), CHART)));
        book.add(open(idea("F", MONDAY.plusDays(7), CHART)));
        book.add(open(idea("G", MONDAY.plusDays(8), CHART)));
        AdvisorDepot depot = of(replay(book), Advisor.TRADE);
        assertEquals(List.of("Demo A AG", "Demo B AG", "Demo C AG", "Demo D AG", "Demo E AG", "Demo G AG"), names(depot));
        assertEquals(19, depot.trades().stream().filter(trade -> trade.security().name().equals("Demo E AG")).findFirst().orElseThrow().pieces());
        assertEquals(1, depot.sold().size());
        assertEquals(20 * 95 - 9.90 - 2009.90, depot.sold().getFirst().result(), 1e-6);
        assertEquals("Demo A AG", depot.worst().orElseThrow().security().name());
    }

    @Test void whatComesLaterChangesNoEarlierPurchase() {
        Random random = new Random(7);
        List<IdeaEntry> whole = new ArrayList<>();
        ReasonOrigin[] origins = {ReasonOrigin.CHART, ReasonOrigin.NEWS, ReasonOrigin.COMPANY, ReasonOrigin.SECTOR};
        for (int i = 0; i < 160; i++) {
            LocalDate day = MONDAY.plusDays(i / 2);
            IdeaReason[] reasons = {reason("x", origins[random.nextInt(4)], "Grund eins.", 5 + random.nextInt(30)), reason("y", origins[random.nextInt(4)], "Grund zwei.", 5 + random.nextInt(30))};
            TradeIdea idea = idea("nr-" + i, share("ABCDEFGHJKLMNPQRSTUVWXYZ".substring(i % 23, i % 23 + 1), "Technik"), day, TradeIdea.RULES, null, List.of(), reasons);
            boolean won = random.nextBoolean();
            whole.add(ended(idea, won ? State.TARGET : State.STOP, day.plusDays(1 + random.nextInt(25)), won ? 12 : -5));
        }
        AdvisorDepots later = replay(whole);
        LocalDate then = MONDAY.plusDays(40);
        List<IdeaEntry> known = whole.stream().filter(entry -> !entry.idea().createdAt().isAfter(then.atTime(LocalTime.NOON).toInstant(ZoneOffset.UTC)))
                .map(entry -> entry.outcome().day().isAfter(then) ? open(entry.idea()).with(new IdeaOutcome(State.OPEN, then, d(101), 1, 0.5, null, 3)) : entry).toList();
        AdvisorDepots earlier = replay(known);
        for (DepotStyle style : DepotStyle.all()) {
            List<String> before = of(earlier, style.advisor()).trades().stream().map(DepotReplayTest::purchase).sorted().toList();
            List<String> after = of(later, style.advisor()).trades().stream().filter(trade -> !trade.bought().isAfter(then)).map(DepotReplayTest::purchase).sorted().toList();
            assertTrue(before.size() > 5, before.toString());
            assertEquals(before, after, style.advisor());
        }
    }

    private static String purchase(DepotTrade trade) {
        return trade.entry().idea().id() + " " + trade.bought() + " " + trade.pieces() + " " + trade.why().text();
    }

    // ---- what it was worth

    @Test void theCourseFollowsThePricesAndEndsWhereTheBookEnds() {
        IdeaSecurity share = share("A", "Technik");
        List<DailyBar> bars = new ArrayList<>(IdeaFixtures.flat(MONDAY.minusDays(3), 5, 100));
        double[] closes = {101, 104, 98, 109, 112};
        for (int i = 0; i < closes.length; i++) bars.add(bar(MONDAY.plusDays(i), closes[i], closes[i] + 1, closes[i] - 1, closes[i]));
        markets.with(share, bars);
        markets.index = List.of(bar(MONDAY.minusDays(3), 50, 50, 50, 50), bar(MONDAY.plusDays(4), 51, 51, 51, 51));
        AdvisorDepots all = replay(List.of(ended(idea("A", MONDAY, CHART), State.TARGET, MONDAY.plusDays(4), 12)));
        AdvisorDepot depot = of(all, Advisor.TRADE);
        assertEquals(List.of(new DepotPoint(MONDAY, 10_000), new DepotPoint(MONDAY.plusDays(1), 10_000 + 20 * 4 - 9.90), new DepotPoint(MONDAY.plusDays(2), 10_000 - 20 * 2 - 9.90),
                new DepotPoint(MONDAY.plusDays(3), 10_000 + 20 * 9 - 9.90), new DepotPoint(MONDAY.plusDays(4), depot.value())), rounded(depot.course(), depot.value()));
        assertEquals(10_000 + 20 * 12 - 9.90 - 4.90 - 2240 * 0.0025, depot.value(), 0.006);
        assertEquals(2.0, all.marketPercent().orElseThrow(), 1e-9);
        assertEquals(1, all.place(depot));
        assertEquals(0, all.place(of(all, Advisor.POLITICS)), "who has bought nothing has no place");
        assertEquals("Aus 10.000 € sind 10.220 € geworden. Am meisten brachte Demo A AG (+220 €).", DepotText.says(all, depot));
        assertEquals("Ich habe noch nichts gekauft. Ich kaufe, wo Nachrichten, Politik oder die ganze Branche Rückenwind geben.", DepotText.says(all, of(all, Advisor.POLITICS)));
    }

    /** The last point carries the exact value of the depot, the others are easier to read without the tail of a double. */
    private static List<DepotPoint> rounded(List<DepotPoint> course, double value) {
        return course.stream().map(point -> Math.abs(point.value() - value) < 1e-6 ? new DepotPoint(point.day(), value)
                : new DepotPoint(point.day(), Math.round(point.value() * 100) / 100.0)).toList();
    }

    @Test void aWarrantIsBoughtAtItsPriceAndSoldForWhatTheBookSays() {
        IdeaSecurity share = share("A", "Technik");
        IdeaProduct call = TypicalProducts.of(Product.WARRANT, new TypicalProducts.Need(PriceLevels.of(100, 95, 112), "EUR", MONDAY, MONDAY.plusDays(42), 0.35, 1.0, 0.02)).orElseThrow();
        TradeIdea idea = idea("mit-schein", share, MONDAY, TradeIdea.RULES, null, List.of(call), CHART);
        List<DailyBar> bars = new ArrayList<>(IdeaFixtures.flat(MONDAY.minusDays(3), 5, 100));
        for (int i = 0; i < 5; i++) bars.add(bar(MONDAY.plusDays(i), 100 + 2 * i, 101 + 2 * i, 99 + 2 * i, 100 + 2 * i));
        markets.with(share, bars);
        // The rate has changed meanwhile, so the book knows a little more than the price of the share alone tells.
        double brought = call.sale(108, MONDAY.plusDays(4), null) * 1.02;
        IdeaOutcome outcome = new IdeaOutcome(State.OPEN, MONDAY.plusDays(4), d(108), 8, 7.5, null, 4,
                List.of(new ProductOutcome(Product.WARRANT, "", brought, (brought / call.price() - 1) * 100)));
        AdvisorDepot depot = of(replay(List.of(open(idea).with(outcome))), Advisor.TRADE);
        DepotTrade trade = depot.trades().getFirst();
        assertEquals(Product.WARRANT, trade.kind());
        assertEquals(call.price(), trade.price(), 1e-9);
        assertTrue(trade.pieces() * (call.price() - call.atStop()) <= DepotReplay.LOSS, "no more than 200 € are lost at the stop");
        assertTrue(trade.pieces() * call.price() <= 2000);
        assertEquals(trade.pieces() * brought, trade.worth(), 1e-6);
        assertEquals(depot.value(), depot.course().getLast().value(), 1e-6);
        for (int i = 1; i < depot.course().size(); i++) assertTrue(depot.course().get(i).value() > depot.course().get(i - 1).value() - 25, "no jump: " + depot.course());
    }

    @Test void whoLeadsSaysSoAndWhoBoughtNothingComesLast() {
        AdvisorDepots all = replay(List.of(ended(idea("A", MONDAY, NEWS), State.TARGET, MONDAY.plusDays(4), 12), ended(idea("B", MONDAY, CHART), State.STOP, MONDAY.plusDays(3), -5)));
        assertEquals(List.of(Advisor.POLITICS, Advisor.TRADE, Advisor.RESEARCH), all.depots().stream().map(AdvisorDepot::advisor).toList());
        assertEquals("Ich liege vorn: Aus 10.000 € sind 10.220 € geworden. Am meisten brachte Demo A AG (+220 €). Das Blatt kann sich aber wenden, wie in jeder Verhandlung.",
                DepotText.says(all, all.depots().get(0)));
        assertEquals("Ich liege auf Platz 2: Aus 10.000 € sind 9.880 € geworden. Am meisten kostete Demo B AG (−120 €). Verluste gehören dazu, solange der Stopp hält.",
                DepotText.says(all, all.depots().get(1)));
        assertEquals("Keine Position, 1 Verkauf, 0 mit Gewinn", DepotText.counts(all.depots().get(1)));
    }

    @Test void whatWasBoughtTodayIsInTheCourseThoughThePricesAreOlder() {
        IdeaSecurity share = share("A", "Technik");
        markets.with(share, IdeaFixtures.flat(MONDAY.minusDays(3), 5, 100));
        // Written down on Monday; the book still knows it with the close of the Friday before.
        AdvisorDepots all = replay(List.of(ended(idea("Z", MONDAY.minusDays(10), NEWS), State.STOP, MONDAY.minusDays(4), -5), open(idea("A", MONDAY, CHART))));
        AdvisorDepot depot = of(all, Advisor.TRADE);
        assertEquals(new DepotPoint(MONDAY, depot.value()), depot.course().getLast(), "the line ends where the figure above it stands");
        assertEquals(10_000 - 9.90, depot.value(), 1e-6, "the fee is paid");
        assertEquals(MONDAY, of(all, Advisor.RESEARCH).course().getLast().day(), "all lines end on the same day");
    }

    // ---- what they say

    @Test void theSamePurchaseOfSeveralIsOneDealAndTheNewestComesFirst() {
        TradeIdea both = idea("A", MONDAY, CHART, NEWS), later = idea("B", MONDAY.plusDays(2), CHART), sold = idea("C", MONDAY, NEWS);
        AdvisorDepots all = replay(List.of(open(both), open(later), ended(sold, State.TARGET, MONDAY.plusDays(4), 12)));
        List<List<DepotTrade>> deals = all.deals();
        assertEquals(List.of(sold, later, both), deals.stream().map(trades -> trades.getFirst().entry().idea()).toList(), "the sale of Friday, then the purchase of Wednesday");
        assertEquals(List.of(Advisor.POLITICS, Advisor.TRADE), deals.getLast().stream().map(DepotTrade::advisor).toList(), "both who bought it, the one in the lead first");
        assertEquals("Platz 1 von 2", DepotText.place(all, of(all, Advisor.POLITICS)));
        assertEquals("Platz 2 von 2", DepotText.place(all, of(all, Advisor.TRADE)));
        assertEquals("", DepotText.place(all, of(all, Advisor.RESEARCH)), "who has bought nothing has no place");
    }

    @Test void everyPurchaseIsToldInTheWordsOfWhoMadeIt() {
        TradeIdea own = idea("eigene", share("E", "Technik"), MONDAY, Advisor.TRADE, null, List.of(), reason("berater", ReasonOrigin.SECTOR, "Die Branche zieht an", 5));
        AdvisorDepots all = replay(List.of(open(own).with(new IdeaOutcome(State.OPEN, MONDAY.plusDays(2), d(103), 3, 2.5, null, 2)),
                ended(idea("A", MONDAY, NEWS), State.STOP, MONDAY.plusDays(3), -5)));
        DepotTrade held = of(all, Advisor.TRADE).trades().getFirst(), lost = of(all, Advisor.POLITICS).sold().getFirst();
        LocalDate thursday = MONDAY.plusDays(3);
        assertEquals("Am 5. Januar habe ich 20 Aktien zu 100,00 € gekauft. Die Idee war von mir: Die Branche zieht an. Bisher sind das +50 €.", plain(DepotText.tells(held, thursday)));
        assertEquals("gekauft am 5. Januar", DepotText.standing(held, thursday));
        assertEquals("heute gekauft", DepotText.standing(held, MONDAY));
        assertEquals("Am 5. Januar habe ich 20 Aktien zu 100,00 € gekauft. Mein Grund: Ein Förderprogramm hilft. Stopp erreicht nach 5 Handelstagen, das kostete mich 120 €.",
                plain(DepotText.tells(lost, thursday)));
        DepotTrade fresh = of(replay(List.of(open(idea("B", MONDAY, CHART)))), Advisor.TRADE).trades().getFirst();
        assertEquals("Heute habe ich 20 Aktien zu 100,00 € gekauft. Mein Grund: Rücksetzer im Aufwärtstrend.", plain(DepotText.tells(fresh, MONDAY)), "nothing has come of it yet");
    }

    private static String plain(String text) {
        return text.replace('\u00a0', ' ');
    }

    @Test void anEmptyBookLeavesEverybodyWithTheirMoney() {
        AdvisorDepots all = replay(List.of());
        assertEquals(3, all.depots().size());
        assertTrue(all.depots().stream().allMatch(depot -> depot.value() == AdvisorDepots.START && depot.trades().isEmpty()));
        assertTrue(all.depots().stream().allMatch(depot -> all.place(depot) == 0) && !all.contest());
        assertEquals("Noch kein Kauf", DepotText.counts(all.depots().getFirst()));
        assertEquals(List.of(), all.deals());
    }
}
