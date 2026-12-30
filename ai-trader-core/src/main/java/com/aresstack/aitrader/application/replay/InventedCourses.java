package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.ReplayBar;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayHappening;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * Courses of companies that never existed, for the demo mode and for a program without prices.
 * They behave the way shares do: calm and nervous weeks follow each other, trends change without
 * notice, figures come out four times a year and make the price jump, now and then one collapses
 * within days, and a common market pulls them all along. After a collapse a little more than half
 * of them recover; heavier turnover at the low makes that a little more likely, not certain.
 *
 * <p>The same cast always gives the same courses.
 */
public final class InventedCourses implements ReplayLibrary {
    /**
     * One company.
     *
     * @param good what happens to it when the price jumps up, in a few words
     * @param bad  what makes it collapse
     */
    public record Share(String id, String name, List<String> good, List<String> bad) {
        public Share {
            good = List.copyOf(good);
            bad = List.copyOf(bad);
        }
    }

    /**
     * @param first        first trading day
     * @param days         trading days of each course
     * @param goodFigures  what is said of quarterly figures the price rises after; likewise {@code badFigures}
     * @param marketFalls  what is said when all prices fall
     */
    public record Cast(long seed, LocalDate first, int days, List<Share> shares, List<String> goodFigures, List<String> badFigures,
                       List<String> marketFalls) {
        public Cast {
            shares = List.copyOf(shares);
            goodFigures = List.copyOf(goodFigures);
            badFigures = List.copyOf(badFigures);
            marketFalls = List.copyOf(marketFalls);
        }
    }

    private enum Phase { UP, SIDE, DOWN }

    private static final int QUARTER = 63;
    /** How often a collapsed share comes back. */
    private static final double RECOVERS = 0.55;

    private final Cast cast;
    private final LocalDate[] calendar;
    private final double[] market;
    private final List<ReplayHappening> marketHappenings = new ArrayList<>();

    public InventedCourses(Cast cast) {
        this.cast = cast;
        this.calendar = calendar(cast.first(), cast.days());
        this.market = market(new Random(cast.seed()));
    }

    @Override public List<Entry> entries() {
        return cast.shares().stream().map(share -> new Entry(share.id(), share.name())).toList();
    }

    @Override public Optional<ReplayCourse> course(Entry entry) {
        for (int i = 0; i < cast.shares().size(); i++) {
            Share share = cast.shares().get(i);
            if (share.id().equals(entry.id())) return Optional.of(new Life(share, new Random(cast.seed() + 7919L * (i + 1))).live());
        }
        return Optional.empty();
    }

    private static LocalDate[] calendar(LocalDate first, int days) {
        LocalDate[] calendar = new LocalDate[days];
        LocalDate day = first;
        for (int i = 0; i < days; day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            if (day.getDayOfYear() == 1 || day.getMonthValue() == 12 && day.getDayOfMonth() == 25) continue;
            calendar[i++] = day;
        }
        return calendar;
    }

    /** Daily moves of the market as a whole, in logarithms; every two or three years it falls sharply for some weeks. */
    private double[] market(Random random) {
        double[] moves = new double[cast.days()];
        int fall = 0, until = 380 + random.nextInt(250);
        for (int i = 0; i < moves.length; i++) {
            if (fall == 0 && i >= until) {
                fall = 12 + random.nextInt(14);
                until = i + 480 + random.nextInt(380);
                marketHappenings.add(new ReplayHappening(calendar[i], one(cast.marketFalls(), random, "Alle Börsen fallen")));
            }
            double drift = 0.0004;
            if (fall > 0) {
                drift = -0.011;
                fall--;
            } else if (i > 40 && sum(moves, i - 25, i) < -0.08) {
                drift = 0.0035;
            }
            moves[i] = drift + random.nextGaussian() * (fall > 0 ? 0.016 : 0.0068);
        }
        return moves;
    }

    private static double sum(double[] values, int from, int to) {
        double sum = 0;
        for (int i = Math.max(0, from); i < to; i++) sum += values[i];
        return sum;
    }

    private static String one(List<String> of, Random random, String otherwise) {
        return of.isEmpty() ? otherwise : of.get(random.nextInt(of.size()));
    }

    /** The course of one share, day after day. */
    private final class Life {
        private final Share share;
        private final Random random;
        private final double calm;
        private final double beta;
        private final double usualVolume;
        private final List<ReplayBar> bars = new ArrayList<>();
        private final List<ReplayHappening> happenings = new ArrayList<>(marketHappenings);
        private double price;
        private double variance;
        private Phase phase;
        private int left;
        private double drift;
        private double centre;
        /** Aftermath of a jump: figures keep working for some weeks. */
        private double echo;
        private int echoLeft;
        private int collapse;
        private double perDay;
        private boolean recovers;
        private double lost;

        Life(Share share, Random random) {
            this.share = share;
            this.random = random;
            this.calm = 0.009 + random.nextDouble() * 0.010;
            this.beta = 0.6 + random.nextDouble() * 0.8;
            this.usualVolume = Math.exp(12 + random.nextDouble() * 3);
            this.price = Math.exp(Math.log(18) + random.nextDouble() * Math.log(10));
            this.variance = calm * calm;
            enter(Phase.values()[random.nextInt(3)], 40 + random.nextInt(90));
        }

