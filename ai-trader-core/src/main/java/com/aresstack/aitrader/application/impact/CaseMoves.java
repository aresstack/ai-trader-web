package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What prices did since an event, to answer "Schon eingepreist?": the move of a share next to that of its industry and
 * of its market. Whether the event caused a move nobody can tell; the comparison only shows whether the share did
 * something the others did not.
 */
public final class CaseMoves {
    /** A share has to move this many percent more than its market before it counts as moved. */
    private static final double LEAST_PERCENT = 1;
    /** ... and more than this part of what it usually strays over the same time. */
    private static final double USUAL_PART = 0.6;
    private static final int USUAL_SESSIONS = 60;
    private static final int FEWEST_PEERS = 2;
    private static final Duration KEPT = Duration.ofHours(3), MISSING_KEPT = Duration.ofMinutes(2);

    /** The answer for one share, given what the event is expected to do to it. */
    public enum Verdict {
        /** Clearly moved in the expected direction. */
        MOVED,
        /** Moves like the market. */
        STILL,
        /** Moves like the market although its industry has already gone in the expected direction. */
        LAGS,
        /** Clearly moved the other way. */
        AGAINST,
        /** Nothing certain was expected; better or worse than the market. */
        BETTER, WORSE,
        /** The exchange has not traded since. */
        WAITING,
        UNKNOWN;

        /** "schon gefallen", "kaum bewegt". */
        public String text(Effect expected) {
            boolean up = expected == Effect.HELPS;
            return switch (this) {
                case MOVED -> up ? "schon gestiegen" : "schon gefallen";
                case STILL -> expected == Effect.HELPS || expected == Effect.HURTS ? "kaum bewegt" : "wie der Markt";
                case LAGS -> "hinter der Branche";
                case AGAINST -> up ? "trotzdem gefallen" : "trotzdem gestiegen";
                case BETTER -> "besser als der Markt";
                case WORSE -> "schlechter als der Markt";
                case WAITING -> "noch kein Handel";
                case UNKNOWN -> "keine Kurse";
            };
        }

        /** What that means, in a sentence a beginner understands. */
        public String meaning(Effect expected) {
            boolean up = expected == Effect.HELPS;
            return switch (this) {
                case MOVED -> up ? "Die Aktie ist seitdem deutlich stärker gestiegen als der Markt. Ein Teil der guten Nachricht steckt wohl schon im Kurs."
                        : "Die Aktie ist seitdem deutlich schwächer als der Markt. Ein Teil der Sorge steckt wohl schon im Kurs.";
                case STILL -> expected == Effect.HELPS || expected == Effect.HURTS
                        ? "Die Aktie läuft seitdem etwa wie der Markt. Entweder zählt der Vorgang für die Anleger wenig, oder er steckt noch nicht im Kurs."
                        : "Die Aktie läuft seitdem etwa wie der Markt.";
                case LAGS -> up ? "Die Branche ist seitdem schon gestiegen, diese Aktie noch nicht."
                        : "Die Branche ist seitdem schon gefallen, diese Aktie noch nicht.";
                case AGAINST -> up ? "Obwohl der Vorgang helfen sollte, fiel die Aktie gegenüber dem Markt. Etwas anderes wiegt schwerer."
                        : "Obwohl der Vorgang schaden sollte, stieg die Aktie gegenüber dem Markt. Etwas anderes wiegt schwerer.";
                case BETTER -> "Die Aktie lief seitdem deutlich besser als der Markt.";
                case WORSE -> "Die Aktie lief seitdem deutlich schlechter als der Markt.";
                case WAITING -> "Seit dem Vorgang war die Börse noch nicht offen.";
                case UNKNOWN -> "Für diese Aktie sind keine Tageskurse gespeichert.";
            };
        }
    }

    /** @param percent equally weighted average; null when no member has prices, @param count members with prices */
    public record Average(Double percent, int count) {
        static final Average NONE = new Average(null, 0);
    }

