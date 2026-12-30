package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsScope;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PullbackStock;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The sources the application already has, asked for the reason of a fall: event calendar, broker
 * news, news providers for US companies, mandatory announcements, analysts and insider reports.
 * Each one stands alone, so a failing one only says why it is silent.
 */
public final class CauseSources {
    /** Providers with a small daily allowance or a long wait between two questions. */
    static final Set<String> SCARCE_PROVIDERS = Set.of("gdelt", "marketaux");
    /** Prefix of reports that are opened inside the application instead of at an address. */
    public static final String BROKER = "broker:";
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final int MOST = 60;

    private CauseSources() {
    }

    /** Everything there is, the cheapest first. A supplier may give null while its part is not there. */
    public static List<CauseSource> of(Supplier<EventCalendar> calendar, Supplier<LiveNews> broker, Supplier<MarketContext> context,
                                       Supplier<InsiderTrades> insiders, Supplier<SecurityInformation> information, SymbolLookup symbols, Clock clock) {
        return List.of(calendar(calendar, symbols), broker(broker, clock), filings(context, symbols),
                news("Nachrichten", CauseSource.Effort.REQUEST, context, symbols, provider -> !SCARCE_PROVIDERS.contains(provider)),
                analysts(information), insiders(insiders),
                news("Nachrichtensuche", CauseSource.Effort.SCARCE, context, symbols, SCARCE_PROVIDERS::contains));
    }

    /** Quarterly figures with their surprise, and dividends. */
    public static CauseSource calendar(Supplier<EventCalendar> calendar, SymbolLookup symbols) {
        return source("Terminkalender", CauseSource.Effort.NONE, (stock, from, until) -> {
            EventCalendar events = calendar.get();
            if (events == null) return CauseSource.Answer.of(List.of());
            Set<String> subjects = new HashSet<>(Set.of(stock.isin()));
            SymbolMatch symbol = symbols.symbolOf(stock.instrument());
            if (symbol != null && symbol.known() && symbol.certain()) subjects.add(symbol.symbol());
            LocalDate first = from.atZone(ZoneId.of("UTC")).toLocalDate().minusDays(1);
            LocalDate last = until.atZone(ZoneId.of("UTC")).toLocalDate();
            List<CauseCandidate> found = new ArrayList<>();
            for (CalendarEntry entry : events.entries(EventQuery.between(first, last)
                    .ofKinds(Set.of(EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND)).forSubjects(subjects))) {
                if (entry.kind() == EventKind.EARNINGS_RELEASE) found.add(report(entry));
                else if (entry.details() instanceof EventDetails.Dividend dividend && dividend.amount() != null) found.add(dividend(entry, dividend));
            }
            return CauseSource.Answer.of(found);
        });
    }

    private static CauseCandidate report(CalendarEntry entry) {
        EventDetails.Earnings figures = entry.details() instanceof EventDetails.Earnings earnings ? earnings : null;
        String sentence = figures == null ? "" : surprise(figures);
        MarketPhase phase = entry.timing().phase();
        String headline = "Quartalszahlen" + (entry.period().isEmpty() ? "" : " " + entry.period()) + (sentence.isEmpty() ? " veröffentlicht" : ": " + sentence);
        return new CauseCandidate(new CauseReport("event:" + entry.id(), headline, entry.source().name(), entry.timing().date(),
                entry.timing().exactAt().map(java.time.ZonedDateTime::toInstant).orElse(null), phase, entry.source().url(), "de", true),
                CauseKind.EARNINGS, sentence.isEmpty() ? "Quartalszahlen veröffentlicht" : sentence);
    }

