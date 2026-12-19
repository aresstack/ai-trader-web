package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live proof against the public Comdirect Informer for one security: needs network access and
 * an installed Microsoft Edge, so it only runs when AITRADER_LIVE_INFORMER=1. No login is
 * involved; customer-only sections must come back as LOGIN_REQUIRED, never as invented data.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_LIVE_INFORMER", matches = "1")
class InformerSecurityInfoLiveTest {
    private static final String SAP = "DE0007164600";

    @Test void readsProfileBalanceSheetAndDividendsOfSapWithoutLogin() {
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> new PlaywrightBrowserBridge(true, session), Optional::empty);
        long started = System.nanoTime();
        SecurityFundamentals snapshot = reader.collectFundamentals(SAP);
        System.out.println("Fundamentals collected in " + (System.nanoTime() - started) / 1_000_000 + " ms: " + snapshot.availability()
                + " name=" + snapshot.name() + " wkn=" + snapshot.wkn() + " error=" + snapshot.error());
        System.out.println("Branche: " + snapshot.profile().branch());
        System.out.println("Attribute: " + snapshot.profile().attributes());
        System.out.println("Beschreibung: " + (snapshot.profile().description().length() > 120
                ? snapshot.profile().description().substring(0, 120) + " …" : snapshot.profile().description()));
        System.out.println("Perioden: " + snapshot.periods());
        for (String label : snapshot.labels()) {
            StringBuilder line = new StringBuilder(label).append(": ");
            for (FundamentalFigure figure : snapshot.series(label)) {
                line.append('[').append(figure.period()).append(' ').append(figure.rawText()).append(" → ").append(figure.value())
                        .append(' ').append(figure.unit()).append(' ').append(figure.kind()).append("] ");
            }
            System.out.println(line);
        }
        System.out.println("Dividenden: " + snapshot.dividends().size());
        snapshot.dividends().stream().limit(5).forEach(dividend -> System.out.println("  " + dividend));
        System.out.println("Prognose: " + snapshot.forecast() + ", Abschnitte: " + snapshot.sections().size());
        assertEquals(DataAvailability.AVAILABLE, snapshot.availability(), snapshot.error());
        assertEquals("716460", snapshot.wkn());
        assertTrue(snapshot.name().contains("SAP"), snapshot.name());
        assertFalse(snapshot.profile().branch().isEmpty(), "Branche present");
        assertTrue(snapshot.profile().description().length() > 100, "portrait present");
        assertTrue(snapshot.figure("Umsatz", snapshot.periods().stream().filter(period -> period.matches("20\\d\\d")).findFirst().orElse(""))
                .map(FundamentalFigure::present).orElse(false), "revenue of the latest fiscal year");
        assertTrue(snapshot.labels().contains("KGVe"), "current KGVe");
        assertTrue(snapshot.labels().contains("Marktkapital."), "market capitalisation");
        assertTrue(snapshot.dividends().size() >= 10, "dividend history");
        assertEquals(DataAvailability.LOGIN_REQUIRED, snapshot.forecast(), "the forecast is customer-only");
        assertFalse(snapshot.authenticated());
    }

    @Test void analystRatingsAreCustomerOnlyWithoutLogin() {
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> new PlaywrightBrowserBridge(true, session), Optional::empty);
        AnalystOpinions opinions = reader.collectAnalysts(SAP);
        assertEquals(DataAvailability.LOGIN_REQUIRED, opinions.availability());
        assertTrue(opinions.ratings().isEmpty());
        assertFalse(opinions.authenticated());
    }
}
