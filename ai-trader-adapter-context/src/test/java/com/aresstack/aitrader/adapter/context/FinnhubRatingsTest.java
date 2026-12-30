package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.domain.AnalystOpinions;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class FinnhubRatingsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T08:00:00Z"), ZoneOffset.UTC);
    /** The format Finnhub documents for /stock/recommendation; the numbers are invented. */
    private static final String BODY = """
            [{"buy":24,"hold":7,"period":"2026-11-01","sell":0,"strongBuy":13,"strongSell":0,"symbol":"DEMO"},
             {"buy":26,"hold":5,"period":"2026-12-01","sell":1,"strongBuy":14,"strongSell":1,"symbol":"DEMO"}]""";

    @Test void theNewestMonthIsTheJudgementAndTheMonthsBeforeAreTheCourse() {
        AnalystOpinions opinions = ratings(request -> {
            assertEquals("https://finnhub.io/api/v1/stock/recommendation?symbol=DEMO", request.address().toString(), "the key never stands in the address");
            assertEquals("secret", request.headers().get("X-Finnhub-Token"));
            return new ContextHttp.Response(200, BODY);
        }, "secret", "DEMO").orElseThrow();
        var consensus = opinions.provider().orElseThrow();
        assertEquals(List.of(40, 5, 2, 47), List.of(consensus.buy(), consensus.hold(), consensus.sell(), consensus.analystCount()));
        assertEquals(LocalDate.of(2026, 12, 1), consensus.asOf());
        assertFalse(consensus.derived());
        assertEquals(List.of("12/2026", "14", "26", "5", "1", "1"), opinions.sections().get(0).rows().get(0));
        assertFalse(opinions.authenticated());
    }

    @Test void nothingIsAskedWithoutAKeyOrACertainSymbol() {
        ContextHttp.Transport never = request -> { throw new AssertionError("not asked"); };
        assertTrue(ratings(never, null, "DEMO").isEmpty());
        assertTrue(ratings(never, "secret", null).isEmpty());
    }

    @Test void aRefusalNamesItsReason() {
        assertEquals("Finnhub: dieser Abruf gehört nicht zum gebuchten Tarif",
                assertThrows(IllegalStateException.class, () -> ratings(request -> new ContextHttp.Response(403, ""), "secret", "DEMO")).getMessage());
        assertTrue(ratings(request -> new ContextHttp.Response(200, "[]"), "secret", "DEMO").isEmpty(), "an unknown share is no failure");
    }

    private static Optional<AnalystOpinions> ratings(ContextHttp.Transport transport, String key, String symbol) {
        return new FinnhubRatings(transport, () -> Optional.ofNullable(key), (isin, name) -> Optional.ofNullable(symbol), CLOCK).ratings("US0000000010", "Demo");
    }
}
