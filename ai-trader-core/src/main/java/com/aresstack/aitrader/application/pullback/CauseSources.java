package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.Trend;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsEvidence;
import com.aresstack.aitrader.domain.news.NewsScope;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PullbackStock;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The sources the application already has, asked for the reason of a fall: event calendar, the program's news
 * with the companies' mandatory announcements, analysts and insider reports. Each one stands alone, so a
 * failing one only says why it is silent.
 */
public final class CauseSources {
    /** Prefix of reports that are opened inside the application instead of at an address. */
    public static final String BROKER = "broker:";
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final int MOST = CauseResearch.MOST;

    private CauseSources() {
    }

    /** Everything there is, the cheapest first. A supplier may give null while its part is not there. */
    public static List<CauseSource> of(Supplier<EventCalendar> calendar, Supplier<SecurityNews> news, Supplier<InsiderTrades> insiders,
                                       Supplier<SecurityInformation> information, SymbolLookup symbols) {
        return List.of(calendar(calendar, symbols), news(CauseSource.Effort.NONE, news, symbols), news(CauseSource.Effort.REQUEST, news, symbols),
                analysts(information), insiders(insiders), news(CauseSource.Effort.SCARCE, news, symbols));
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

    /**
     * What the program's news say about the company, the same the news window shows; no source is asked for it beside the
     * others. Each effort brings what the one below it does, and more.
     */
    public static CauseSource news(CauseSource.Effort effort, Supplier<SecurityNews> news, SymbolLookup symbols) {
        String name = switch (effort) {
            case NONE -> "Gelesene Nachrichten";
            case REQUEST -> "Nachrichten";
            case SCARCE -> "Nachrichtensuche";
        };
        return source(name, effort, (stock, from, until) -> {
            SecurityNews known = news.get();
            if (known == null) return CauseSource.Answer.of(List.of());
            if (effort == CauseSource.Effort.NONE) return CauseSource.Answer.of(candidates(known.known(stock.instrument(), from), stock, from, until));
            SecurityNews.Found found = known.read(stock.instrument(), from, effort == CauseSource.Effort.REQUEST ? SecurityNews.Effort.FREE : SecurityNews.Effort.FULL);
            List<String> silent = new ArrayList<>(found.silent());
            if (!found.reached()) silent.add("Nachrichten: gerade keine Quelle erreichbar");
            if (effort == CauseSource.Effort.REQUEST) noSymbol(stock, symbols).ifPresent(silent::add);
            return new CauseSource.Answer(candidates(found.entries(), stock, from, until), silent);
        });
    }

    /** Every report of the stories that falls into this time; where there are too many, those that say most. */
    private static List<CauseCandidate> candidates(List<NewsEntry> stories, PullbackStock stock, Instant from, Instant until) {
        List<CauseCandidate> found = new ArrayList<>();
        for (NewsEntry story : stories) {
            boolean certain = story.links().stream().anyMatch(link -> link.scope() == NewsScope.COMPANY && link.certain());
            Stream.concat(Stream.of(story), story.similar().stream()).flatMap(report -> candidate(report, certain, stock, from, until).stream()).forEach(found::add);
        }
        if (found.size() <= MOST) return found;
        return found.stream().sorted(Comparator.comparingDouble((CauseCandidate one) -> HeadlineRules.read(one.report().headline(), stock.name()).weight()).reversed()).limit(MOST).toList();
    }

    /** @param certain whether its story is known to be about the company */
    private static Optional<CauseCandidate> candidate(NewsEntry report, boolean certain, PullbackStock stock, Instant from, Instant until) {
        Instant time = report.headline().time();
        String title = report.headline().headline(), publisher = report.headline().source();
        // What the broker has is opened in the program, everything else at its address.
        String item = report.evidence().stream().filter(place -> place.provider().equals(NewsMerger.COMDIRECT)).map(NewsEvidence::itemId)
                .filter(id -> !id.isBlank()).findFirst().orElse("");
        String id = item.isEmpty() ? "news:" + report.id() : BROKER + item, url = item.isEmpty() ? report.url() : "";
        if (publisher.isBlank() && !item.isEmpty()) publisher = NewsMerger.COMDIRECT;
        boolean sure = certain || HeadlineRules.names(title, stock.name());
        return switch (report.precision()) {
            case EXACT -> time.isBefore(from) || time.isAfter(until) ? Optional.empty()
                    : Optional.of(CauseCandidate.headline(CauseReport.at(id, title, publisher, time, BERLIN, url, report.language(), sure)));
            case DAY -> {
                LocalDate day = time.atZone(NewsMerger.DAYS).toLocalDate();
                yield day.isBefore(from.atZone(BERLIN).toLocalDate()) || day.isAfter(until.atZone(BERLIN).toLocalDate()) ? Optional.empty()
                        : Optional.of(CauseCandidate.headline(new CauseReport(id, title, publisher, day, null, MarketPhase.UNKNOWN, url, report.language(), sure)));
            }
            // Nobody knows when it was published, so it explains nothing.
            case OBSERVED -> Optional.empty();
        };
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

    /** Lowered to something: without the new word the sentence would say nothing. */
    private static boolean lowered(AnalystRating rating) {
        return rating.ratingTrend() == Trend.DOWN && !rating.rawRecommendation().isBlank();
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

    /** Only for a US company is a missing ticker a gap; others are not covered by the sources that go by it anyway. */
    private static Optional<String> noSymbol(PullbackStock stock, SymbolLookup symbols) {
        if (!stock.isin().startsWith("US")) return Optional.empty();
        SymbolMatch symbol = symbols.symbolOf(stock.instrument());
        return symbol != null && symbol.known() ? Optional.empty() : Optional.of("US-Nachrichten: zu " + stock.name() + " ist kein Börsenkürzel bekannt");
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
