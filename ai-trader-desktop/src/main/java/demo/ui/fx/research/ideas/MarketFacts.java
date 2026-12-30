package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.ideas.IdeaFacts;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.application.trading.derivative.InterestRateSource;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Prices of this moment, dates of the calendar, exchange and interest rates for the few securities that stand out. */
final class MarketFacts implements IdeaFacts {
    /** After these the price can stand far from where the idea has put its stop and its target. */
    private static final Set<EventKind> CRITICAL = EnumSet.of(EventKind.EARNINGS_RELEASE, EventKind.STOCK_SPLIT, EventKind.CAPITAL_MEASURE);
    private static final Set<EventKind> COMPANY = EnumSet.of(EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND, EventKind.GENERAL_MEETING,
            EventKind.STOCK_SPLIT, EventKind.CAPITAL_MEASURE);

    private final MarketOverview overview;
    private final BooleanSupplier connected;
    private final ResearchServices services;
    private final MarketShares shares;
    private final InterestRateSource interest;
    private final Clock clock;

    MarketFacts(MarketOverview overview, BooleanSupplier connected, ResearchServices services, MarketShares shares, InterestRateSource interest, Clock clock) {
        this.overview = overview;
        this.connected = connected;
        this.services = services;
        this.shares = shares;
        this.interest = interest;
        this.clock = clock;
    }

    @Override public Optional<Quote> quote(IdeaSecurity security) {
        if (overview == null || !connected.getAsBoolean()) return Optional.empty();
        try {
            return shares.series(security).map(series -> overview.marketData(series.listing())).map(MarketFacts::quote);
        } catch (RuntimeException unanswered) {
            // Without a running price the idea stands on the last close, and the check list says so.
            return Optional.empty();
        }
    }

    private static Quote quote(MarketDataSnapshot snapshot) {
        return new Quote(price(snapshot.last()), price(snapshot.bid()), price(snapshot.ask()), snapshot.listing().venue(),
                snapshot.last().map(MarketDataSnapshot.Quote::time).orElse(snapshot.receivedAt()));
    }

    private static BigDecimal price(Optional<MarketDataSnapshot.Quote> quote) {
        return quote.map(MarketDataSnapshot.Quote::price).filter(price -> price.signum() > 0).orElse(null);
    }

    @Override public Dates dates(IdeaSecurity security, LocalDate from, LocalDate to) {
        EventCalendar calendar = services.find(EventCalendar.class).orElse(null);
        if (calendar == null) return Dates.none();
        Set<String> names = new HashSet<>();
        if (!security.isin().isEmpty()) names.add(security.isin());
        // A calendar page names American companies by their ticker only; anywhere else a ticker may be another company's.
        if ("us".equals(security.market()) && !security.symbol().isEmpty()) names.add(security.symbol());
        List<IdeaDate> dates = new ArrayList<>();
        if (!names.isEmpty()) {
            for (CalendarEntry entry : calendar.entries(EventQuery.between(from, to).ofKinds(COMPANY).forSubjects(names))) {
                add(dates, entry.timing().date(), title(entry), CRITICAL.contains(entry.kind()));
            }
        }
        // The next decision about interest rates moves everything; the others are the calendar's business.
        String place = "us".equals(security.market()) ? "US" : "EU";
        calendar.entries(EventQuery.between(from, to).ofKinds(EnumSet.of(EventKind.CENTRAL_BANK))).stream()
                .filter(entry -> place.equals("US") ? "US".equals(entry.subject().country()) : Set.of("EU", "XM", "EA", "EUR").contains(entry.subject().country()))
                .map(entry -> entry.timing().date()).filter(day -> day != null).min(Comparator.naturalOrder())
                .ifPresent(day -> add(dates, day, place.equals("US") ? "Zinsentscheid der Fed" : "Zinsentscheid der EZB", false));
        dates.sort(Comparator.comparing(IdeaDate::day));
        return new Dates(dates, nextReport(calendar, names, from));
    }

    private static void add(List<IdeaDate> dates, LocalDate day, String title, boolean critical) {
        if (day != null && dates.stream().noneMatch(known -> known.day().equals(day) && known.title().equals(title))) dates.add(new IdeaDate(day, title, critical));
    }

    private static String title(CalendarEntry entry) {
        return switch (entry.kind()) {
            case EARNINGS_RELEASE -> "Quartalszahlen";
            case EX_DIVIDEND -> "Dividendenabschlag";
            // "Aktiensplit 5:1" says more than the kind of the date.
            case STOCK_SPLIT, CAPITAL_MEASURE -> entry.timing().rawText().isBlank() ? entry.kind().label() : entry.timing().rawText();
            default -> entry.kind().label();
        };
    }

    private LocalDate nextReport(EventCalendar calendar, Set<String> names, LocalDate from) {
        Instant now = clock.instant();
        return names.stream().map(name -> calendar.earnings(name, now).next()).flatMap(Optional::stream).map(CalendarEntry::timing).map(EventTiming::date)
                .filter(day -> day != null && !day.isBefore(from)).min(Comparator.naturalOrder()).orElse(null);
    }

    @Override public OptionalDouble euros(String currency) {
        if ("EUR".equals(currency)) return OptionalDouble.of(1);
        if (currency == null || currency.isBlank()) return OptionalDouble.empty();
        return services.findOr(CurrencyRates.class, CurrencyRates.none()).rate(currency, "EUR").map(rate -> OptionalDouble.of(rate.value().doubleValue()))
                .orElse(OptionalDouble.empty());
    }

    /** Euros for one unit of a currency; {@code null} when no rate is known. */
    Double inEuros(String currency) {
        OptionalDouble rate = euros(currency);
        return rate.isPresent() ? rate.getAsDouble() : null;
    }

    @Override public OptionalDouble rate(String currency, int days) {
        return interest.rate(currency, LocalDate.now(clock), days).known().map(rate -> OptionalDouble.of(rate.doubleValue())).orElse(OptionalDouble.empty());
    }

    @Override public Optional<VolatilityProfile> fluctuation(IdeaSecurity security) {
        return security.isin().isEmpty() ? Optional.empty() : services.find(SecurityStatistics.class).flatMap(statistics -> statistics.volatility(security.isin()));
    }
}