    /**
     * @param from     day of the close the move is measured from, the last one before the event
     * @param to       day of the newest price
     * @param price    the newest stored price
     * @param percent  move between the two; null while the exchange has not traded since
     * @param today    move of the newest trading day against the one before; null when unknown
     * @param industry the other shares of its main industry, in the same market when there are enough of them
     * @param market   all shares of the same market
     * @param usual    how far the share usually strays from its market in that time, in percent
     */
    public record Move(LocalDate from, LocalDate to, double price, String currency, Double percent, Double today,
                       Average industry, Average market, double usual, Verdict verdict) {
    }

    /** @param percent move of a share on its newest trading day against the close before */
    public record Day(LocalDate day, double percent) {
    }

    private record Kept(CasePrices.Closes closes, Instant readAt) {
        boolean old(Instant now) {
            return Duration.between(readAt, now).compareTo(closes == null ? MISSING_KEPT : KEPT) >= 0;
        }
    }

    private final CasePrices prices;
    private final Companies companies;
    private final Clock clock;
    private final Map<String, Kept> kept = new ConcurrentHashMap<>();

    public CaseMoves(CasePrices prices, Companies companies, Clock clock) {
        this.prices = prices;
        this.companies = companies;
        this.clock = clock;
    }

    /** The stored prices of these shares changed; they are read again when they are needed next. */
    public void changed(Collection<String> isins) {
        kept.keySet().removeAll(isins);
    }

    /** Those of them that had no prices are looked up again with the next question, because they may have some by now. */
    void lookAgain(Collection<Company> shares) {
        for (Company share : shares) kept.computeIfPresent(share.isin(), (isin, known) -> known.closes() == null ? null : known);
    }

    /**
     * The moves since a moment. The first call reads the closes of all companies from disk: call from a worker.
     *
     * @param since when the event began; the move counts from the last close before it
     * @param own   shares that are not among the known companies, such as those of the user's watchlist
     */
    public Reaction since(Instant since, Collection<Company> own) {
        Map<String, Company> all = new LinkedHashMap<>();
        for (Company company : companies.all()) all.put(company.isin(), company);
        for (Company company : own) all.putIfAbsent(company.isin(), company);
        Instant now = clock.instant();
        all.values().parallelStream().filter(company -> {
            Kept known = kept.get(company.isin());
            return known == null || known.old(now);
        }).forEach(company -> kept.put(company.isin(), new Kept(read(company), now)));

        Map<Company.Market, LocalDate> references = new EnumMap<>(Company.Market.class);
        for (Company.Market market : Company.Market.values()) references.put(market, lastCloseBefore(market, since));
        Map<String, Raw> moves = new LinkedHashMap<>();
        for (Company company : all.values()) {
            Kept known = kept.get(company.isin());
            if (known == null || known.closes() == null) continue;
            Raw raw = raw(known.closes(), references.get(company.market()));
            if (raw != null) moves.put(company.isin(), raw);
        }
        return new Reaction(since, all, moves);
    }

