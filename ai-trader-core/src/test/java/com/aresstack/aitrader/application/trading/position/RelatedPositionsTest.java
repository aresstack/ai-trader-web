package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductWorld;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.application.product.ProductWorld.HOME;
import static com.aresstack.aitrader.application.product.ProductWorld.NOW;
import static com.aresstack.aitrader.application.product.ProductWorld.SHARE;
import static com.aresstack.aitrader.application.product.ProductWorld.WARRANT;
import static com.aresstack.aitrader.application.product.ProductWorld.WARRANT_VENUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the user holds of a security and of everything that moves with it. */
class RelatedPositionsTest {
    private static final AccountId DEPOT = new AccountId("DEMO-DEPOT"), PRACTICE = WatchedWorld.PRACTICE;

    private final WatchedWorld world = new WatchedWorld();
    private final List<RelatedPositions> heard = new ArrayList<>();

    private RelatedPositions around(Instrument security) {
        world.watch.follow(security, heard::add);
        return heard.getLast();
    }

    private static List<String> lines(RelatedPositions related, AccountId chosen) {
        return related.lines(chosen).stream().map(line -> line.title() + ": " + line.detail()).toList();
    }

    private Instrument warrant(String id, String strike) {
        ProductLink like = world.market.links.get("DEMO-W");
        Instrument other = new Instrument(id, "Demo Call " + strike, "", "EUR", "", id.replace("-", ""), null, List.of(), "", "Optionsschein");
        var terms = like.terms().orElseThrow();
        world.market.links.put(id, ProductLink.searching(other).withTerms(new com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms(
                com.aresstack.aitrader.domain.trading.InstrumentRef.of(other), terms.type(), Optional.empty(), "USD", "EUR", new BigDecimal(strike), null, null, terms.ratio(),
                terms.maturity(), null, null, false, false, "", null, "Test", NOW), Optional.empty(), NOW).to(SHARE, Optional.of(HOME)));
        return other;
    }

    @Test void aShareTellsPiecesAndWarrantsOfBothAccountsOneByOne() {
        world.market.holds("DEMO-W", "300", "1.00");
        world.market.holds("DEMO-A", "1500", "80");
        world.share("100");
        RelatedPositions related = around(SHARE);
        assertTrue(related.depot());
        assertEquals("Du hast 1.500 Stück", related.sentence(DEPOT));
        assertEquals(List.of("Call 110,00 $: 300 Stück", "Übungskonto: 10 Stück"), lines(related, DEPOT));
        assertEquals("Du hast im Übungskonto 10 Stück", related.sentence(PRACTICE));
        assertEquals(List.of("Depot: 1.500 Stück", "Call 110,00 $: 300 Stück · Depot"), lines(related, PRACTICE));
    }

    @Test void warrantsAreCountedWhereTheyLie() {
        world.market.holds("DEMO-W", "300", "1.00");
        assertEquals("Du hast einen Schein darauf", around(SHARE).sentence(DEPOT));
        assertEquals("Du hast im Depot einen Schein darauf", heard.getLast().sentence(PRACTICE), "the windows show the practice account");
        assertEquals("Du hast einen Schein darauf", heard.getLast().sentence(null), "no account is chosen yet");

        warrant("DEMO-V", "120");
        world.market.holds("DEMO-V", "50", "0.80");
        assertEquals("Du hast 2 Scheine darauf", heard.getLast().sentence(DEPOT));
        assertEquals(List.of("Call 110,00 $: 300 Stück", "Call 120,00 $: 50 Stück"), lines(heard.getLast(), DEPOT));
    }

    @Test void aWarrantTellsOfItsShareAndOfOthersOnTheSame() {
        Instrument other = warrant("DEMO-V", "120");
        world.market.holds("DEMO-W", "300", "1.00");
        assertEquals("Du hast einen anderen Schein auf dieselbe Aktie", around(other).sentence(DEPOT));
        assertEquals(List.of("Call 110,00 $: 300 Stück"), lines(heard.getLast(), DEPOT));
        world.market.holds("DEMO-A", "100", "80");
        assertEquals("Du hast die Aktie dazu", heard.getLast().sentence(DEPOT));
        assertEquals(List.of("Demo Corp: 100 Stück", "Call 110,00 $: 300 Stück"), lines(heard.getLast(), DEPOT));
        world.market.holds("DEMO-V", "50", "0.80");
        assertEquals("Du hast 50 Stück", heard.getLast().sentence(DEPOT));
        assertEquals(List.of("Demo Corp: 100 Stück", "Call 110,00 $: 300 Stück"), lines(heard.getLast(), DEPOT));
    }

    @Test void whatMovesDifferentlyIsNotAskedFor() {
        world.market.holds("DEMO-X", "7", "10");
        world.market.holds("DEMO-A", "100", "80");
        assertEquals(List.of("DEMO-A"), around(SHARE).held().stream().map(one -> one.position().instrument().id()).toList());
        assertEquals(Set.of("NAS"), world.market.streams.keySet(), "the price of the share, and no other");
    }

    @Test void nothingHeldIsOnlySaidOfADepotThatWasRead() {
        RelatedPositions none = around(SHARE);
        assertEquals("", none.sentence(DEPOT));
        assertTrue(none.lines(DEPOT).isEmpty());
        assertTrue(none.depot());
        world.market.depot = null;
        assertFalse(around(WARRANT).depot());
    }

    @Test void itIsToldAgainWithEveryChangeUntilNobodyListens() {
        world.market.holds("DEMO-W", "300", "1.00");
        Subscription following = world.watch.follow(WARRANT, heard::add);
        assertEquals(1, heard.size());
        assertEquals(new BigDecimal("360.00"), heard.getLast().held().getFirst().position().value());
        world.market.quotes.put("STU", ProductWorld.quote(WARRANT_VENUE, "1.30", "1.32", null, DataQuality.LIVE, NOW));
        world.market.streams.get("STU").accept(world.market.quotes.get("STU"));
        assertEquals(2, heard.size());
        assertEquals(new BigDecimal("390.00"), heard.getLast().held().getFirst().position().value());
        world.market.streams.get("STU").accept(world.market.quotes.get("STU"));
        assertEquals(2, heard.size(), "nothing is different");

        following.close();
        assertTrue(world.market.streams.isEmpty());
        world.market.holds("DEMO-A", "100", "80");
        assertEquals(2, heard.size());
    }

    @Test void anAccountIsCalledAsItsOwnerCallsIt() {
        assertEquals("im Übungskonto 2", held("Übungskonto 2").where());
        assertEquals("im Übungskonto „Scheine“", held("Scheine").where());
        assertEquals("Scheine", held("Scheine").place());
        assertEquals("im Übungskonto", held("").where());
    }

    private static OwnPosition held(String account) {
        return new OwnPosition(PRACTICE, account, SHARE, HOME, BigDecimal.TEN, null, null, "EUR", null, null, null, null, null, null, null, null);
    }
}
