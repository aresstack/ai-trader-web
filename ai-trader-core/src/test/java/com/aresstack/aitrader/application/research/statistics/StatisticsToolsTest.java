package com.aresstack.aitrader.application.research.statistics;

import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.domain.statistics.IndustryCourse;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StatisticsToolsTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 29);

    /** Knows one invented share, and more or less about it. */
    private record Known(VolatilityProfile volatility, MarketBeta beta, IndustryCourse course) implements SecurityStatistics {
        @Override public Optional<HomeMarket> home(String isin) {
            return isin.equals("DEMO") ? Optional.of(HomeMarket.US) : Optional.empty();
        }

        @Override public Optional<VolatilityProfile> volatility(String isin, HomeMarket market) {
            return Optional.of(volatility);
        }

        @Override public Optional<MarketBeta> beta(String isin, HomeMarket market) {
            return Optional.ofNullable(beta);
        }

        @Override public Optional<IndustryCourse> industry(String isin, HomeMarket market) {
            return Optional.ofNullable(course);
        }
    }

    private static String call(SecurityStatistics statistics, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) StatisticsTools.security(statistics).handler().call(arguments)).text();
    }

    @Test void theAdvisorGetsEverythingThatIsKnownInWords() throws Exception {
        SecurityStatistics statistics = new Known(
                new VolatilityProfile("DEMO", DAY, List.of(new VolatilityProfile.Span(20, 0.31, 0.18, 0.27, 0.36, 0.7, 250))),
                new MarketBeta("DEMO", "Demo-Index", 1.342, 0.708, 250, DAY),
                new IndustryCourse("DEMO", "Halbleiter", 12, List.of(new IndustryCourse.Day(DAY.minusDays(1), 100, 100), new IndustryCourse.Day(DAY, 103.1, 101.2))));
        assertEquals("""
                DEMO, Stand Tagesschluss 29.12.2026.
                Schwankung im Jahr: zuletzt 31 %.
                  über 20 Handelstage: zuletzt 31 %, in den letzten zwölf Monaten meist 27 %, je ein Zehntel der Zeit unter 18 % und über 36 %
                Erwartete Schwankung 42 %: teuer gegenüber den letzten zwölf Monaten. Im Preis stecken 42 % Schwankung im Jahr. In den letzten zwölf Monaten \
                waren es meist 27 %, selten mehr als 36 %, zuletzt 31 %.
                Beta 1,34 gegenüber Demo-Index, gemessen an 250 gemeinsamen Handelstagen, Gleichlauf (Korrelation) 0,71.
                Branche Halbleiter (Mittel aus 12 anderen Unternehmen, Stand 29.12.2026): 1 Handelstag: Aktie +3,1 %, Branche +1,2 %.""",
                call(statistics, Map.of("isin", "DEMO", "implied_volatility", 42)));
    }

    @Test void whatIsNotKnownIsSaid() throws Exception {
        SecurityStatistics young = new Known(new VolatilityProfile("DEMO", DAY, List.of(new VolatilityProfile.Span(20, 0.31, 0.3, 0.31, 0.32, 0, 15))), null, null);
        assertEquals("""
                DEMO, Stand Tagesschluss 29.12.2026.
                Schwankung im Jahr: zuletzt 31 %.
                Ob die erwartete Schwankung viel oder wenig ist, lässt sich mit so wenigen Tageskursen nicht sagen.
                Beta: nicht bekannt.
                Branchenvergleich: nicht bekannt.""", call(young, Map.of("isin", "DEMO", "implied_volatility", 42.0, "days", 90)));
        Exception unknown = assertThrows(IllegalArgumentException.class, () -> call(young, Map.of("isin", "ANDERE")));
        assertEquals("Zu ANDERE sind keine oder zu wenige Tageskurse gespeichert.", unknown.getMessage());
        assertThrows(IllegalArgumentException.class, () -> call(SecurityStatistics.none(), Map.of("isin", "DEMO")));
    }
}
