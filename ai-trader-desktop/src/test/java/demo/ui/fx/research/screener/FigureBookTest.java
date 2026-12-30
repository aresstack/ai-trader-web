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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The figures shipped with the program, those it reads itself, and those of the company pages it has stored. */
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

        @Override public void load(Collection<String> isins, Map<String, StockFigures> known, Consumer<StockFigures> found) {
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

    /** A source that has the given figures newly, breaks off after some of them, and remembers what it was told to be known. */
    private static final class Source implements StockFiguresPort {
        private final Map<String, StockFigures> shipped;
        private List<StockFigures> news = List.of();
        private String breaksOff = "";
        private Map<String, StockFigures> known = Map.of();
        private int asked;

        Source(StockFigures... shipped) {
            this.shipped = Arrays.stream(shipped).collect(Collectors.toMap(StockFigures::isin, one -> one));
        }

        @Override public Map<String, StockFigures> shipped() {
            return shipped;
        }

        @Override public void load(Collection<String> isins, Map<String, StockFigures> known, Consumer<StockFigures> found) {
            asked++;
            this.known = Map.copyOf(known);
            news.forEach(found);
            if (!breaksOff.isEmpty()) throw new IllegalStateException(breaksOff);
        }
    }

    private static StockFigures figures(String isin, String asOf, double income) {
        return new StockFigures(isin, "USD", LocalDate.parse(asOf), 1_000, Double.NaN, income, income * 5, 3, Double.NaN, 0.5, income * 4, "Test");
    }

    private static FigureBook book(Source source, Path file, Clock clock) {
        FigureBook book = new FigureBook(source, file, null, CurrencyRates.none(), clock);
        book.open();
        return book;
    }

    private static double income(FigureBook book, String isin) {
        return book.of(isin).orElseThrow().netIncome();
    }

    @Test void whatIsReadIsKeptUntilTheProgramBringsSomethingNewer(@TempDir Path folder) {
        Path file = folder.resolve("figures.json");
        Source source = new Source(figures("A", "2026-06-30", 1), figures("B", "2026-06-30", 2));
        FigureBook book = book(source, file, CLOCK);
        List<Set<String>> changes = new ArrayList<>();
        book.onChange(changes::add);
        assertTrue(book.old(), "only what was shipped");
        source.news = List.of(figures("B", "2026-09-30", 20), figures("C", "2026-09-30", 30));
        book.refresh(List.of("A", "B", "C"));
        assertEquals(Set.of("A", "B"), source.known.keySet(), "the source is told what is known, so it reads the rest only");
        assertEquals(List.of(Set.of("B", "C")), changes);
        assertEquals(1, income(book, "A"), "what the source does not state stays");
        assertEquals(20, income(book, "B"));
        assertFalse(book.old());

        FigureBook next = book(source, file, CLOCK);
        assertEquals(30, income(next, "C"));
        assertEquals(book.of("B"), next.of("B"), "read back as it was written");
        assertFalse(next.old());
        assertTrue(book(source, file, Clock.offset(CLOCK, Duration.ofHours(21))).old(), "a day later somebody may have reported");

        // The next version of the program brings A of a later quarter and B of the same one, read in a better way.
        FigureBook updated = book(new Source(figures("A", "2026-09-30", 10), figures("B", "2026-09-30", 21)), file, CLOCK);
        assertEquals(10, income(updated, "A"));
        assertEquals(21, income(updated, "B"));
        FigureBook older = book(new Source(figures("B", "2026-06-30", 3)), file, CLOCK);
        assertEquals(20, income(older, "B"), "what was read itself is newer");
    }

    @Test void aSourceThatBreaksOffLosesNothingAndIsAskedAgainLater(@TempDir Path folder) {
        Path file = folder.resolve("figures.json");
        Source source = new Source(figures("A", "2026-06-30", 1));
        FigureBook book = book(source, file, CLOCK);
        List<Set<String>> changes = new ArrayList<>();
        book.onChange(changes::add);
        source.news = IntStream.range(0, 45).mapToObj(i -> figures("S" + i, "2026-09-30", i)).toList();
        source.breaksOff = "Nicht erreichbar.";
        book.refresh(List.of("A"));
        assertEquals(List.of(20, 20, 5), changes.stream().map(Set::size).toList(), "shown while the rest is still being read");
        assertEquals("Nicht erreichbar.", book.failure());
        assertFalse(book.old(), "not again at once after a failure");
        FigureBook next = book(source, file, CLOCK);
        assertEquals(44, income(next, "S44"));
        assertTrue(next.old(), "the next start asks again");
        source.news = List.of();
        source.breaksOff = "";
        next.refresh(List.of("A"));
        assertEquals("", next.failure());
        assertFalse(book(source, file, CLOCK).old(), "nothing new is an answer too");
    }

    @Test void whileItIsReadingNobodyStartsASecondTime() {
        Source source = new Source();
        FigureBook book = book(source, null, CLOCK);
        source.news = IntStream.range(0, 20).mapToObj(i -> figures("S" + i, "2026-09-30", i)).toList();
        book.onChange(changed -> book.refresh(List.of("S0")));
        book.refresh(List.of("S0"));
        assertEquals(1, source.asked);
        book.refresh(List.of("S0"));
        assertEquals(2, source.asked, "afterwards it is asked again");
    }

    @Test void figuresOfTheFirstVersionDoNotCount(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("figures.json");
        Files.writeString(file, """
                {"schema": 1, "contract": "stock-figures/1", "data": {"loadedAt": "2026-12-29T09:00:00Z", "figures": [
                 {"isin": "A", "currency": "USD", "asOf": "2026-09-30", "shares": 7000, "netIncome": 9}]}}
                """);
        FigureBook book = book(new Source(figures("A", "2026-06-30", 1)), file, CLOCK);
        assertEquals(1, income(book, "A"), "they were read in another way, some of them wrongly");
        assertTrue(book.old());
    }
}