    /** What was reported against what was expected; empty when either is unknown. */
    private static String surprise(EventDetails.Earnings figures) {
        String currency = figures.currency();
        if (figures.epsActual() != null && figures.epsEstimate() != null) {
            int order = figures.epsActual().compareTo(figures.epsEstimate());
            String text = "Gewinn je Aktie " + PullbackText.price(figures.epsActual().doubleValue(), currency);
            boolean revenueMissed = figures.revenueActual() != null && figures.revenueEstimate() != null
                    && figures.revenueActual().compareTo(figures.revenueEstimate()) < 0;
            if (order < 0) return text + " statt erwarteter " + PullbackText.price(figures.epsEstimate().doubleValue(), currency);
            if (revenueMissed) return revenue(figures);
            return text + (order == 0 ? ", wie erwartet" : ", mehr als erwartet");
        }
        return figures.revenueActual() != null && figures.revenueEstimate() != null ? revenue(figures) : "";
    }

    private static String revenue(EventDetails.Earnings figures) {
        BigDecimal actual = figures.revenueActual(), expected = figures.revenueEstimate();
        return "Umsatz " + PullbackText.amount(actual.doubleValue(), figures.currency())
                + (actual.compareTo(expected) < 0 ? " statt erwarteter " + PullbackText.amount(expected.doubleValue(), figures.currency()) : ", mindestens wie erwartet");
    }

    private static CauseCandidate dividend(CalendarEntry entry, EventDetails.Dividend dividend) {
        String amount = PullbackText.price(dividend.amount().doubleValue(), dividend.currency()) + " je Aktie";
        return new CauseCandidate(new CauseReport("event:" + entry.id(), "Ex-Tag der Dividende: " + amount, entry.source().name(), entry.timing().date(),
                null, MarketPhase.BEFORE_OPEN, entry.source().url(), "de", true), CauseKind.DIVIDEND, "Dividendenabschlag " + amount);
    }

    /** The broker's own headlines, tagged with the instruments they speak of; read at most every five minutes for all stocks together. */
    public static CauseSource broker(Supplier<LiveNews> news, Clock clock) {
        return new CauseSource() {
            private List<NewsHeadline> headlines = List.of();
            private Instant readAt = Instant.MIN;
            private String failure = "";

            @Override public String name() {
                return "comdirect";
            }

            @Override public Effort effort() {
                return Effort.NONE;
            }

            @Override public Answer reports(PullbackStock stock, Instant from, Instant until) {
                List<NewsHeadline> known = read(from);
                List<CauseCandidate> found = new ArrayList<>();
                for (NewsHeadline headline : known) {
                    if (headline.time() == null || headline.time().isBefore(from) || headline.time().isAfter(until)) continue;
                    boolean tagged = headline.mentions(stock.instrument().id());
                    if (!tagged && !HeadlineRules.names(headline.headline(), stock.name())) continue;
                    found.add(CauseCandidate.headline(CauseReport.at(BROKER + headline.id(), headline.headline(), headline.source().isBlank() ? "comdirect" : headline.source(),
                            headline.time(), BERLIN, "", "de", tagged)));
                }
                return new Answer(found, failure.isEmpty() ? List.of() : List.of("comdirect: " + failure));
            }

            private synchronized List<NewsHeadline> read(Instant from) {
                Instant now = clock.instant();
                if (Duration.between(readAt.equals(Instant.MIN) ? Instant.EPOCH : readAt, now).compareTo(Duration.ofMinutes(5)) < 0) return headlines;
                LiveNews feed = news.get();
                if (feed == null) return List.of();
                readAt = now;
                try {
                    headlines = feed.load(from);
                    failure = "";
                } catch (RuntimeException unavailable) {
                    failure = message(unavailable);
                }
                return headlines;
            }
        };
    }