        ReplayCourse live() {
            int figures = 20 + random.nextInt(QUARTER);
            for (int i = 0; i < cast.days(); i++) {
                double jump = 0, crowd = 1, lastDay = 0;
                if (i == figures) {
                    figures += QUARTER - 1 + random.nextInt(3);
                    jump = figures(i);
                    crowd = 2.2 + Math.abs(jump) * 18;
                } else if (collapse == 0 && i > 60 && random.nextDouble() < 1 / 400.0) {
                    collapse = 4 + random.nextInt(9);
                    recovers = random.nextDouble() < RECOVERS;
                    lost = 0.16 + random.nextDouble() * 0.2;
                    perDay = -lost / collapse;
                    jump = perDay * (0.6 + random.nextDouble());
                    variance = Math.max(variance, 4.4 * calm * calm);
                    happenings.add(new ReplayHappening(calendar[i], one(share.bad(), random, "Schlechte Nachrichten")));
                }
                double pull = drift;
                if (collapse > 0) {
                    pull = perDay * (0.1 + 1.8 * random.nextDouble());
                    crowd = Math.max(crowd, 1.6 + random.nextDouble() * 1.6);
                    if (--collapse == 0) {
                        // The last sellers give up: more often and more loudly before a recovery.
                        lastDay = random.nextDouble() < (recovers ? 0.68 : 0.42) ? 1 : -1;
                        crowd = (recovers ? 3.0 : 2.3) * (0.75 + random.nextDouble() * 0.6);
                        aftermath();
                    }
                } else {
                    if (phase == Phase.SIDE) pull += -0.05 * (Math.log(price) - centre);
                    if (echoLeft > 0) {
                        pull += echo;
                        echoLeft--;
                    }
                    if (--left <= 0) turn(i);
                }
                day(i, pull, jump, crowd, lastDay);
            }
            return new ReplayCourse(share.id(), share.name(), "Übungsbörse", true, bars, happenings);
        }

        /** Quarterly figures: a jump at the open, up or down, and some weeks in which it keeps working. */
        private double figures(int i) {
            double lean = phase == Phase.UP ? 0.35 : phase == Phase.DOWN ? -0.35 : 0;
            double jump = (random.nextGaussian() + lean) * 0.042;
            if (Math.abs(jump) > 0.02) {
                happenings.add(new ReplayHappening(calendar[i], jump > 0 ? one(cast.goodFigures(), random, "Gute Quartalszahlen")
                        : one(cast.badFigures(), random, "Schwache Quartalszahlen")));
                echo = jump * 0.018;
                echoLeft = 25;
            } else {
                happenings.add(new ReplayHappening(calendar[i], "Quartalszahlen wie erwartet"));
            }
            return jump;
        }

        private void aftermath() {
            if (recovers) {
                int days = 35 + random.nextInt(55);
                enter(Phase.UP, days);
                drift = lost * (0.45 + random.nextDouble() * 0.7) / days;
            } else if (random.nextDouble() < 0.6) {
                enter(Phase.DOWN, 35 + random.nextInt(50));
            } else {
                enter(Phase.SIDE, 40 + random.nextInt(50));
            }
        }

        private void turn(int i) {
            double next = random.nextDouble();
            Phase chosen = switch (phase) {
                case SIDE -> next < 0.55 ? Phase.UP : next < 0.85 ? Phase.DOWN : Phase.SIDE;
                case UP -> next < 0.55 ? Phase.SIDE : next < 0.8 ? Phase.DOWN : Phase.UP;
                case DOWN -> next < 0.5 ? Phase.SIDE : next < 0.9 ? Phase.UP : Phase.DOWN;
            };
            // Out of a range upwards there is often a reason one can read about.
            if (phase == Phase.SIDE && chosen == Phase.UP && random.nextDouble() < 0.4) {
                happenings.add(new ReplayHappening(calendar[i], one(share.good(), random, "Gute Nachrichten")));
            }
            enter(chosen, 35 + random.nextInt(110));
        }

        private void enter(Phase chosen, int days) {
            phase = chosen;
            left = days;
            centre = Math.log(price);
            drift = switch (chosen) {
                case UP -> 0.0014 + random.nextDouble() * 0.0018;
                case SIDE -> 0;
                case DOWN -> -0.0011 - random.nextDouble() * 0.0015;
            };
        }

        /** @param lastDay 1 when the day closes well above its low, -1 when it closes at it, 0 for an ordinary one */
        private void day(int i, double pull, double jump, double crowd, double lastDay) {
            double sigma = Math.sqrt(variance);
            double noise = random.nextGaussian() * sigma * (random.nextInt(25) == 0 ? 2.1 : 1);
            double before = price;
            double open = before * Math.exp(jump + random.nextGaussian() * sigma * 0.3);
            double close = before * Math.exp(jump + pull + beta * market[i] + noise);
            double high = Math.max(open, close) * Math.exp(Math.abs(random.nextGaussian()) * sigma * 0.75);
            double low = Math.min(open, close) * Math.exp(-Math.abs(random.nextGaussian()) * sigma * 0.75);
            if (lastDay > 0) low = Math.min(low, close * (1 - 0.02 - random.nextDouble() * 0.03));
            if (lastDay < 0) close = Math.min(close, low * (1 + 0.15 * sigma));
            double moved = Math.abs(Math.log(close / before)) / sigma;
            double volume = usualVolume * Math.exp(random.nextGaussian() * 0.22) * (0.8 + 0.22 * moved) * crowd;
            bars.add(new ReplayBar(calendar[i], cents(open), cents(high), cents(low), cents(close), Math.round(volume)));
            price = Math.max(1, close);
            // Nervous days are followed by nervous ones, and it takes weeks until calm returns.
            double surprise = Math.min(0.09, Math.abs(noise + jump * 0.5 + (collapse > 0 ? pull * 0.5 : 0)));
            variance = 0.06 * calm * calm + 0.09 * surprise * surprise + 0.85 * variance;
        }

        private static double cents(double value) {
            return Math.max(0.01, Math.round(value * 100) / 100.0);
        }
    }
}
