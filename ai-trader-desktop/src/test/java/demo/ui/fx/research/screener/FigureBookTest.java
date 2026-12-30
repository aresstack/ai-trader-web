package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.aresstack.aitrader.domain.trading.DataQuality;
import demo.ui.fx.informer.JsonSecurityInfoStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The figures of a company page wait for the exchange rate they need, and for nothing else. */
class FigureBookTest {
    private static final String DOLLARS = "XX00DEMO0001", EUROS = "XX00DEMO0002";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-29T10:00:00Z"), ZoneOffset.UTC);

    /** Knows no rate until {@link #arrive}. */
    private static final class LateRates implements CurrencyRates {
        private final List<Runnable> listeners = new ArrayList<>();
        private boolean there;

        void arrive() {
            there = true;
            listeners.forEach(Runnable::run);
        }

        @Override public Optional<ExchangeRate> rate(String from, String to) {
            if (!from.equals("USD") || !there) return CurrencyRates.none().rate(from, to);
            return Optional.of(new ExchangeRate("USD", "EUR", new BigDecimal("0.8"), ExchangeRate.Kind.REFERENCE, LocalDate.of(2026, 12, 28), null, "Test",
                    DataQuality.DELAYED));
        }

        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
            return rate(from, to);
        }

        @Override public String missing(String from, String to) {
            return there ? "" : "Noch nicht da.";
        }

        @Override public Subscription onChange(Runnable listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
    }

    private static final StockFiguresPort NOBODY = new StockFiguresPort() {
        @Override public Map<String, StockFigures> shipped() {
            return Map.of();
        }

        @Override public Map<String, StockFigures> load(Collection<String> isins) {
            return Map.of();
        }
    };

    private static SecurityFundamentals page(String isin, String currency) {
        return new SecurityFundamentals(isin, "", "Demo AG", CLOCK.instant(), "Testquelle", "", DataAvailability.AVAILABLE, false,
                new CompanyProfile("Demo AG", "", "", "", "", Map.of()), List.of(row("Marktkapital.", "", "8", "Mrd. EUR", FundamentalFigure.Kind.CURRENT),
                row("Jahresüberschuss", "2025", "500", "Mio. " + currency, FundamentalFigure.Kind.HISTORICAL)), List.of(), null);
    }

    private static FundamentalFigure row(String label, String period, String value, String unit, FundamentalFigure.Kind kind) {
        return new FundamentalFigure(label, period, new BigDecimal(value), unit, kind, null);
    }

    @Test void aRateThatArrivesLaterCompletesTheFigures(@TempDir Path folder) {
        SecurityInformation pages = new SecurityInformation(new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                return page(isin, isin.equals(DOLLARS) ? "USD" : "EUR");
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                throw new UnsupportedOperationException();
            }
        }, new JsonSecurityInfoStore(folder), () -> null);
        pages.refreshFundamentals(DOLLARS);
        pages.refreshFundamentals(EUROS);
        LateRates rates = new LateRates();
        FigureBook book = new FigureBook(NOBODY, null, pages, rates, CLOCK);
        List<Set<String>> changes = new ArrayList<>();
        book.onChange(changes::add);
        book.open();

        assertTrue(Double.isNaN(book.of(DOLLARS).orElseThrow().netIncome()), "dollars are not told as euros");
        assertEquals(8e9, book.of(DOLLARS).orElseThrow().marketCap(), 1);
        assertEquals(500e6, book.of(EUROS).orElseThrow().netIncome(), 1);

        rates.arrive();
        assertEquals(List.of(Set.of(DOLLARS)), changes, "only the company that waited is read again");
        assertEquals(400e6, book.of(DOLLARS).orElseThrow().netIncome(), 1);

        rates.arrive();
        assertEquals(1, changes.size(), "nobody waits any more");
    }
}
