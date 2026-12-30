package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.replay.ReplayExercise.Play;
import com.aresstack.aitrader.domain.replay.ReplayResult.Ending;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One case being played: time stands at the close of a day in the past and moves on only when the
 * user says so. {@link #snapshot()} is the one way to look at it; before the case is over it
 * holds no later price, no name and no date.
 *
 * <p>How orders are filled: a purchase and a sale by hand at the close that can be seen. A stop is
 * reached when the day's low touches it and sells at the stop, or at the open when the day
 * begins below it; a target likewise. A day that touches both counts as stopped.
 *
 * <p>When a decision is right:
 * <ul>
 *   <li>bought: the trade made money after fees; not bought: holding the share would have made none</li>
 *   <li>stop: it was reached and the price ended lower still, or it was never reached and the trade
 *       made money, or lost with the stop no further away than three usual daily ranges</li>
 *   <li>selling: the price ended no higher than the user sold, or, held to the end, no lower than it began</li>
 *   <li>a question: the right answer</li>
 *   <li>a warrant: the one that keeps the rules of thumb, whatever became of it</li>
 * </ul>
 */
public final class ReplaySession {
    public enum Phase {
        /** The user decides whether to buy, or which answer is right. */
        ASKING,
        /** The share is held. */
        HOLDING,
        /** Everything is revealed. */
        OVER
    }

    /** A stop closer than this many usual daily ranges is reached on any day, one further away than the other protects nothing. */
    static final double TIGHT_STOP = 1, WIDE_STOP = 3;
    /** Trading days until a price is thought to be reached, when it is told what a warrant would be worth there. */
    private static final int AHEAD = 10;
    /** The proposals: two usual daily ranges below, twice that above. */
    private static final double PROPOSED_RANGES = 2, PROPOSED_REWARD = 2;

    /** Where a trade ends when a stop is set and nothing else is done. */
    record Outcome(int index, double exit, boolean stopped) { }

    private final ReplayCase given;
    private final ReplayCosts costs;
    private final ReplayMarket market;
    private final CourseFigures figures;
    private final double factor;
    private final double usualVolume;
    private final List<SeenWarrant> offers;
    private int now;
    private Phase phase = Phase.ASKING;
    private double stop = Double.NaN;
    private double target = Double.NaN;
    /** The user moved a line; until then the proposals follow the price. */
    private boolean moved;
    private int boughtAt = -1;
    private double entry = Double.NaN;
    private double firstStop = Double.NaN;
    /** The stop the current day ran with. */
    private double stopToday = Double.NaN;
    private boolean lowered;
    private double best;
    private String event = "";
    private String chosen = "";
    private ReplayReveal reveal;

    public ReplaySession(ReplayCase given, ReplayCosts costs) {
        this(given, costs, null);
    }

    /** @param market what the other shares did meanwhile; null when unknown */
    public ReplaySession(ReplayCase given, ReplayCosts costs, ReplayMarket market) {
        this.given = Objects.requireNonNull(given, "given");
        this.costs = Objects.requireNonNull(costs, "costs");
        this.market = market;
        this.figures = CourseFigures.of(given.course().bars());
        this.now = given.moment();
        this.factor = 100 / figures.close(now);
        this.offers = given.offers().stream().map(offer -> offer.seen(figures, now)).toList();
        double sum = 0;
        for (int i = given.from(); i <= now; i++) sum += figures.volume(i);
        this.usualVolume = sum / (now - given.from() + 1);
        switch (given.exercise().play()) {
            case TRADE -> propose();
            // A round distance that fits hardly any share: finding the right one is the exercise.
            case STOP -> stop = 90;
            case HOLD -> {
                enter(given.bought(), price(figures.close(given.bought())), 0);
                firstStop = entry - PROPOSED_RANGES * price(figures.usualRange(given.bought()));
                stop = firstStop;
                stopToday = stop;
                for (int i = given.bought() + 1; i <= now; i++) best = Math.max(best, price(figures.high(i)));
            }
            case NAME, PICK -> { }
        }
    }

    public ReplayExercise exercise() {
        return given.exercise();
    }

    public Phase phase() {
        return phase;
    }

    public boolean over() {
        return phase == Phase.OVER;
    }

    // ---- what the user does

    /** Buys at the close that can be seen. In the exercise on stops the days then run by themselves. */
    public void buy() {
        if (phase != Phase.ASKING || given.exercise().play() == Play.NAME || given.exercise().play() == Play.PICK) return;
        enter(now, price(figures.close(now)), stop);
        if (given.exercise().play() == Play.STOP) while (!over()) next();
    }

    /** Leaves the share alone; the case is over. */
    public void skip() {
        if (phase == Phase.ASKING && given.exercise().play() == Play.TRADE) end(Ending.LEFT, Double.NaN);
    }

    /** Gives one of the offered answers; the case is over. A warrant is bought at once and sold on the last day. */
    public void answer(String choiceId) {
        if (phase != Phase.ASKING || given.choices().stream().noneMatch(choice -> choice.id().equals(choiceId))) return;
        chosen = choiceId;
        if (given.exercise().play() == Play.PICK) {
            enter(now, price(figures.close(now)), Double.NaN);
            now = given.end();
            end(Ending.LAST_DAY, price(figures.close(now)));
        } else {
            end(Ending.ANSWERED, Double.NaN);
        }
    }

    public void sell() {
        if (phase == Phase.HOLDING) end(Ending.SOLD, price(figures.close(now)));
    }

    /** Puts the stop at this price, but always below the last one. */
    public void moveStop(double price) {
        if (over() || Double.isNaN(stop) || !(price > 0)) return;
        stop = Math.min(price, price(figures.close(now)) * ReplaySnapshot.BELOW);
        moved = true;
    }

    /** Puts the target at this price, but always above the last one. */
    public void moveTarget(double price) {
        if (over() || Double.isNaN(target) || !(price > 0)) return;
        target = Math.max(price, price(figures.close(now)) * ReplaySnapshot.ABOVE);
        moved = true;
    }

    /** Lets one trading day pass. Returns false when there is nothing left to happen. */
    public boolean next() {
        if (over() || phase == Phase.ASKING && given.exercise().play() != Play.TRADE) return false;
        if (phase == Phase.HOLDING && stop < stopToday - 1e-9) lowered = true;
        now++;
        event = "";
        if (phase == Phase.HOLDING) {
            double open = price(figures.open(now));
            if (price(figures.low(now)) <= stop) {
                best = Math.max(best, open);
                end(Ending.STOPPED, Math.min(open, stop));
                return true;
            }
            best = Math.max(best, price(figures.high(now)));
            if (price(figures.high(now)) >= target) {
                end(Ending.TARGET, Math.max(open, target));
                return true;
            }
            stopToday = stop;
        } else if (!moved) {
            propose();
        } else {
            // A line the user chose stays, but on its side of the price.
            moveStop(stop);
            moveTarget(target);
        }
        if (now >= given.end()) {
            if (phase == Phase.HOLDING) end(Ending.LAST_DAY, price(figures.close(now)));
            else end(Ending.LEFT, Double.NaN);
            return true;
        }
        event = ReplayEvents.of(figures, now, phase == Phase.HOLDING ? stop / factor : Double.NaN,
                phase == Phase.HOLDING ? boughtAt : -1, entry / factor, firstStop / factor);
        return true;
    }

    private void propose() {
        if (given.exercise().play() != Play.TRADE) return;
        double close = price(figures.close(now));
        double distance = Math.max(0.03, Math.min(0.2, PROPOSED_RANGES * figures.usualRange(now) / figures.close(now)));
        stop = close * (1 - distance);
        target = close * (1 + PROPOSED_REWARD * distance);
    }

    private void enter(int index, double at, double withStop) {
        phase = Phase.HOLDING;
        boughtAt = index;
        entry = at;
        best = at;
        firstStop = withStop;
        stopToday = withStop;
        event = "";
    }

    // ---- what comes of it

    private void end(Ending ending, double exit) {
        phase = Phase.OVER;
        double last = price(figures.close(given.end()));
        boolean bought = boughtAt >= 0;
        List<OfferCourse> courses = OfferCourse.of(given, figures, costs);
        OfferCourse own = courses.stream().filter(course -> course.id().equals(chosen)).findFirst().orElse(null);
        double percent = own != null ? own.percent() : bought ? costs.result(entry, exit) : 0;
        double risked = bought ? (entry - firstStop) / entry * 100 : Double.NaN;
        double held = given.exercise().trades() ? costs.result(bought && given.exercise().play() == Play.HOLD ? entry : 100, last)
                : courses.stream().filter(course -> course.id().equals(given.answer())).mapToDouble(OfferCourse::percent).findFirst().orElse(Double.NaN);
        double range = bought ? price(figures.usualRange(boughtAt)) : Double.NaN;
        double stopRange = bought ? (entry - firstStop) / range : Double.NaN;
        boolean right = switch (given.exercise().play()) {
            case TRADE -> bought ? percent > 0 : held <= 0;
            case STOP -> stopRight(ending == Ending.STOPPED, exit, last, percent, stopRange);
            case HOLD -> sellingRight(now, exit, last);
            case NAME, PICK -> chosen.equals(given.answer());
        };
        double[] chance = own == null ? chance(last, range)
                : new double[] {courses.stream().mapToDouble(OfferCourse::percent).average().orElse(0), 1.0 / courses.size()};
        double most = own != null ? own.percents().stream().mapToDouble(Double::doubleValue).max().orElse(0) : (best / entry - 1) * 100;
        ReplayResult result = new ReplayResult(ending, percent, bought ? percent / risked : Double.NaN, bought ? boughtAt - given.moment() : 0,
                entry, now - given.moment(), exit, held, chance[0], right, chance[1], bought ? Math.max(0, most) : 0,
                (last / (bought ? exit : price(figures.close(now))) - 1) * 100, stopRange, lowered,
                own == null || own.broken().isEmpty() ? null : own.broken().get(0));
        List<LocalDate> days = new ArrayList<>();
        for (int i = given.from(); i <= given.end(); i++) days.add(given.course().bar(i).day());
        LocalDate earliest = given.day().minusDays(14), latest = given.course().bar(given.end()).day();
        List<ReplayHappening> happenings = given.course().happenings().stream()
                .filter(happening -> !happening.day().isBefore(earliest) && !happening.day().isAfter(latest))
                .sorted(java.util.Comparator.comparing(ReplayHappening::day)).toList();
        reveal = new ReplayReveal(result, given.course().id(), given.course().name(), given.course().market(), given.course().invented(), days,
                figures.close(given.moment()), market, happenings,
                given.choices().stream().filter(choice -> choice.id().equals(given.answer())).findFirst().orElse(null),
                bought && own == null ? warrant(now, exit) : null, courses,
                ReplayRemarks.verdict(given, figures, result, courses, chosen), ReplayRemarks.of(given, figures, costs, result, factor, courses, chosen));
    }

    /** The user's trade made with a warrant, as it stands on a day with the share at this price. */
    private ReplayWarrant warrant(int day, double share) {
        boolean bought = boughtAt >= 0;
        return ReplayWarrant.of(figures, bought ? boughtAt : day, day, bought ? entry : share, share, given.exercise().days(), costs);
    }

    static boolean stopRight(boolean stopped, double exit, double last, double percent, double stopRange) {
        return stopped ? last <= exit : percent > 0 || stopRange <= WIDE_STOP;
    }

    private boolean sellingRight(int day, double exit, double last) {
        return day >= given.end() ? last >= 100 : last <= exit;
    }

    /** What chance makes of the case: its mean result in percent and how often it is right. */
    private double[] chance(double last, double range) {
        int moment = given.moment(), end = given.end();
        double sum = 0;
        int right = 0, tries = 0;
        switch (given.exercise().play()) {
            case NAME, PICK -> {
                return new double[] {Double.NaN, 1.0 / given.choices().size()};
            }
            // A coin decides whether to buy, and the day of the sale is drawn.
            case TRADE -> {
                for (int i = moment + 1; i <= end; i++, tries++) {
                    double percent = costs.result(100, price(figures.close(i)));
                    sum += percent;
                    if (percent > 0) right++;
                }
                double left = costs.result(100, last) <= 0 ? 1 : 0;
                return new double[] {sum / tries / 2, (right / (double) tries + left) / 2};
            }
            // A stop anywhere between 1 and 20 percent.
            case STOP -> {
                for (int distance = 1; distance <= 20; distance++, tries++) {
                    double at = 100.0 - distance;
                    Outcome outcome = withStop(figures, moment, end, at / factor);
                    double exit = price(outcome.exit()), percent = costs.result(100, exit);
                    sum += percent;
                    if (stopRight(outcome.stopped(), exit, last, percent, (100 - at) / range)) right++;
                }
            }
            // Sold on any of the days.
            case HOLD -> {
                for (int i = moment; i <= end; i++, tries++) {
                    double exit = price(figures.close(i));
                    sum += costs.result(entry, exit);
                    if (sellingRight(i, exit, last)) right++;
                }
            }
        }
        return new double[] {sum / tries, right / (double) tries};
    }

    /** Bought at the close of a day and left alone with a stop, all in the course's own prices. */
    static Outcome withStop(CourseFigures figures, int from, int end, double stop) {
        for (int i = from + 1; i <= end; i++) if (figures.low(i) <= stop) return new Outcome(i, Math.min(figures.open(i), stop), true);
        return new Outcome(end, figures.close(end), false);
    }

    // ---- what can be seen

    public ReplaySnapshot snapshot() {
        int until = over() ? given.end() : now;
        List<SeenBar> bars = new ArrayList<>(until - given.from() + 1);
        for (int i = given.from(); i <= until; i++) {
            bars.add(new SeenBar(i - given.moment(), price(figures.open(i)), price(figures.high(i)), price(figures.low(i)), price(figures.close(i)),
                    usualVolume > 0 ? figures.volume(i) / usualVolume * 100 : 0));
        }
        ReplaySnapshot.Position position = null;
        if (boughtAt >= 0) {
            double percent = over() ? reveal.result().percent() : costs.result(entry, price(figures.close(now)));
            position = new ReplaySnapshot.Position(boughtAt - given.moment(), entry, firstStop, percent, percent / ((entry - firstStop) / entry * 100));
        }
        ReplaySnapshot.Stake stake = null;
        if (given.exercise().play() != Play.NAME) {
            double today = price(figures.close(now));
            stake = new ReplaySnapshot.Stake(costs, position == null ? today : entry, stop, target,
                    over() || !given.exercise().trades() ? null : warrant(now, today), Math.min(AHEAD, given.end() - now));
        }
        return new ReplaySnapshot(given.exercise(), phase, bars, now - given.moment(), given.end() - given.moment(), given.span(),
                given.level() * factor, given.choices(), chosen, position, stop, target, stake, offers, event, reveal);
    }

    /** What a case hid; null until it is over. */
    public ReplayReveal reveal() {
        return reveal;
    }

    /** A price of the course as it is shown. */
    private double price(double own) {
        return own * factor;
    }
}
