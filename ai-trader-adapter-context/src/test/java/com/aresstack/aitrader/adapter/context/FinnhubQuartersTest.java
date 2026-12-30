package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.company.QuarterResults.Expected;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class FinnhubQuartersTest {
    /** The format Finnhub documents for /stock/earnings; the numbers are invented. */
    private static final String BODY = """
            [{"actual":1.64,"estimate":1.55,"period":"2026-12-31","quarter":4,"surprise":0.09,"surprisePercent":5.8,"symbol":"DEMO","year":2026},
             {"actual":null,"estimate":1.42,"period":"2026-09-30","quarter":3,"symbol":"DEMO","year":2026},
             {"actual":1.52,"estimate":1.45,"period":"2026-06-30","symbol":"DEMO"}]""";

    @Test void theQuarterIsNamedByItsNumberBecauseTheDateCanBeAnother() {
        List<Expected> quarters = new FinnhubQuarters(request -> {
            assertEquals("https://finnhub.io/api/v1/stock/earnings?symbol=DEMO", request.address().toString(), "the key never stands in the address");
            assertEquals("secret", request.headers().get("X-Finnhub-Token"));
            return new ContextHttp.Response(200, BODY);
        }, () -> Optional.of("secret")).expected("demo");
        assertEquals(List.of(new Expected(2026, 4, new BigDecimal("1.55"), new BigDecimal("1.64")), new Expected(2026, 3, new BigDecimal("1.42"), null)), quarters);
    }

    @Test void nothingIsAskedWithoutAKeyAndARefusalNamesItsReason() {
        assertEquals(List.of(), new FinnhubQuarters(request -> { throw new AssertionError("not asked"); }, Optional::empty).expected("DEMO"));
        assertEquals("Finnhub: dieser Abruf gehört nicht zum gebuchten Tarif", assertThrows(IllegalStateException.class,
                () -> new FinnhubQuarters(request -> new ContextHttp.Response(403, ""), () -> Optional.of("secret")).expected("DEMO")).getMessage());
    }
}