    /** Headlines of the news providers for US companies, asked by ticker symbol. */
    public static CauseSource news(String name, CauseSource.Effort effort, Supplier<MarketContext> context, SymbolLookup symbols, Predicate<String> providers) {
        return source(name, effort, (stock, from, until) -> {
            MarketContext source = context.get();
            if (source == null) return CauseSource.Answer.of(List.of());
            SymbolMatch symbol = symbols.symbolOf(stock.instrument());
            if (symbol == null || !symbol.known()) return noSymbol(stock);
            List<CauseCandidate> found = new ArrayList<>();
            List<String> silent = new ArrayList<>();
            for (MarketContext.Answer<ExternalNewsItem> answer : source.news(symbol.symbol(), providers)) {
                // A source the user switched off is his choice, not a gap worth mentioning.
                if (answer.failed() && !answer.failure().equals("ausgeschaltet")) silent.add(answer.label() + ": " + answer.failure());
                for (ExternalNewsItem item : answer.items()) candidate(item, answer.label(), symbol.certain(), stock, from, until).ifPresent(found::add);
            }
            return new CauseSource.Answer(found.stream().limit(MOST).toList(), silent);
        });
    }

    /** The company's own announcements at the SEC. */
    public static CauseSource filings(Supplier<MarketContext> context, SymbolLookup symbols) {
        return source("SEC", CauseSource.Effort.REQUEST, (stock, from, until) -> {
            MarketContext source = context.get();
            if (source == null) return CauseSource.Answer.of(List.of());
            SymbolMatch symbol = symbols.symbolOf(stock.instrument());
            // The news source says already that there is no symbol.
            if (symbol == null || !symbol.known()) return CauseSource.Answer.of(List.of());
            MarketContext.Answer<ExternalNewsItem> answer = source.filings(symbol.symbol());
            if (answer.failed() && answer.asOf() == null) return CauseSource.Answer.of(List.of());
            List<CauseCandidate> found = new ArrayList<>();
            for (ExternalNewsItem item : answer.items()) candidate(item, "SEC", symbol.certain(), stock, from, until).ifPresent(found::add);
            return new CauseSource.Answer(found, answer.failed() ? List.of(answer.label() + ": " + answer.failure()) : List.of());
        });
    }

    private static java.util.Optional<CauseCandidate> candidate(ExternalNewsItem item, String label, boolean symbolCertain, PullbackStock stock, Instant from, Instant until) {
        boolean certain = symbolCertain && item.links().stream().noneMatch(link -> link.scope() == NewsScope.COMPANY && !link.certain());
        String publisher = item.publisher().isEmpty() ? label : item.publisher();
        String id = item.provider() + ":" + item.canonicalUrl();
        if (item.publishedAt() != null) {
            if (item.publishedAt().isBefore(from) || item.publishedAt().isAfter(until)) return java.util.Optional.empty();
            return java.util.Optional.of(CauseCandidate.headline(CauseReport.at(id, item.title(), publisher, item.publishedAt(), BERLIN, item.url(), item.language(),
                    certain || HeadlineRules.names(item.title(), stock.name()))));
        }
        if (item.publishedDay() == null || item.publishedDay().isBefore(from.atZone(BERLIN).toLocalDate()) || item.publishedDay().isAfter(until.atZone(BERLIN).toLocalDate())) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(CauseCandidate.headline(new CauseReport(id, item.title(), publisher, item.publishedDay(), null, MarketPhase.UNKNOWN,
                item.url(), item.language(), certain)));
    }

    /** Analysts who lowered their view, as the broker lists them. */
    public static CauseSource analysts(Supplier<SecurityInformation> information) {
        return source("Analysten", CauseSource.Effort.SCARCE, (stock, from, until) -> {
            SecurityInformation source = information.get();
            if (source == null) return CauseSource.Answer.of(List.of());
            try {
                source.ensureAnalysts(stock.isin());
            } catch (RuntimeException unavailable) {
                // An earlier list may still hold the downgrade.
            }
            AnalystOpinions opinions = source.analysts(stock.isin()).filter(AnalystOpinions::available).orElse(null);
            if (opinions == null) return CauseSource.Answer.of(List.of());
            LocalDate first = from.atZone(BERLIN).toLocalDate(), last = until.atZone(BERLIN).toLocalDate();
            List<CauseCandidate> found = new ArrayList<>();
            for (AnalystRating rating : opinions.ratings()) {
                if (rating.date() == null || rating.date().isBefore(first) || rating.date().isAfter(last) || !lowered(rating)) continue;
                String target = rating.targetPrice() == null ? "" : ", Kursziel " + PullbackText.price(rating.targetPrice().doubleValue(), rating.currency());
                String sentence = rating.house() + " stuft auf „" + rating.rawRecommendation() + "“ herab" + target;
                found.add(new CauseCandidate(new CauseReport("analyst:" + stock.isin() + ":" + rating.house() + ":" + rating.date(), sentence, opinions.source(),
                        rating.date(), null, MarketPhase.UNKNOWN, opinions.sourceUrl(), "de", true), CauseKind.DOWNGRADE, sentence));
            }
            return CauseSource.Answer.of(found);
        });
    }

