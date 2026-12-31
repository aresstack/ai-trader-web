package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.PriceLines.Kind;
import com.aresstack.aitrader.application.chart.PriceLines.Line;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trading.DataQuality;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.at;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.idea;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The marks of the idea in front, as the charts get them. */
class IdeaPriceLinesTest {
    private static final IdeaSecurity SHARE = share("A", "Maschinenbau");
    private static final Instrument A = instrument("A"), B = instrument("B");

    private BigDecimal dollar = new BigDecimal("1.25");
    private final CurrencyRates rates = new CurrencyRates() {
        @Override public Optional<ExchangeRate> rate(String from, String to) {
            return Optional.ofNullable(dollar).map(value -> new ExchangeRate(from, to, value, ExchangeRate.Kind.QUOTED, null, EVENING, "Test", DataQuality.LIVE));
        }

        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
            return rate(from, to);
        }

        @Override public String missing(String from, String to) {
            return "";
        }

        @Override public Subscription onChange(Runnable listener) {
            return () -> { };
        }
    };
    private final PriceLines charts = new PriceLines();
    private final IdeaPriceLines lines = new IdeaPriceLines(charts, rates, at(EVENING.plus(Duration.ofDays(20))), ZoneOffset.UTC);

    private static Instrument instrument(String letter) {
        return new Instrument("other-" + letter, "Demo " + letter + " AG", "", "EUR", "XX000000000" + letter, "", null, List.of());
    }

    private static Listing in(String currency) {
        return new Listing(new ListingId("demo-A.DEMO"), "demo-A", "DEMO", "Demobörse", currency, BigDecimal.ONE);
    }

    private List<String> shown(Instrument chart, String currency) {
        return charts.lines(chart, in(currency)).stream().map(PriceLines.Shown::line).map(line -> line.label() + " @ " + line.price().toPlainString()).toList();
    }

    private static IdeaEntry entry() {
        return IdeaEntry.open(idea("i1", SHARE, EVENING, TODAY, Horizon.WEEKS));
    }

    @Test void entryStopAndTargetStandInEveryChartOfTheShare() {
        assertEquals(List.of(), shown(A, "EUR"), "nobody looks at an idea yet");

        lines.show(entry());

        assertEquals(List.of("Idee: Einstieg @ 100.00", "Idee: Stopp @ 95.00", "Idee: Ziel @ 112.00"), shown(A, "EUR"));
        assertEquals(List.of(Kind.ENTRY, Kind.STOP, Kind.TARGET), lines.lines(A, in("EUR")).stream().map(Line::kind).toList());
        assertTrue(lines.lines(A, in("EUR")).stream().noneMatch(Line::movable), "an idea stays as it was written down");
        assertEquals(List.of(), shown(B, "EUR"));
    }

    @Test void aChartInAnotherCurrencyShowsThemAtTodaysRate() {
        lines.show(entry());

        assertEquals(List.of("Idee: Einstieg 100,00 € @ 125.00", "Idee: Stopp 95,00 € @ 118.75", "Idee: Ziel 112,00 € @ 140.00"), shown(A, "USD"));
        dollar = null;
        assertEquals(List.of(), shown(A, "USD"), "no line at a wrong price");
        assertEquals(3, shown(A, "EUR").size());
    }

    @Test void whatIsOverSaysOfWhichDayItWas() {
        lines.show(entry().with(new IdeaOutcome(IdeaOutcome.State.TARGET, TODAY.plusDays(9), d(112), 12, 11.6, null, 7)));

        assertEquals(List.of("Idee vom 10.3.: Einstieg", "Idee vom 10.3.: Stopp", "Idee vom 10.3.: Ziel"), lines.lines(A, in("EUR")).stream().map(Line::label).toList());
    }

    @Test void aPositionShowsTheStopThatIsSuggestedAndAWatchedShareItsPrice() {
        HeldPosition held = new HeldPosition(SHARE, "Demo-Call auf A", d(500), 12.0, null, null, TODAY, true, "Übungskonto");
        lines.show(new PositionAdvice(held, PositionAdvice.Action.TRAIL_STOP, "Der Trend hält.", List.of(), List.of(), d(97.5), d(104), TODAY, List.of()));
        assertEquals(List.of("Vorschlag: Stopp @ 97.5"), shown(A, "EUR"), "in the chart of the share, not of the warrant");

        lines.show(new PositionAdvice(held, PositionAdvice.Action.EXIT, "Der Trend ist gebrochen.", List.of(), List.of(), null, d(90), TODAY, List.of()));
        assertEquals(List.of(), shown(A, "EUR"));

        lines.show(new WatchIdea(SHARE, true, d(105), true, "Unter dem Hoch", List.of(), null, d(100), TODAY, List.of("breakout"), 40));
        assertEquals(List.of("Idee: ab hier interessant @ 105.0"), shown(A, "EUR"));
    }

    @Test void theChartsAreToldOnlyWhenSomethingChanges() {
        AtomicInteger told = new AtomicInteger();
        charts.listen(told::incrementAndGet);

        lines.show(entry());
        lines.show(entry());
        assertEquals(1, told.get(), "every run shows the same idea again");
        lines.clear();
        assertEquals(2, told.get());
        assertEquals(List.of(), shown(A, "EUR"));

        lines.show(entry());
        lines.close();
        assertEquals(List.of(), shown(A, "EUR"));
    }
}
