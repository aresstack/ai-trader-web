package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.research.finder.Lineup.Place;
import demo.ui.fx.research.finder.Lineup.Why;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which products stand beside each other, in which order and colour. */
class LineupTest {
    private static final List<DerivativeTerms> SUGGESTIONS = List.of(terms("DEMOS1"), terms("DEMOS2"), terms("DEMOS3"), terms("DEMOS4"));

    private static DerivativeTerms terms(String wkn) {
        LocalDate end = LocalDate.parse("2026-09-18");
        return new DerivativeTerms(InstrumentRef.ofWkn(wkn, ""), ProductType.CLASSIC_CALL, Optional.empty(), "EUR", "EUR", new BigDecimal("100"), null, null, new BigDecimal("0.1"), end, end, null,
                false, false, "Demo Emittent", Set.of(), "Test", Instant.parse("2026-03-02T09:30:00Z"));
    }

    private static Place own(String wkn, int slot, Why why) {
        return new Place(terms(wkn), slot, why);
    }

    private static String line(List<Place> own, Set<String> away, Map<String, Integer> before) {
        return String.join(" ", Lineup.of(own, SUGGESTIONS, away, before).stream().map(place -> place.key() + ":" + place.slot()).toList());
    }

    @Test
    void suggestionsLeaveAChoiceToWhoeverHasChosenLittle() {
        assertEquals("DEMOS1:0 DEMOS2:1 DEMOS3:2", line(List.of(), Set.of(), Map.of()));
        assertEquals("DEMOA1:2 DEMOS1:0 DEMOS2:1", line(List.of(own("DEMOA1", 2, Why.LOOKED)), Set.of(), Map.of()));
        assertEquals("DEMOA1:1 DEMOA2:0", line(List.of(own("DEMOA1", 1, Why.HELD), own("DEMOA2", 0, Why.HELD)), Set.of(), Map.of()), "Whoever has chosen two compares those.");
        assertEquals("DEMOS2:0 DEMOS1:1 DEMOS3:2", line(List.of(own("DEMOS2", 0, Why.HELD)), Set.of(), Map.of()), "Nothing stands there twice.");
        assertEquals("DEMOS2:0 DEMOS3:1 DEMOS4:2", line(List.of(), Set.of("DEMOS1"), Map.of()));
    }

    @Test
    void whatIsThereStaysInItsPlaceAndColour() {
        Map<String, Integer> before = new LinkedHashMap<>();
        before.put("DEMOA1", 0);
        before.put("DEMOS4", 1);
        before.put("DEMOS2", 2);
        assertEquals("DEMOA1:0 DEMOS4:1 DEMOS2:2", line(List.of(own("DEMOA1", 0, Why.LOOKED)), Set.of(), before), "A better suggestion does not push aside what somebody is reading.");
        assertEquals("DEMOA1:0 DEMOS4:1 DEMOA9:3", line(List.of(own("DEMOS4", 1, Why.HELD), own("DEMOA9", 3, Why.HELD), own("DEMOA1", 0, Why.LOOKED)), Set.of(), before));
        assertEquals("DEMOA0:2 DEMOA1:0 DEMOS4:1", line(List.of(own("DEMOA0", -1, Why.REPLACED), own("DEMOA1", 0, Why.LOOKED)), Set.of(), before), "What the user holds stands first.");
    }

    @Test
    void whatIsKeptHasTheSameColourInEveryWindow() {
        assertEquals("DEMOA1:0 DEMOA2:1 DEMOA3:2", line(List.of(own("DEMOA1", 0, Why.HELD), own("DEMOA2", 1, Why.HELD), own("DEMOA3", 0, Why.LOOKED)), Set.of(), Map.of()),
                "Only what is looked at takes another colour.");
        assertEquals("DEMOA1:0 DEMOA2:1", line(List.of(own("DEMOA1", 0, Why.HELD), own("DEMOA2", 1, Why.HELD), own("DEMOA3", 0, Why.LOOKED)), Set.of("DEMOA3", "DEMOA1"), Map.of()),
                "What is kept is taken out by not keeping it any more.");
    }

    @Test
    void moreThanFiveDoNotFit() {
        List<Place> own = List.of(own("DEMOA0", -1, Why.REPLACED), own("DEMOA1", 0, Why.HELD), own("DEMOA2", 1, Why.HELD), own("DEMOA3", 2, Why.HELD), own("DEMOA4", 3, Why.HELD), own("DEMOA5", 0, Why.LOOKED));
        assertEquals("DEMOA0:4 DEMOA1:0 DEMOA2:1 DEMOA3:2 DEMOA4:3", line(own, Set.of(), Map.of()));
    }
}
