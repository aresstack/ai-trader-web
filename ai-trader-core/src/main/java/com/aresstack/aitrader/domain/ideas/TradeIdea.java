package com.aresstack.aitrader.domain.ideas;

import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A proposal somebody can follow and check: what to look at, why, what speaks against it, where it would be
 * wrong and where it would be right. It is written down once, when it comes up, with the time and the price of
 * that moment, and never changed afterwards. It is no order and nothing in the program turns it into one.
 *
 * @param id         stable id, never shown to the user
 * @param createdAt  when the idea came up
 * @param session    the newest finished trading day its reasons rest on
 * @param close      closing price of that day as it stood then; when the same day later shows another close, the
 *                   prices were adjusted (a split) and the levels have to be adjusted alike
 * @param levels     entry (the price of that moment), stop and target
 * @param summary    the main reason in one sentence
 * @param lapses     when the idea is void although neither stop nor target was reached, in words
 * @param dates      dates inside the holding time that can move the price
 * @param record     what became of the same rule in the past; {@code null} when it was not measured
 * @param sources    ids of the idea sources that found it, the leading one first
 * @param author     {@link #RULES}, or the id of the advisor who entered it
 * @param score      the calculation behind its rank, line by line
 * @param checks     the exclusions it passed, each with its figure, e.g. "Umsatz 210 Mio. $ am Tag"
 * @param products   the warrant, knock-out and certificate it can be followed with instead of the share, as they
 *                   stood when the idea was written down
 */
public record TradeIdea(String id, IdeaSecurity security, Horizon horizon, Instant createdAt, LocalDate session, BigDecimal close,
                        PriceLevels levels,
                        String summary, List<IdeaReason> reasons, List<IdeaReason> objections, String lapses, List<IdeaDate> dates,
                        TrackRecord record, List<String> sources, String author, List<ScoreLine> score, List<String> checks,
                        List<IdeaProduct> products) {
    /** What a new idea gets its id from. */
    public record Key(IdeaSecurity security, IdeaDirection direction, LocalDate day) {
    }

    /** Author of every idea the program's own rules found. */
    public static final String RULES = "regeln";

    public TradeIdea {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("An idea needs an id.");
        Objects.requireNonNull(security, "security");
        Objects.requireNonNull(horizon, "horizon");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(levels, "levels");
        close = close == null ? levels.entry() : close;
        reasons = List.copyOf(reasons);
        if (reasons.isEmpty()) throw new IllegalArgumentException("An idea needs at least one reason.");
        objections = List.copyOf(objections);
        summary = summary == null || summary.isBlank() ? reasons.get(0).text() : summary.strip();
        lapses = lapses == null ? "" : lapses.strip();
        dates = dates == null ? List.of() : List.copyOf(dates);
        sources = List.copyOf(sources);
        if (sources.isEmpty()) throw new IllegalArgumentException("An idea needs its source.");
        author = author == null || author.isBlank() ? RULES : author;
        score = score == null ? List.of() : List.copyOf(score);
        checks = checks == null ? List.of() : List.copyOf(checks);
        products = products == null ? List.of() : List.copyOf(products);
    }

    /** An idea about the share alone. */
    public TradeIdea(String id, IdeaSecurity security, Horizon horizon, Instant createdAt, LocalDate session, BigDecimal close, PriceLevels levels,
                     String summary, List<IdeaReason> reasons, List<IdeaReason> objections, String lapses, List<IdeaDate> dates,
                     TrackRecord record, List<String> sources, String author, List<ScoreLine> score, List<String> checks) {
        this(id, security, horizon, createdAt, session, close, levels, summary, reasons, objections, lapses, dates, record, sources, author, score,
                checks, List.of());
    }

    public IdeaDirection direction() {
        return levels.direction();
    }

    /** The source that carries the idea; the others only support it. */
    public String leadSource() {
        return sources.get(0);
    }

    public Optional<TrackRecord> measured() {
        return Optional.ofNullable(record);
    }

    public int points() {
        return score.stream().mapToInt(ScoreLine::points).sum();
    }

    /** The reasons by origin, in the fixed order of the origins; an origin without a reason is missing. */
    public Map<ReasonOrigin, List<IdeaReason>> reasonsByOrigin() {
        Map<ReasonOrigin, List<IdeaReason>> grouped = new EnumMap<>(ReasonOrigin.class);
        for (ReasonOrigin origin : ReasonOrigin.values()) {
            List<IdeaReason> mine = reasons.stream().filter(reason -> reason.origin() == origin).toList();
            if (!mine.isEmpty()) grouped.put(origin, mine);
        }
        return grouped;
    }

    public boolean byAdvisor() {
        return !RULES.equals(author);
    }

    /** The same idea with somebody else's name under it. */
    public TradeIdea by(String newAuthor) {
        return new TradeIdea(id, security, horizon, createdAt, session, close, levels, summary, reasons, objections, lapses, dates, record,
                sources, newAuthor, score, checks, products);
    }

    /** The same idea with what is said about it today, and the count of points that goes with it. Its marks, its products and the moment it came up stay. */
    public TradeIdea saying(TradeIdea today) {
        return new TradeIdea(id, security, horizon, createdAt, session, close, levels, today.summary, today.reasons, today.objections, lapses, today.dates,
                today.record, today.sources, author, today.score, today.checks, products);
    }

    /** The same idea with one more product. */
    public TradeIdea with(IdeaProduct product) {
        List<IdeaProduct> more = new ArrayList<>(products);
        more.add(product);
        return new TradeIdea(id, security, horizon, createdAt, session, close, levels, summary, reasons, objections, lapses, dates, record,
                sources, author, score, checks, more);
    }

    /** The product of a kind to follow the idea with, one that can be bought before the typical one. */
    public Optional<IdeaProduct> product(TraderProfile.Product kind) {
        return products.stream().filter(product -> product.kind() == kind).min(Comparator.comparing(IdeaProduct::typical));
    }

    /** What makes two ideas the same one while they are open: the security and the direction. */
    public String openKey() {
        return security.key() + "|" + direction().name();
    }
}
