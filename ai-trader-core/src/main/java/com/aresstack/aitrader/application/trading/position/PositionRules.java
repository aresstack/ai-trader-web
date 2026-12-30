package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.product.ProductReminders;
import com.aresstack.aitrader.application.trading.position.PositionNote.Step;
import com.aresstack.aitrader.application.trading.position.PositionNote.Topic;
import com.aresstack.aitrader.application.trading.position.PositionNote.Urgency;
import com.aresstack.aitrader.application.trading.position.PositionRange.Mark;
import com.aresstack.aitrader.application.trading.position.PositionRange.Origin;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.product.ReportOutcome;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * What is going on with a position and what helps. The user's own stop, target and plan come first; then what cannot
 * wait, such as the last days of a warrant or a barrier close by; then what the rules of the trade ideas advise.
 */
public final class PositionRules {
    /** A stop moves along only when that is worth a click, in percent of the price. */
    private static final double WORTH_MOVING = 0.5;
    /** Days before its last one in which a warrant has to be dealt with, or thought about. */
    private static final int LAST_DAYS = 3, LAST_WEEKS = 10;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    /** From two on, the days before that have names of their own. */
    private static final String[] NUMBERS = {"", "", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn", "elf", "zwölf"};

    /** @param rule what the user knows the exit rule by */
    public record PlanExit(String rule, ExitSignal signal) {
    }

    /**
     * Everything known about one position; what is unknown is {@code null}.
     *
     * @param product how it stands when it is a warrant or a certificate
     * @param plan    the trade plan it came from
     * @param exits   what the exit rules of that plan say
     * @param leave   last day on which the plan wanted to hold it
     * @param advised where the advice puts the stop, in the currency of the range
     * @param report  next quarterly figures of the company
     */
    public record Facts(OwnPosition position, ProductLink link, ProductSituation product, PositionRange range, TradePlan plan, List<PlanExit> exits, LocalDate leave,
                        PositionAdvice advice, BigDecimal advised, UpcomingEvent report, ProductReminders reminders, LocalDate today) {
        public Facts {
            Objects.requireNonNull(position, "position");
            Objects.requireNonNull(link, "link");
            Objects.requireNonNull(range, "range");
            exits = exits == null ? List.of() : List.copyOf(exits);
            Objects.requireNonNull(reminders, "reminders");
            Objects.requireNonNull(today, "today");
        }
    }

    private PositionRules() {
    }

    /** The first one says how the position stands; never empty. */
    public static List<PositionNote> notes(Facts facts) {
        return new Judgement(facts).notes();
    }

    private static final class Judgement {
        private final Facts facts;
        private final OwnPosition position;
        private final ProductSituation product;
        private final PositionRange range;
        private final PositionAdvice advice;
        /** What selling means here: with every piece in a waiting sale that order comes first. */
        private final Step selling;
        private final List<PositionNote> notes = new ArrayList<>();

        Judgement(Facts facts) {
            this.facts = facts;
            position = facts.position();
            product = facts.product();
            range = facts.range();
            advice = facts.advice();
            selling = position.quantity().signum() > 0 && position.sellable().signum() <= 0 ? Step.ORDERS : Step.SELL;
        }

        List<PositionNote> notes() {
            if (over()) return List.of(notes.getFirst());
            stop();
            plan();
            knockOut();
            target();
            time();
            expiry();
            advice();
            report();
            decay();
            running();
            hints();
            notes.sort(PositionNote.FIRST);
            return List.copyOf(notes);
        }

        // ── What the user has decided ───────────────────────────

        private void stop() {
            Mark stop = range.stop();
            if (stop == null) return;
            if (stop.origin() == Origin.ORDER) {
                // Of a warrant the order knows only its own price, the one of the share is worked out.
                if (position.price() != null && position.stop() != null && position.price().compareTo(position.stop()) <= 0) {
                    add(Topic.STOP, Urgency.LOOK, "Stopp erreicht", "Deine Verkaufsorder mit dem Stopp müsste jetzt ausgeführt werden.", Step.ORDERS);
                }
                return;
            }
            if (range.stopped()) {
                String where = range.now().compareTo(stop.price()) == 0 ? "erreicht" : range.rising() ? "unterschritten" : "überschritten";
                add(Topic.STOP, Urgency.ACT, "Stopp " + where, standsAt() + ", dein Stopp liegt bei " + price(stop.price()) + ".", selling);
            }
        }

        private void target() {
            Mark target = range.target();
            if (target == null) return;
            if (target.origin() == Origin.ORDER) {
                if (position.price() != null && position.target() != null && position.price().compareTo(position.target()) >= 0) {
                    add(Topic.TARGET, Urgency.LOOK, "Ziel erreicht", "Deine Verkaufsorder am Ziel müsste jetzt ausgeführt werden.", Step.ORDERS);
                }
            } else if (range.reached()) {
                add(Topic.TARGET, Urgency.ACT, "Ziel erreicht", standsAt() + ", dein Ziel war " + price(target.price())
                        + ". Verkaufen, oder den Stopp nachziehen und weiterlaufen lassen.", selling);
            }
        }

        private void plan() {
            if (facts.plan() != null && facts.plan().current().state() == ThesisState.REFUTED) {
                add(Topic.REFUTED, Urgency.ACT, "Idee widerlegt", "Du hast den Grund für diesen Kauf für widerlegt erklärt, hältst die Position aber noch.", selling);
            }
            for (PlanExit exit : facts.exits()) {
                ExitSignal signal = exit.signal();
                String why = "„" + exit.rule() + "“" + (signal.explanation().isEmpty() ? " hat angeschlagen." : ": " + signal.explanation().getFirst());
                switch (signal.intent()) {
                    // These are told below, from the plan and from the product itself.
                    case THESIS_EXIT, PRODUCT_TERMINATION, ENTRY, MANUAL_EXIT -> { }
                    case TIME_EXIT -> {
                        if (signal.forced()) add(Topic.TIME_UP, Urgency.ACT, "Geplante Zeit ist um", why, selling);
                        else add(Topic.WARNING, Urgency.LOOK, "Es tut sich nichts", why, Step.CHART);
                    }
                    case PARTIAL_PROFIT -> part("Teilgewinn mitnehmen", why, signal.quantity());
                    default -> {
                        if (signal.forced() || signal.intent() != OrderIntent.PATTERN_EXIT) add(Topic.PLAN_EXIT, Urgency.ACT, "Dein Plan sagt: verkaufen", why, selling);
                        else add(Topic.WARNING, Urgency.LOOK, "Warnung aus deinem Plan", why, Step.CHART);
                    }
                }
            }
        }

        private void time() {
            LocalDate leave = facts.leave();
            if (leave == null || has(Topic.TIME_UP) || has(Topic.REFUTED)) return;
            if (leave.isBefore(facts.today())) {
                add(Topic.TIME_UP, Urgency.ACT, "Geplante Zeit ist um", "Laut Handelsplan wolltest du spätestens am " + DAY.format(leave)
                        + " verkauft haben. Verkaufen, oder den Plan bewusst verlängern.", selling);
            } else if (leave.equals(facts.today())) {
                add(Topic.TIME_UP, Urgency.LOOK, "Letzter geplanter Tag", "Laut Handelsplan willst du heute verkaufen.", selling);
            }
        }

        // ── What a warrant brings along ─────────────────────────

        /** Nothing else matters once the product has come to its end. */
        private boolean over() {
            if (product == null) return false;
            boolean ended = facts.link().ended(facts.today());
            if (!ended && !product.knockedOut()) return false;
            add(Topic.OVER, Urgency.LOOK, ended ? "Abgelaufen" : "Ausgeknockt", ProductText.sentence(product), Step.NONE);
            return true;
        }

        private void knockOut() {
            if (product == null || !facts.link().type().hasBarrier() || facts.reminders().barrier() <= 0) return;
            product.barrier().map(ProductSituation.Level::move).map(move -> Math.abs(move.doubleValue() * 100)).filter(way -> way <= facts.reminders().barrier())
                    .ifPresent(way -> add(Topic.KNOCK_OUT, Urgency.ACT, "Nur noch " + AlertText.percent(way) + " bis zum Knock-out",
                            ProductText.barrier(product).orElse(""), selling));
        }

        private void expiry() {
            OptionalLong days = product == null ? OptionalLong.empty() : product.daysLeft();
            if (days.isEmpty()) return;
            long left = days.getAsLong();
            boolean change = advice != null && advice.action() == PositionAdvice.Action.SWITCH;
            if (left <= Math.max(LAST_DAYS, facts.reminders().expiryDays())) {
                Urgency urgency = left <= LAST_DAYS ? Urgency.ACT : left <= LAST_WEEKS || change ? Urgency.LOOK : Urgency.HINT;
                add(Topic.EXPIRY, urgency, "Verfall " + in(left), change ? advice.sentence() : ProductText.sentence(product), Step.SUCCESSOR);
            } else if (change) {
                add(Topic.EXPIRY, Urgency.LOOK, PositionAdvice.Action.SWITCH.label(), advice.sentence(), Step.SUCCESSOR);
            }
        }

        private void decay() {
            if (product == null || has(Topic.EXPIRY) || facts.reminders().decay() <= 0) return;
            product.lossPerDayShare().map(share -> share.doubleValue() * 100).filter(loss -> loss >= facts.reminders().decay())
                    .ifPresent(loss -> add(Topic.DECAY, Urgency.LOOK, "Zeitwert schmilzt", ProductText.sentence(product), Step.SUCCESSOR));
        }

        // ── What others say ─────────────────────────────────────

        private void advice() {
            if (advice == null) return;
            // With a sale due already the advice would only say it again.
            boolean due = notes.stream().anyMatch(note -> note.step() == selling);
            if (advice.action() == PositionAdvice.Action.EXIT && !due) {
                add(Topic.EXIT, Urgency.LOOK, PositionAdvice.Action.EXIT.label(), advice.sentence(), selling);
            } else if (advice.action() == PositionAdvice.Action.TAKE_PARTIAL && !due && !has(Topic.PARTIAL)) {
                part(PositionAdvice.Action.TAKE_PARTIAL.label(), advice.sentence(), null);
            }
        }

        private void report() {
            if (facts.report() == null || facts.reminders().reportDays() <= 0) return;
            long days = ChronoUnit.DAYS.between(facts.today(), facts.report().day());
            if (days < 0 || days > facts.reminders().reportDays()) return;
            // A warrant can fall although the share has risen: with the figures the jump everybody expects goes out of its price.
            String outcome = product == null ? "" : facts.report().outcome(product).map(ReportOutcome::sentence).orElse("");
            add(Topic.REPORT, Urgency.LOOK, facts.report().title() + " " + in(days),
                    (without(facts.report().sentence(), facts.report().title(), in(days)) + " " + outcome).strip(), Step.EVENT);
        }

        /** The sentence without the words it begins with that the title has said. */
        private static String without(String sentence, String... said) {
            String rest = sentence;
            for (String words : said) if (rest.startsWith(words)) rest = rest.substring(words.length()).strip();
            rest = rest.startsWith(".") || rest.startsWith(",") ? rest.substring(1).strip() : rest;
            return rest.isEmpty() ? "" : Character.toUpperCase(rest.charAt(0)) + rest.substring(1);
        }

        // ── When nothing is the matter ──────────────────────────

        private void running() {
            Mark stop = range.stop();
            OptionalDouble toStop = range.toStop(), toTarget = range.toTarget();
            if (range.nearStop()) {
                add(Topic.NEAR_STOP, Urgency.LOOK, "Kurz vor dem Stopp", "Noch " + AlertText.percent(toStop.getAsDouble()) + " bis zu deinem Stopp bei "
                        + price(stop.price()) + ".", Step.CHART);
            }
            if (range.now() == null && position.value() == null) {
                String gap = product == null ? "" : product.gap();
                add(Topic.NO_PRICE, Urgency.CALM, "Kein Kurs", gap.isEmpty() ? "Für diesen Wert kommt gerade kein Kurs." : gap, Step.NONE);
                return;
            }
            List<String> way = new ArrayList<>();
            if (toTarget.isPresent() && toTarget.getAsDouble() > 0) way.add("Noch " + AlertText.percent(toTarget.getAsDouble()) + " bis zum Ziel");
            if (toStop.isPresent() && toStop.getAsDouble() > 0) way.add((way.isEmpty() ? "Noch " : "") + AlertText.percent(toStop.getAsDouble()) + " bis zum Stopp");
            else if (stop == null) way.add((way.isEmpty() ? "K" : "k") + "ein Stopp gesetzt");
            boolean planned = facts.plan() != null && facts.plan().current().state() == ThesisState.ACTIVE;
            add(Topic.RUNNING, Urgency.CALM, planned ? "Läuft nach Plan" : "Läuft", way.isEmpty() ? "" : String.join(", ", way) + ".", Step.NONE);
        }

        private void hints() {
            BigDecimal advised = facts.advised();
            boolean sensible = advised != null && range.now() != null && (range.rising() ? advised.compareTo(range.now()) < 0 : advised.compareTo(range.now()) > 0);
            if (range.stop() == null) {
                // Without a price there is nothing to hold a stop against.
                if (range.now() == null) return;
                boolean said = sensible && advice != null && advice.action() == PositionAdvice.Action.TRAIL_STOP && advice.position().stop() == null;
                String text = said ? advice.sentence() : sensible ? "Sinnvoll wären " + price(advised) + "." : "Leg fest, bei welchem Kurs du aussteigst, bevor es so weit ist.";
                notes.add(new PositionNote(Topic.NO_STOP, Urgency.HINT, "Kein Stopp gesetzt", text, Step.STOP, sensible ? advised : null, null));
                return;
            }
            // With the price still where it was when the user set it, another opinion is no reason to move it.
            if (!sensible || range.stopped() || range.stop().from() != null && gained(range.stop().from(), range.now()) < WORTH_MOVING) return;
            if (gained(range.stop().price(), advised) < WORTH_MOVING) return;
            notes.add(new PositionNote(Topic.TRAIL, Urgency.HINT, "Stopp nachziehen", "Dein Stopp kann von " + price(range.stop().price()) + " auf " + price(advised) + " mit.",
                    Step.STOP, advised, null));
        }

        /** How much better the second price is for the position than the first, in percent of the present one. */
        private double gained(BigDecimal before, BigDecimal after) {
            return (after.doubleValue() - before.doubleValue()) / range.now().doubleValue() * 100 * (range.rising() ? 1 : -1);
        }

        // ── Words ───────────────────────────────────────────────

        private void add(Topic topic, Urgency urgency, String title, String text, Step step) {
            notes.add(new PositionNote(topic, urgency, title, text, step));
        }

        /** @param pieces how many the rule wants sold; {@code null} for half of them */
        private void part(String title, String text, BigDecimal pieces) {
            BigDecimal all = position.sellable(), half = all.divide(BigDecimal.TWO, 0, RoundingMode.DOWN);
            BigDecimal some = pieces == null ? half : pieces.min(all);
            boolean one = some.signum() <= 0;
            notes.add(new PositionNote(Topic.PARTIAL, Urgency.LOOK, title, text, one ? selling : Step.SELL_PART, null, one ? null : some));
        }

        private boolean has(Topic topic) {
            return notes.stream().anyMatch(note -> note.topic() == topic);
        }

        private String standsAt() {
            String what = range.underlying() ? ProductText.underlying(facts.link().subject()) : facts.link().product() ? ProductText.product(facts.link())
                    : ProductText.underlying(position.instrument());
            return Character.toUpperCase(what.charAt(0)) + what.substring(1) + " steht bei " + price(range.now());
        }

        private String price(BigDecimal value) {
            return AlertText.price(value, range.currency());
        }

        /** "heute", "morgen", "in neun Tagen". */
        private static String in(long days) {
            return days <= 0 ? "heute" : days == 1 ? "morgen" : "in " + (days < NUMBERS.length ? NUMBERS[(int) days] : Long.toString(days)) + " Tagen";
        }
    }
}
