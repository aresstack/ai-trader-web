package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What the events in the world mean for shares, for every window and tool: the running events, the way from each to
 * countries, industries and companies, what the prices did since, and the same way back from a single share. One
 * instance serves the whole application, so all of them say the same.
 *
 * <p>Everything here reads files or news sources: call from a worker.
 */
public final class WorldImpact {
    /** Longer ago nobody can tell the event's part of a move from everything else. */
    private static final int LONGEST_DAYS = 30;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d.M.");

    /**
     * A share of the user.
     *
     * @param held    in the depot
     * @param watched on one of the user's watchlists
     */
    public record Own(Company company, boolean held, boolean watched) {
        /** "Depot", "Watchlist", "Depot und Watchlist". */
        public String where() {
            return held && watched ? "Depot und Watchlist" : held ? "Depot" : "Watchlist";
        }
    }

    /**
     * A moment moves can be measured from.
     *
     * @param id    fixed name: begin, peak, week, month
     * @param label "Beginn (12.12.)"
     */
    public record Since(String id, String label, Instant time) {
    }

    /** An event with what it does to the user's shares; the list of events shows it. */
    public record OwnReach(WorldCase worldCase, List<CaseImpact.CompanyStep> own) {
    }

    private final WorldCases cases;
    private final ImpactChain chain;
    private final CaseMoves moves;
    private final Supplier<List<Own>> own;
    private final Function<String, Optional<Company>> lookup;
    private final Consumer<Collection<Company>> prices;
    private final CaseDates dates;
    private final Clock clock;
    private final ZoneId zone;

    /** Without the dates the events are heading for. */
    public WorldImpact(WorldCases cases, ImpactChain chain, CaseMoves moves, Supplier<List<Own>> own,
                       Function<String, Optional<Company>> lookup, Consumer<Collection<Company>> prices, Clock clock, ZoneId zone) {
        this(cases, chain, moves, own, lookup, prices, CaseDates.none(clock), clock, zone);
    }

    /**
     * @param own    the shares in the depot and on the watchlists, those held first
     * @param lookup finds a share outside the list of known companies by ISIN, WKN, symbol or name
     * @param prices sees to it that these shares have recent daily prices; may wait for the broker
     * @param dates  what the events are heading for
     */
    public WorldImpact(WorldCases cases, ImpactChain chain, CaseMoves moves, Supplier<List<Own>> own,
                       Function<String, Optional<Company>> lookup, Consumer<Collection<Company>> prices, CaseDates dates, Clock clock, ZoneId zone) {
        this.cases = cases;
        this.chain = chain;
        this.moves = moves;
        this.own = own;
        this.lookup = lookup;
        this.prices = prices;
        this.dates = dates;
        this.clock = clock;
        this.zone = zone;
    }

    public WorldCases cases() {
        return cases;
    }

    public ImpactChain chain() {
        return chain;
    }

    public Companies companies() {
        return chain.companies();
    }

    /** What the events are heading for: rate decisions, elections, deadlines, the next figures. */
    public CaseDates dates() {
        return dates;
    }

    public ZoneId zone() {
        return zone;
    }

    public Clock clock() {
        return clock;
    }

    public List<Own> own() {
        return own.get();
    }

    public Optional<Own> own(String isin) {
        return own().stream().filter(share -> share.company().isin().equals(isin)).findFirst();
    }

    /** @param assumed the direction to assume; null for the one the reports point to */
    public CaseImpact impact(WorldCase worldCase, CaseDirection assumed) {
        return chain.of(worldCase, assumed, companiesOf(own()));
    }

    /** What each event does to the user's shares, in the order given. */
    public List<OwnReach> ownReach(Collection<WorldCase> some) {
        List<Company> mine = companiesOf(own());
        return some.stream().map(worldCase -> new OwnReach(worldCase, chain.reach(worldCase, null, mine))).toList();
    }

    /** The running events that reach a company, the surest first. */
    public List<ImpactChain.CompanyCase> cases(Company company) {
        Instant now = clock.instant();
        List<WorldCase> running = board().cases().stream().filter(worldCase -> worldCase.state(now) != WorldCase.State.QUIET).toList();
        return chain.cases(company, running);
    }

    /** The events as last read; reads them when nobody has yet. */
    public WorldCases.Board board() {
        WorldCases.Board last = cases.last();
        return last.readAt() == null ? cases.read() : last;
    }

    /** A company by ISIN or in words: among the user's shares, then in the list, then wherever the application can look. */
    public Optional<Company> company(String words) {
        String wanted = words == null ? "" : words.strip();
        if (wanted.isEmpty()) return Optional.empty();
        for (Own share : own()) {
            if (share.company().isin().equalsIgnoreCase(wanted) || share.company().name().equalsIgnoreCase(wanted)) return Optional.of(share.company());
        }
        List<Company> known = companies().search(wanted);
        if (!known.isEmpty()) return Optional.of(known.get(0));
        try {
            return lookup.apply(wanted);
        } catch (RuntimeException unreachable) {
            return Optional.empty();
        }
    }

    /** What prices did since a moment, as far as they are stored. */
    public CaseMoves.Reaction reaction(Instant since) {
        return moves.since(since, companiesOf(own()));
    }

    /**
     * The same, with recent prices for the shares that matter most here. The application collects whole markets by
     * itself; these few are read from the broker when they are missing or old, which may take some seconds.
     */
    public CaseMoves.Reaction reaction(Instant since, Collection<Company> some) {
        if (!some.isEmpty()) prices.accept(some);
        // Somebody else may have stored them in the meantime, which the reader does not report as new.
        moves.lookAgain(some);
        List<Company> all = new ArrayList<>(companiesOf(own()));
        all.addAll(some);
        return moves.since(since, all);
    }

    /**
     * The moments moves can be measured from, the sensible one first: the event's beginning when that is recent, else
     * the day most was reported about it. An event that has been running for months has no beginning in the prices.
     */
    public List<Since> moments(WorldCase worldCase) {
        Instant now = clock.instant();
        LocalDate today = now.atZone(zone).toLocalDate();
        Map<String, Since> found = new LinkedHashMap<>();
        Instant begun = worldCase.begun();
        LocalDate peak = worldCase.peak(zone, today.minusDays(LONGEST_DAYS));
        if (begun != null && Duration.between(begun, now).toDays() <= LONGEST_DAYS) {
            found.put("begin", new Since("begin", "Beginn (" + DAY.format(begun.atZone(zone)) + ")", begun));
        }
        if (peak != null && (begun == null || !peak.equals(begun.atZone(zone).toLocalDate()))) {
            found.put("peak", new Since("peak", "meiste Meldungen (" + DAY.format(peak) + ")", peak.atStartOfDay(zone).toInstant()));
        }
        // Whole days, so the same question has the same answer all day long: from the close of the day seven days ago.
        found.put("week", new Since("week", "1 Woche", today.minusDays(6).atStartOfDay(zone).toInstant()));
        found.put("month", new Since("month", "1 Monat", today.minusDays(29).atStartOfDay(zone).toInstant()));
        return new ArrayList<>(found.values());
    }

    private static List<Company> companiesOf(List<Own> shares) {
        return shares.stream().map(Own::company).toList();
    }
}
