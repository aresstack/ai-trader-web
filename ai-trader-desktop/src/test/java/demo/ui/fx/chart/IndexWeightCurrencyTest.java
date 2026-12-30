package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.contribution.IndexWeights;
import com.aresstack.aitrader.analysis.contribution.MemberSeries;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import demo.ui.fx.workspace.DesktopContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The members of an index are weighed in one currency, whatever their market values and prices are in. */
class IndexWeightCurrencyTest {
    private static final String INDEX = "XX00DEMOIDX0", DOW = "US2605661048", EURO = "DE000DEMO001", DOLLAR = "US000DEMO001";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-02T17:00:00Z"), ZoneId.of("Europe/Berlin"));

    private final Map<String, SecurityFundamentals> published = new HashMap<>(), stored = new HashMap<>();
    private final ResearchServices services = new ResearchServices();
    private final SecurityInformation information = new SecurityInformation(new SecurityInfoPort() {
        @Override public SecurityFundamentals collectFundamentals(String isin) {
            return published.get(isin);
        }

        @Override public AnalystOpinions collectAnalysts(String isin) {
            throw new UnsupportedOperationException();
        }
    }, new SecurityInfoStore() {
        @Override public Optional<SecurityFundamentals> latestFundamentals(String isin) {
            return Optional.ofNullable(stored.get(isin));
        }

        @Override public List<SecurityFundamentals> fundamentalsHistory(String isin) {
            return latestFundamentals(isin).stream().toList();
        }

        @Override public void appendFundamentals(SecurityFundamentals snapshot) {
            stored.put(snapshot.isin(), snapshot);
        }

        @Override public Optional<AnalystOpinions> latestAnalysts(String isin) {
            return Optional.empty();
        }

        @Override public List<AnalystOpinions> analystHistory(String isin) {
            return List.of();
        }

        @Override public void appendAnalysts(AnalystOpinions snapshot) {
        }
    }, () -> null);
    private final DesktopIndexContributions contributions = DesktopIndexContributions.of(new DesktopContext(null, null, null, null, null, null, null, Runnable::run,
            null, null, null, null, null, null, null, information, null, null, services), null);

    @AfterEach void close() {
        services.close();
    }

    private static CurrencyRates rates() {
        return new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(LocalDate.of(2026, 3, 2)),
                Map.of("USD", new double[]{1.25}))), CLOCK, Runnable::run);
    }

    private void company(String isin, String billions, String currency) {
        String unit = ("Mrd. " + currency).strip();
        published.put(isin, new SecurityFundamentals(isin, "", isin, CLOCK.instant(), "Test", "", DataAvailability.AVAILABLE, false,
                new CompanyProfile(isin, "", "", "Test", "", Map.of()), List.of(new FundamentalFigure("Marktkapital.", "", new BigDecimal(billions), unit,
                FundamentalFigure.Kind.CURRENT, billions + " " + unit)), List.of(), null));
        information.refreshFundamentals(isin);
    }

    private static List<MemberSeries> members(double euro, double dollar) {
        return List.of(new MemberSeries(EURO, "Demo Euro", new double[]{1, euro}), new MemberSeries(DOLLAR, "Demo Dollar", new double[]{1, dollar}));
    }

    @Test void marketValuesInTwoCurrenciesGiveWeights() {
        company(EURO, "300", "EUR");
        company(DOLLAR, "125", "USD");
        assertTrue(contributions.weights(INDEX, members(50, 50)).isEmpty(), "without a rate nothing is added up");
        assertTrue(contributions.weightsNote(INDEX).startsWith("Marktkapitalisierungen in verschiedenen Währungen. "), contributions.weightsNote(INDEX));
        assertTrue(contributions.weightsPending(), "the chart asks again, the rate may be on its way");

        services.provide(CurrencyRates.class, rates());
        IndexWeights weights = contributions.weights(INDEX, members(50, 50)).orElseThrow();
        assertEquals(0.75, weights.weights().get(EURO), 1e-9, "300 of 400 billion euros");
        assertEquals(0.25, weights.weights().get(DOLLAR), 1e-9);
        assertEquals("", contributions.weightsNote(INDEX));
        assertFalse(contributions.weightsPending());
    }

    @Test void valuesWithoutACurrencyBelongTogetherOnlyAmongThemselves() {
        services.provide(CurrencyRates.class, rates());
        company(EURO, "300", "");
        company(DOLLAR, "100", "");
        assertEquals(0.75, contributions.weights(INDEX, members(50, 50)).orElseThrow().weights().get(EURO), 1e-9);
        company(DOLLAR, "100", "USD");
        assertTrue(contributions.weights(INDEX, members(50, 50)).isEmpty());
        assertTrue(contributions.weightsNote(INDEX).endsWith("Bei einem Teil der Beträge ist die Währung nicht bekannt."), contributions.weightsNote(INDEX));
    }

    @Test void anIndexWeighedByPriceAddsUpPricesOfOneCurrency() {
        services.provide(CurrencyRates.class, rates());
        IndexWeights weights = contributions.weights(DOW, members(100, 125)).orElseThrow();
        assertEquals(0.5, weights.weights().get(EURO), 1e-9, "125 dollars are 100 euros");
        assertTrue(contributions.weights(DOW, members(100, Double.NaN)).isEmpty());
        assertEquals("1 Titel ohne Kurs", contributions.weightsNote(DOW));
    }
}
