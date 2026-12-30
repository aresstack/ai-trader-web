package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** How the great indexes, the interest rates and the dollar stand. */
final class MarketReader {
    private static final int SESSIONS = 30;
    /** What the ten years of the United States pay; the rate every other one is measured against. */
    private static final String TEN_YEARS = "UST10Y";
    /** Rates are published a day late and not at weekends. */
    private static final int RATE_DAYS = 14;

    private final DailyDesk desk;
    private final DailyKind kind;
    private final Instant now;

    MarketReader(DailyDesk desk, DailyKind kind, Instant now) {
        this.desk = desk;
        this.kind = kind;
        this.now = now;
    }

    /** The indexes in the order of the desk; one without a price that still says something is left out. */
    Supplier<List<DailyInputs.Market>> indexes(SideBySide asked) {
        List<Supplier<DailyInputs.Market>> reading = desk.indexes().stream()
                .map(index -> asked.ask("Der Stand des " + index.name() + " fehlt.", null, () -> market(index))).toList();
        return () -> reading.stream().map(Supplier::get).filter(Objects::nonNull).toList();
    }

    private DailyInputs.Market market(LeadIndex index) {
        DailySeries series = desk.closes().of(index, SESSIONS).orElse(null);
        if (series == null) return null;
        TradingCalendar calendar = DayMove.calendar(index.countryCode());
        DayMove move = DayMove.of(series, DayMove.settled(series, calendar, now) ? null : quote(series), calendar, now).orElse(null);
        if (move == null) return null;
        boolean today = kind == DailyKind.MORNING || kind == DailyKind.BEFORE_NEW_YORK;
        DailyInputs.Ahead ahead = today && DayMove.opensLater(calendar, now) ? desk.early().index(index, move.price()).orElse(null) : null;
        return new DailyInputs.Market(index.countryCode(), index.name(), index.isin(), move.session(), move.running(), move.price(), move.percent(), move.week(),
                ahead, desk.source(), move.at());
    }

    /** The running price; null when the venue gives none, for the daily prices are there anyway. */
    private MarketDataSnapshot quote(DailySeries series) {
        try {
            return desk.overview().marketData(series.listing());
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    List<DailyInputs.Rate> rates() {
        List<DailyInputs.Rate> rates = new ArrayList<>();
        desk.services().find(MarketContext.class).flatMap(this::tenYears).ifPresent(rates::add);
        dollar().ifPresent(rates::add);
        return rates;
    }

    private Optional<DailyInputs.Rate> tenYears(MarketContext context) {
        for (MarketContext.Answer<RateQuote> answer : context.rates(RATE_DAYS)) {
            List<RateQuote> days = answer.items().stream().filter(quote -> quote.id().equalsIgnoreCase(TEN_YEARS)).sorted(Comparator.comparing(RateQuote::day).reversed()).toList();
            if (days.isEmpty()) continue;
            RateQuote last = days.getFirst();
            Double before = days.size() < 2 ? null : (Double) days.get(1).percent();
            Double week = days.stream().filter(quote -> !quote.day().isAfter(last.day().minusDays(7))).findFirst().map(RateQuote::percent).orElse(null);
            return Optional.of(new DailyInputs.Rate(TEN_YEARS, last.name(), last.percent(), before, week, last.day(), answer.label()));
        }
        return Optional.empty();
    }

    private Optional<DailyInputs.Rate> dollar() {
        CurrencyRates rates = desk.services().findOr(CurrencyRates.class, CurrencyRates.none());
        ExchangeRate rate = rates.rate("EUR", "USD").orElse(null);
        if (rate == null) return Optional.empty();
        LocalDate day = rate.day() == null ? now.atZone(desk.zone()).toLocalDate() : rate.day();
        return Optional.of(new DailyInputs.Rate(DailyInputs.Rate.EURO_DOLLAR, "Euro in Dollar", rate.value().doubleValue(), dollars(rates, day.minusDays(1)), dollars(rates, day.minusDays(7)),
                day, rate.source()));
    }

    private static Double dollars(CurrencyRates rates, LocalDate day) {
        return rates.rateOn("EUR", "USD", day).map(rate -> rate.value().doubleValue()).orElse(null);
    }
}