    private static boolean lowered(AnalystRating rating) {
        if (rating.previous() == null || rating.previous() == AnalystRating.Recommendation.OTHER || rating.recommendation() == AnalystRating.Recommendation.OTHER) return false;
        // Buy, hold, sell stand in this order.
        return rating.recommendation().ordinal() > rating.previous().ordinal();
    }

    /** Managers who sold shares, taken together as one report. */
    public static CauseSource insiders(Supplier<InsiderTrades> insiders) {
        return source("Insidermeldungen", CauseSource.Effort.SCARCE, (stock, from, until) -> {
            InsiderTrades source = insiders.get();
            if (source == null) return CauseSource.Answer.of(List.of());
            InsiderTrades.Result result = source.load(stock.instrument(), false);
            if (!result.symbol().known()) return CauseSource.Answer.of(List.of());
            Set<String> sellers = new HashSet<>();
            double sold = 0;
            InsiderTransaction largest = null;
            Instant newest = null;
            for (InsiderRecord record : result.ledger().records(until)) {
                InsiderTransaction trade = record.current();
                if (trade.type() != InsiderTransactionType.SALE || trade.derivative() || trade.publishedAt().isBefore(from)) continue;
                double value = trade.value() == null ? 0 : trade.value().doubleValue();
                sellers.add(trade.personKey());
                sold += value;
                if (largest == null || value > (largest.value() == null ? 0 : largest.value().doubleValue())) largest = trade;
                if (newest == null || trade.publishedAt().isAfter(newest)) newest = trade.publishedAt();
            }
            if (largest == null) return CauseSource.Answer.of(List.of());
            String sentence = (sellers.size() == 1 ? "ein Insider verkaufte" : sellers.size() + " Insider verkauften") + " Aktien"
                    + (sold > 0 ? " für " + PullbackText.amount(sold, largest.currency()) : "");
            return CauseSource.Answer.of(List.of(new CauseCandidate(CauseReport.at("insider:" + largest.filingId(),
                    Character.toUpperCase(sentence.charAt(0)) + sentence.substring(1), result.source(), newest, BERLIN, largest.sourceUrl(), "de", result.symbol().certain()),
                    CauseKind.INSIDER, sentence)));
        });
    }

    private static CauseSource.Answer noSymbol(PullbackStock stock) {
        // Only for a US company is a missing ticker a gap; others are not covered by these providers anyway.
        return stock.isin().startsWith("US") ? CauseSource.Answer.silent("US-Nachrichten: zu " + stock.name() + " ist kein Börsenkürzel bekannt") : CauseSource.Answer.of(List.of());
    }

    private interface Asked {
        CauseSource.Answer of(PullbackStock stock, Instant from, Instant until);
    }

    private static CauseSource source(String name, CauseSource.Effort effort, Asked asked) {
        return new CauseSource() {
            @Override public String name() {
                return name;
            }

            @Override public Effort effort() {
                return effort;
            }

            @Override public Answer reports(PullbackStock stock, Instant from, Instant until) {
                return asked.of(stock, from, until);
            }
        };
    }

    static String message(RuntimeException failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank() ? "nicht lesbar" : failure.getMessage();
    }
}