    private CasePrices.Closes read(Company company) {
        try {
            return prices.closes(company).orElse(null);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static LocalDate lastCloseBefore(Company.Market market, Instant moment) {
        TradingCalendar calendar = SessionTimes.calendar(StoredCasePrices.market(market));
        LocalDate day = calendar.dayOf(moment);
        while (!calendar.tradingDay(day) || calendar.sessionEnd(day).isAfter(moment)) day = day.minusDays(1);
        return day;
    }

    /** @param stray usual daily move in percent */
    private record Raw(LocalDate from, LocalDate to, double price, String currency, Double percent, Double today, int sessions, double stray) {
    }

    private static Raw raw(CasePrices.Closes closes, LocalDate reference) {
        int from = closes.upTo(reference);
        int last = closes.days().length - 1;
        if (from < 0) return null;
        double price = closes.closes()[last];
        Double today = last > 0 ? (price / closes.closes()[last - 1] - 1) * 100 : null;
        Double percent = last > from ? (price / closes.closes()[from] - 1) * 100 : null;
        return new Raw(closes.day(from), closes.day(last), price, closes.currency(), percent, today, last - from, stray(closes, from));
    }

    /** Standard deviation of the daily moves before the event; after it they would hide the reaction. */
    private static double stray(CasePrices.Closes closes, int until) {
        int first = Math.max(1, until - USUAL_SESSIONS + 1);
        int count = until - first + 1;
        if (count < 10) return 2;
        double[] moves = new double[count];
        for (int i = 0; i < count; i++) moves[i] = Math.log(closes.closes()[first + i] / closes.closes()[first + i - 1]) * 100;
        double mean = Arrays.stream(moves).average().orElse(0);
        double squares = 0;
        for (double move : moves) squares += (move - mean) * (move - mean);
        return Math.sqrt(squares / count);
    }

    /** The moves of all known shares since one moment. */
    public final class Reaction {
        private final Instant since;
        private final Map<String, Company> all;
        private final Map<String, Raw> moves;
        private final Map<Boolean, Average> markets = new LinkedHashMap<>();
        private final Map<String, Average> industries = new ConcurrentHashMap<>();

        private Reaction(Instant since, Map<String, Company> all, Map<String, Raw> moves) {
            this.since = since;
            this.all = all;
            this.moves = moves;
            for (boolean american : new boolean[]{true, false}) {
                markets.put(american, average(companies.all().stream().filter(company -> company.american() == american).toList()));
            }
        }

        public Instant since() {
            return since;
        }

        /** True when not a single price is stored yet, as after the very first start. */
        public boolean isEmpty() {
            return moves.isEmpty();
        }

        /** All American shares, or all others. */
        public Average market(boolean american) {
            return markets.get(american);
        }

        public Average average(Collection<Company> group) {
            double sum = 0;
            int count = 0;
            for (Company company : group) {
                Raw raw = moves.get(company.isin());
                if (raw == null || raw.percent() == null) continue;
                sum += raw.percent();
                count++;
            }
            return count == 0 ? Average.NONE : new Average(sum / count, count);
        }

        /** @param expected what the event should do to the share; decides how its move is read */
        public Move of(Company company, Effect expected) {
            Raw raw = moves.get(company.isin());
            Average market = markets.get(company.american());
            if (raw == null) return null;
            Average industry = industry(company);
            double usual = Math.max(LEAST_PERCENT, USUAL_PART * raw.stray() * Math.sqrt(Math.max(1, raw.sessions())));
            return new Move(raw.from(), raw.to(), raw.price(), raw.currency(), raw.percent(), raw.today(), industry, market, usual,
                    verdict(raw, industry, market, usual, expected));
        }

        /** What a share did on its newest trading day; empty without prices of two days. */
        public Optional<Day> day(String isin) {
            Raw raw = moves.get(isin);
            return raw == null || raw.today() == null ? Optional.empty() : Optional.of(new Day(raw.to(), raw.today()));
        }

        private Average industry(Company company) {
            if (company.main().isEmpty()) return Average.NONE;
            return industries.computeIfAbsent(company.isin(), key -> {
                List<Company> peers = new ArrayList<>(companies.in(company.main()));
                peers.removeIf(peer -> peer.isin().equals(company.isin()) || !peer.main().equals(company.main()));
                Average near = average(peers.stream().filter(peer -> peer.american() == company.american()).toList());
                if (near.count() >= FEWEST_PEERS) return near;
                Average everywhere = average(peers);
                return everywhere.count() >= FEWEST_PEERS ? everywhere : Average.NONE;
            });
        }

        private static Verdict verdict(Raw raw, Average industry, Average market, double usual, Effect expected) {
            if (raw.percent() == null) return Verdict.WAITING;
            double alone = raw.percent() - (market.percent() == null ? 0 : market.percent());
            if (expected != Effect.HELPS && expected != Effect.HURTS) {
                return alone >= usual ? Verdict.BETTER : alone <= -usual ? Verdict.WORSE : Verdict.STILL;
            }
            double side = expected == Effect.HELPS ? 1 : -1;
            if (alone * side >= usual) return Verdict.MOVED;
            if (alone * side <= -usual) return Verdict.AGAINST;
            if (industry.percent() == null || market.percent() == null) return Verdict.STILL;
            boolean industryMoved = (industry.percent() - market.percent()) * side >= LEAST_PERCENT;
            return industryMoved && (industry.percent() - raw.percent()) * side >= usual ? Verdict.LAGS : Verdict.STILL;
        }

        /** The company a move belongs to, also one that is not in the list. */
        public Optional<Company> company(String isin) {
            return Optional.ofNullable(all.get(isin));
        }
    }
}
