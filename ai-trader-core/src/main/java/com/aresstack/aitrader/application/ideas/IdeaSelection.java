package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.RefusedIdea;
import com.aresstack.aitrader.domain.ideas.ScoreLine;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Decides which candidates become ideas, in stages, the same way for every source and every author:
 *
 * <ol>
 *   <li>everything found about one security in one direction is put together;</li>
 *   <li>hard exclusions: a rule that has clearly lost money so far, too little traded, a penny stock, a quarterly
 *       report within two trading days, too wide a gap between bid and ask, a stop closer than the price moves on an
 *       ordinary day, a chance below twice the risk;</li>
 *   <li>points: reasons of different origin count fully, each further one of the same origin half of the one before,
 *       because five signs in one chart are not five independent signs; a measured advantage adds, objections
 *       subtract;</li>
 *   <li>at most {@value #MOST} ideas, at most {@value #PER_SECTOR} of one branch.</li>
 * </ol>
 *
 * Every step leaves its figure behind, so the window can answer "Why is this here?" and "Why is that not?".
 */
public final class IdeaSelection {
    /** Ideas shown at the same time. */
    public static final int MOST = 5;
    public static final int PER_SECTOR = 2;
    /** Securities that "almost" qualify, shown at the same time. */
    public static final int MOST_WATCHED = 6;
    /** How many times the risk the chance has to be. */
    public static final double RATIO = 2;
    /** Points an idea needs; below that nothing suggests itself. */
    public static final int ENOUGH_POINTS = 40;
    /** The rule by which a good idea finds no place among the few. */
    public static final String OUTDONE = "Für andere spricht mehr";
    /** Traded per day in the home currency; below that one does not get out again easily. */
    static final double LEAST_TURNOVER = 2_000_000;
    static final double WIDEST_SPREAD = 0.6;
    static final int REPORT_SESSIONS = 2;
    static final int LEAST_BARS = 60;
    /** What the selection says itself, worked out anew each time. */
    private static final String DATES = "termine", PLAN = "plan", MEASURED = "messung";
    static final Set<String> OWN_WORDS = Set.of(DATES, PLAN, MEASURED);
    /** Ideas on show give way only to clearly better ones, so that the list does not turn over with every new price. */
    private static final int STANDING = 10;
    /** How far below the price a better entry may lie to be worth waiting for, in percent. */
    private static final double WAIT_PERCENT = 6;

    /**
     * What the decision needs besides the candidates.
     *
     * @param sourceName what the user calls an idea source
     * @param weights    how much each source counts
     * @param aside      ideas the user put aside, the reasons make similar ones rarer
     * @param held       keys of the securities the user holds already
     * @param newId      gives a new idea its id
     */
    public record Context(Instant now, IdeaPreferences preferences, IdeaFacts facts, IdeaPlanner planner, Function<String, String> sourceName,
                          Function<String, SourceWeight> weights, Collection<IdeaEntry> aside, Set<String> held,
                          Function<TradeIdea.Key, String> newId) {
        LocalDate today(IdeaSecurity security) {
            return MarketDays.today(security.market(), now);
        }

        /** The same for one idea with a holding time of its own, whatever the user wants new ones for. */
        Context over(Horizon horizon) {
            return new Context(now, new IdeaPreferences(preferences.markets(), preferences.ownLists(), Set.of(horizon), preferences.product(), preferences.falling()),
                    facts, planner, sourceName, weights, aside, held, newId);
        }
    }

    /** Everything found about one security in one direction. */
    public static final class Draft {
        private final IdeaSecurity security;
        private final IdeaDirection direction;
        private final List<Candidate> parts = new ArrayList<>();

        private Draft(IdeaSecurity security, IdeaDirection direction) {
            this.security = security;
            this.direction = direction;
        }

        public IdeaSecurity security() {
            return security;
        }

        public IdeaDirection direction() {
            return direction;
        }

        public List<Candidate> parts() {
            return List.copyOf(parts);
        }

        /** The strongest candidate that can carry an idea; empty when all of them only support. */
        public Optional<Candidate> lead(Context context) {
            return strongest(context, Candidate.Role.LEAD);
        }

        Optional<Candidate> watched(Context context) {
            return strongest(context, Candidate.Role.WATCH);
        }

        private Optional<Candidate> strongest(Context context, Candidate.Role role) {
            return able(context, role).filter(part -> !loses(part, context))
                    .max(Comparator.comparingDouble(part -> part.points() * context.weights().apply(part.source()).factor()));
        }

        boolean able(Context context) {
            return lead(context).isPresent() || watched(context).isPresent();
        }

        private Stream<Candidate> able(Context context, Candidate.Role role) {
            return parts.stream().filter(part -> part.role() == role && !context.weights().apply(part.source()).off()
                    && context.preferences().horizons().contains(part.horizon()));
        }

        /** A rule that has clearly lost money carries nothing, unless the user insists on its source. */
        private static boolean loses(Candidate part, Context context) {
            return part.record() != null && part.record().losing() && !context.weights().apply(part.source()).insisted();
        }

        /** The rule that would have carried an idea if it had not lost money so far. */
        Optional<Candidate> losing(Context context) {
            return able(context, Candidate.Role.LEAD).filter(part -> loses(part, context)).max(Comparator.comparingInt(Candidate::points));
        }

        /** A first impression, for the choice of the few that are looked at closely. */
        int impression(Context context) {
            return points(this, context).stream().mapToInt(ScoreLine::points).sum();
        }
    }

    /** What became of a draft: an idea, or a refusal that may leave something to wait for. */
    public record Decision(TradeIdea idea, RefusedIdea refused, WatchIdea watch) {
        static Decision yes(TradeIdea idea) {
            return new Decision(idea, null, null);
        }

        static Decision no(RefusedIdea refused, WatchIdea watch) {
            return new Decision(null, refused, watch);
        }
    }

    private IdeaSelection() {
    }

    /** Stage one: puts together what several sources found about the same security. */
    public static List<Draft> drafts(Collection<Candidate> candidates) {
        Map<String, Draft> drafts = new LinkedHashMap<>();
        for (Candidate candidate : candidates) {
            drafts.computeIfAbsent(candidate.security().key() + "|" + candidate.direction(),
                    key -> new Draft(candidate.security(), candidate.direction())).parts.add(candidate);
        }
        return new ArrayList<>(drafts.values());
    }

    /** The drafts worth a closer look, best first: those with a lead, and those that wait for a price. */
    public static List<Draft> shortlist(Collection<Draft> drafts, Context context, int most) {
        Comparator<Draft> best = Comparator.comparingInt((Draft draft) -> draft.impression(context)).reversed().thenComparing(draft -> draft.security().name());
        // Those of a losing rule come last; they are looked at only to say why they are not proposed.
        return drafts.stream().filter(draft -> draft.able(context) || draft.losing(context).isPresent())
                .sorted(Comparator.comparing((Draft draft) -> !draft.able(context)).thenComparing(best)).limit(most).toList();
    }

    /** Stages two and three for one security. */
    public static Decision decide(Draft draft, IdeaStock stock, Context context) {
        return decide(draft, stock, context, true);
    }

    /**
     * The same stages for an idea that was written down before, made of its own marks. Between the bell and the next morning bid and ask lie far
     * apart everywhere; that ends no idea.
     */
    static Decision stands(Draft draft, IdeaStock stock, Context context) {
        return decide(draft, stock, context, false);
    }

    /** @param entering whether the gap between bid and ask counts, as for somebody who buys at this moment */
    private static Decision decide(Draft draft, IdeaStock stock, Context context, boolean entering) {
        IdeaSecurity security = draft.security();
        List<String> sources = sources(draft, null);
        Optional<Candidate> lead = draft.lead(context);
        List<String> checks = new ArrayList<>();
        Optional<RefusedIdea> refusal = basics(security, stock, context, checks, sources);
        if (refusal.isPresent()) return Decision.no(refusal.get(), null);
        if (lead.isEmpty()) {
            Optional<Candidate> losing = draft.watched(context).isPresent() ? Optional.empty() : draft.losing(context);
            if (losing.isPresent()) {
                TrackRecord record = losing.get().record();
                return refuse(security, "Hat bisher Geld gekostet", context.sourceName().apply(losing.get().source()) + ": in " + IdeaText.number(record.cases(), 0)
                        + " früheren Fällen im Mittel " + IdeaText.percent(record.mean()) + " nach Kosten", sources);
            }
            return Decision.no(new RefusedIdea(security, "Noch nicht so weit", "", sources), waiting(draft, stock, context));
        }

        BigDecimal price = stock.price().orElseThrow();
        Candidate carrier = lead.get();
        PriceLevels wanted = carrier.levels();
        String lapses = carrier.lapses();
        if (wanted == null || lapses.isBlank()) {
            Optional<IdeaPlanner.Plan> plan = context.planner().plan(stock, draft.direction(), carrier.horizon());
            if (wanted == null) {
                if (plan.isEmpty()) return refuse(security, "Kein Plan möglich", "Aus dem Kursverlauf ergeben sich kein Stopp und kein Ziel", sources);
                wanted = plan.get().levels();
            }
            if (lapses.isBlank()) lapses = plan.map(IdeaPlanner.Plan::lapses).orElse("");
        }

        LocalDate today = context.today(security);
        IdeaFacts.Dates dates = context.facts().dates(security, today, MarketDays.plus(security.market(), today, carrier.horizon().sessions()));
        if (dates.nextReport() != null && !dates.nextReport().isBefore(today)
                && MarketDays.between(security.market(), today, dates.nextReport()) <= REPORT_SESSIONS) {
            return refuse(security, "Zahlen stehen bevor", "Quartalszahlen " + IdeaText.ahead(dates.nextReport(), today)
                    + ", der Kurs kann über Stopp und Ziel springen", sources);
        }
        checks.add(dates.nextReport() == null ? "Termin der nächsten Quartalszahlen nicht bekannt"
                : "Nächste Quartalszahlen " + IdeaText.ahead(dates.nextReport(), today));

        Optional<IdeaFacts.Quote> quote = context.facts().quote(security);
        if (quote.isPresent() && quote.get().last() != null && quote.get().last().signum() > 0) price = quote.get().last();
        Optional<PriceLevels> now = wanted.from(price);
        if (now.isEmpty()) {
            return refuse(security, "Schon vorbei", wanted.stopReached(price) ? "Der Kurs steht schon am Stopp von " + IdeaText.price(wanted.stop(), security.currency())
                    : "Der Kurs steht schon am Ziel von " + IdeaText.price(wanted.target(), security.currency()), sources);
        }
        PriceLevels levels = now.get();
        // Right above its stop an idea seems to risk next to nothing, but the next ordinary day ends it.
        double usual = stock.usualDay().orElse(0), room = Math.abs(price.doubleValue() - levels.stop().doubleValue());
        if (room < usual * (carrier.horizon() == Horizon.DAYS ? 0.7 : 1)) {
            return refuse(security, "Zu nah am Stopp", "Bis zum Stopp von " + IdeaText.price(levels.stop(), security.currency()) + " sind es nur "
                    + IdeaText.share(room / price.doubleValue() * 100) + ", an einem üblichen Tag bewegt sich der Kurs um "
                    + IdeaText.share(usual / price.doubleValue() * 100), sources);
        }
        if (levels.ratio() < RATIO) {
            return Decision.no(new RefusedIdea(security, "Chance zu klein", IdeaText.odds(levels) + ": nur " + IdeaText.ratio(levels), sources),
                    betterEntry(draft, carrier, levels, price, stock, context));
        }
        checks.add("Chance " + IdeaText.ratio(levels));
        OptionalDouble spread = quote.map(IdeaFacts.Quote::spreadPercent).orElse(OptionalDouble.empty());
        if (entering && spread.isPresent() && spread.getAsDouble() > WIDEST_SPREAD) {
            return refuse(security, "Spanne zu groß", "Zwischen Geld- und Briefkurs liegen " + IdeaText.share(spread.getAsDouble()), sources);
        }
        checks.add(spread.isPresent() ? "Geld und Brief liegen " + IdeaText.number(spread.getAsDouble(), 2) + " % auseinander"
                : "Geld- und Briefkurs gerade nicht bekannt");

        List<IdeaReason> objections = objections(draft, dates, today, levels, carrier.record(), context.preferences().product());
        List<ScoreLine> score = score(draft, carrier.record(), levels, objections, context);
        int points = score.stream().mapToInt(ScoreLine::points).sum();
        if (points < ENOUGH_POINTS) {
            return refuse(security, "Zu wenig spricht dafür", points + " von " + ENOUGH_POINTS + " nötigen Punkten", sources);
        }
        List<IdeaReason> reasons = reasons(draft, carrier, context);
        long origins = reasons.stream().map(IdeaReason::origin).distinct().count();
        boolean proven = carrier.record() != null && carrier.record().proven();
        if (origins < 2 && !proven) {
            return refuse(security, "Nur ein Grund", "Es gibt nur einen Grund, und ein Vorteil ist dafür nicht gemessen", sources);
        }
        var last = stock.last().orElseThrow();
        List<IdeaDate> known = new ArrayList<>(dates.dates());
        for (Candidate part : draft.parts()) part.dates().stream().filter(date -> !known.contains(date)).forEach(known::add);
        known.sort(Comparator.comparing(IdeaDate::day));
        return Decision.yes(new TradeIdea(context.newId().apply(new TradeIdea.Key(security, draft.direction(), today)), security, carrier.horizon(),
                context.now(), last.session(), last.close(), levels, reasons.get(0).text(), reasons, objections, lapses, known, carrier.record(),
                sources(draft, carrier), TradeIdea.RULES, score, checks,
                TypicalProducts.Need.of(stock, levels, carrier.horizon(), today, context.facts()).map(TypicalProducts::all).orElse(List.of())));
    }

    /** The exclusions that need nothing but the stored prices and what the user said. */
    private static Optional<RefusedIdea> basics(IdeaSecurity security, IdeaStock stock, Context context, List<String> checks, List<String> sources) {
        for (IdeaEntry entry : context.aside()) {
            if (entry.dislike() == Dislike.COMPANY && entry.idea().security().same(security)) {
                return no(security, "Von dir ausgeblendet", "Du wolltest zu dieser Firma keine Ideen mehr sehen", sources);
            }
        }
        if (context.held().contains(security.key())) return no(security, "Schon im Depot", "Du hältst den Wert bereits, siehe „Halten oder Verkaufen“", sources);
        if (stock.size() < LEAST_BARS) return no(security, "Zu kurze Kursgeschichte", "Nur " + stock.size() + " Handelstage bekannt", sources);
        BigDecimal price = stock.price().orElseThrow();
        String currency = security.currency();
        double penny = "USD".equals(currency) ? 5 : 2;
        if (price.doubleValue() < penny) {
            return no(security, "Pennystock", "Der Kurs von " + IdeaText.price(price, currency) + " liegt unter " + IdeaText.number(penny, 0)
                    + ("USD".equals(currency) ? " $" : " €"), sources);
        }
        Optional<Double> turnover = stock.turnover();
        if (turnover.isPresent() && turnover.get() < LEAST_TURNOVER) {
            return no(security, "Zu wenig gehandelt", "Nur " + IdeaText.amount(turnover.get(), currency) + " Umsatz am Tag", sources);
        }
        checks.add(turnover.isPresent() ? "Umsatz " + IdeaText.amount(turnover.get(), currency) + " am Tag" : "Umsatz am Heimatmarkt nicht bekannt");
        return Optional.empty();
    }

    private static Optional<RefusedIdea> no(IdeaSecurity security, String rule, String reason, List<String> sources) {
        return Optional.of(new RefusedIdea(security, rule, reason, sources));
    }

    private static Decision refuse(IdeaSecurity security, String rule, String reason, List<String> sources) {
        return Decision.no(new RefusedIdea(security, rule, reason, sources), null);
    }

    /** The condition a source named, as something to wait for; {@code null} when it no longer makes sense. */
    private static WatchIdea waiting(Draft draft, IdeaStock stock, Context context) {
        Candidate watched = draft.watched(context).orElse(null);
        if (watched == null) return null;
        BigDecimal price = stock.price().orElseThrow();
        Candidate.Condition condition = watched.condition();
        boolean happened = condition.above() ? price.compareTo(condition.mark()) >= 0 : price.compareTo(condition.mark()) <= 0;
        if (happened) return null;
        return new WatchIdea(draft.security(), condition.above(), condition.mark(), condition.atClose(), "", reasons(draft, watched, context),
                watched.levels(), price, stock.priceDay().orElseThrow(), sources(draft, watched), draft.impression(context));
    }

    /** A good reason at a bad price: the price from which on the chance would be worth the risk. */
    private static WatchIdea betterEntry(Draft draft, Candidate carrier, PriceLevels levels, BigDecimal price, IdeaStock stock, Context context) {
        BigDecimal mark = levels.entryFor(RATIO);
        double distance = Math.abs(price.doubleValue() - mark.doubleValue()) / price.doubleValue() * 100;
        // The stop is the point where the idea is wrong; an entry right above it is no better entry.
        double room = Math.abs(mark.doubleValue() - levels.stop().doubleValue()) / mark.doubleValue() * 100;
        if (distance > WAIT_PERCENT || room < 1) return null;
        return new WatchIdea(draft.security(), draft.direction() == IdeaDirection.FALLING, mark, false, "", reasons(draft, carrier, context),
                levels.from(mark).orElse(null), price, stock.priceDay().orElseThrow(), sources(draft, carrier), draft.impression(context));
    }

    /** All reasons, those of the carrier first, the others by weight; sources that are switched off do not speak. */
    private static List<IdeaReason> reasons(Draft draft, Candidate carrier, Context context) {
        List<IdeaReason> all = new ArrayList<>(carrier.reasons());
        List<IdeaReason> others = new ArrayList<>();
        for (Candidate part : draft.parts) {
            if (part != carrier && !context.weights().apply(part.source()).off()) others.addAll(part.reasons());
        }
        others.sort(Comparator.comparingInt(IdeaReason::points).reversed());
        for (IdeaReason reason : others) {
            if (all.stream().noneMatch(known -> known.text().equals(reason.text()))) all.add(reason);
        }
        return all;
    }

    /** The sources that took part, the carrying one first. */
    private static List<String> sources(Draft draft, Candidate carrier) {
        Set<String> ids = new LinkedHashSet<>();
        if (carrier != null) ids.add(carrier.source());
        for (Candidate part : draft.parts) if (!part.reasons().isEmpty()) ids.add(part.source());
        return List.copyOf(ids);
    }

    /**
     * @param record  the measurement of the rule that carries the idea; its points are counted on their own
     * @param product what the user would follow the idea with
     */
    private static List<IdeaReason> objections(Draft draft, IdeaFacts.Dates dates, LocalDate today, PriceLevels levels, TrackRecord record, TraderProfile.Product product) {
        List<IdeaReason> all = new ArrayList<>();
        for (Candidate part : draft.parts) {
            for (IdeaReason objection : part.objections()) {
                if (all.stream().noneMatch(known -> known.text().equals(objection.text()))) all.add(objection);
            }
        }
        for (IdeaDate date : dates.dates()) {
            if (!date.critical()) continue;
            all.add(new IdeaReason(DATES, ReasonOrigin.COMPANY, date.title() + " " + IdeaText.ahead(date.day(), today)
                    + ": Der Kurs kann danach über Stopp und Ziel springen.", "Ereigniskalender", 5));
        }
        if (levels.riskPercent() >= 8) {
            all.add(new IdeaReason(PLAN, ReasonOrigin.CHART, "Der Stopp liegt " + IdeaText.share(levels.riskPercent())
                    + " entfernt, der Kurs schwankt stark.", "Stopp und Einstieg dieser Idee", 4));
        }
        all.sort(Comparator.comparingInt(IdeaReason::points).reversed());
        boolean weighty = record != null && record.enough() && record.mean() <= 0;
        all.add(weighty ? 0 : all.size(), new IdeaReason(MEASURED, ReasonOrigin.CHART, IdeaText.doubt(record), IdeaText.sentence(record), 0));
        if (!weighty && product == TraderProfile.Product.WARRANT && record != null) {
            record.withWarrant().filter(warrant -> Math.round(warrant.mean()) <= 0).ifPresent(warrant -> all.add(0, new IdeaReason(MEASURED, ReasonOrigin.CHART,
                    "Für einen Optionsschein reichte die Regel bisher nicht: im Mittel " + IdeaText.whole(warrant.mean()) + " je Fall. Zeitwert und Spanne kosteten mehr, als die Aktie brachte.",
                    IdeaText.warrant(record), 0)));
        }
        return all;
    }

    /** Points of the reasons alone. */
    private static List<ScoreLine> points(Draft draft, Context context) {
        Map<ReasonOrigin, List<IdeaReason>> byOrigin = new EnumMap<>(ReasonOrigin.class);
        for (Candidate part : draft.parts) {
            if (context.weights().apply(part.source()).off()) continue;
            for (IdeaReason reason : part.reasons()) byOrigin.computeIfAbsent(reason.origin(), origin -> new ArrayList<>()).add(reason);
        }
        List<ScoreLine> lines = new ArrayList<>();
        byOrigin.forEach((origin, reasons) -> {
            reasons.sort(Comparator.comparingDouble((IdeaReason reason) -> reason.points() * context.weights().apply(reason.source()).factor()).reversed());
            for (int i = 0; i < reasons.size(); i++) {
                IdeaReason reason = reasons.get(i);
                SourceWeight weight = context.weights().apply(reason.source());
                int points = (int) Math.round(reason.points() * weight.factor() * Math.pow(0.5, i));
                String text = origin.label() + ": " + context.sourceName().apply(reason.source());
                if (i > 0) text += " (weiterer Grund gleicher Art, zählt " + (i == 1 ? "halb" : i == 2 ? "ein Viertel" : "kaum noch") + ")";
                if (weight.factor() < 1) text += " (halbes Gewicht)";
                if (points > 0) lines.add(new ScoreLine(text, points));
            }
        });
        if (byOrigin.size() > 1) {
            lines.add(new ScoreLine(byOrigin.size() + " voneinander unabhängige Gründe", 5 * (byOrigin.size() - 1)));
        }
        return lines;
    }

    private static List<ScoreLine> score(Draft draft, TrackRecord record, PriceLevels levels, List<IdeaReason> objections, Context context) {
        List<ScoreLine> lines = new ArrayList<>(points(draft, context));
        if (record != null && record.enough()) {
            // What a case brought beyond the usual, measured by what it risked: a quarter of the risk is already a lot.
            double worth = Math.min(record.mean(), record.advantage()) / (0.25 * levels.riskPercent());
            int points = (int) Math.round((worth >= 0 ? Math.min(1, worth) * 20 : Math.max(-1, worth) * 15) * record.certainty());
            lines.add(new ScoreLine("Gemessen: " + IdeaText.percent(record.mean()) + " je Fall nach Kosten"
                    + (record.usual() == null ? "" : ", sonst " + IdeaText.percent(record.usual())), points));
        }
        int bonus = (int) Math.round(Math.min(8, (levels.ratio() - RATIO) * 4));
        if (bonus > 0) lines.add(new ScoreLine("Chance " + IdeaText.ratio(levels), bonus));
        int left = 30;
        for (IdeaReason objection : objections) {
            int points = Math.min(left, objection.points());
            if (points > 0) lines.add(new ScoreLine("Dagegen: " + objection.text(), -points));
            left -= points;
        }
        taste(draft, levels, context).ifPresent(lines::add);
        return lines;
    }

    /** What the user put aside before makes similar ideas rarer. */
    private static Optional<ScoreLine> taste(Draft draft, PriceLevels levels, Context context) {
        int deduction = 0;
        List<String> why = new ArrayList<>();
        String sector = draft.security().sector();
        Candidate lead = draft.lead(context).orElse(null);
        Map<Dislike, Integer> counted = new HashMap<>();
        for (IdeaEntry entry : context.aside()) {
            boolean similar = switch (entry.dislike()) {
                case SECTOR -> !sector.isEmpty() && sector.equalsIgnoreCase(entry.idea().security().sector());
                case KIND -> lead != null && lead.source().equals(entry.idea().leadSource());
                case TOO_RISKY -> levels.riskPercent() >= entry.idea().levels().riskPercent() * 0.9;
                case COMPANY, NOT_NOW -> false;
            };
            if (similar) counted.merge(entry.dislike(), 1, Integer::sum);
        }
        for (Map.Entry<Dislike, Integer> entry : counted.entrySet()) {
            deduction += Math.min(24, 8 + 4 * entry.getValue());
            why.add(switch (entry.getKey()) {
                case SECTOR -> "Branche";
                case KIND -> "Art der Idee";
                default -> "Risiko";
            });
        }
        return deduction == 0 ? Optional.empty() : Optional.of(new ScoreLine("Ähnliches hast du ausgeblendet (" + String.join(", ", why) + ")", -deduction));
    }

    /**
     * An idea that could be shown now.
     *
     * @param points its rank; an idea on show has a lead and loses a little of it every day
     * @param fresh  whether it has yet to be written down
     */
    public record Contender(IdeaEntry entry, int points, boolean fresh) {
        static Contender fresh(TradeIdea idea) {
            return new Contender(IdeaEntry.open(idea), idea.points(), true);
        }

        /** @param shown whether the user has it in front of them */
        static Contender standing(IdeaEntry entry, boolean shown) {
            return new Contender(entry, entry.idea().points() + (shown ? STANDING : 0) - 2 * entry.outcome().sessions(), false);
        }
    }

    /** Stage four: the best ones, with room for other branches. */
    public static List<Contender> choose(Collection<Contender> contenders) {
        List<Contender> ranked = new ArrayList<>(contenders);
        ranked.sort(Comparator.comparingInt(Contender::points).reversed().thenComparing(one -> one.entry().idea().security().name()));
        Map<String, Integer> sectors = new HashMap<>();
        Set<String> seen = new LinkedHashSet<>();
        List<Contender> chosen = new ArrayList<>();
        for (Contender one : ranked) {
            if (chosen.size() == MOST) break;
            IdeaSecurity security = one.entry().idea().security();
            String sector = security.sector().toLowerCase(java.util.Locale.GERMANY);
            if (!sector.isEmpty() && sectors.getOrDefault(sector, 0) >= PER_SECTOR) continue;
            if (!seen.add(security.key())) continue;
            sectors.merge(sector, 1, Integer::sum);
            chosen.add(one);
        }
        return chosen;
    }

    /** The ones {@link #choose} had no place for although nothing speaks against them, the best first. */
    static List<Contender> outdone(Collection<Contender> contenders, List<Contender> chosen) {
        Set<String> there = new HashSet<>(chosen.stream().map(one -> one.entry().idea().security().key()).toList());
        return contenders.stream().filter(one -> !there.contains(one.entry().idea().security().key()))
                .sorted(Comparator.comparingInt(Contender::points).reversed()).toList();
    }

    /** What the places went to instead: two of its own branch, or five with more points. */
    static RefusedIdea outdone(Contender one, List<Contender> chosen) {
        TradeIdea idea = one.entry().idea();
        String sector = idea.security().sector(), points = idea.points() + " Punkte";
        boolean full = chosen.size() == MOST && one.points() <= chosen.getLast().points();
        int least = chosen.stream().mapToInt(other -> other.entry().idea().points()).min().orElse(0);
        String reason = !full ? points + ", aus der Branche " + sector + " stehen aber schon zwei unter „Kaufen“"
                : least > idea.points() ? points + ", die fünf unter „Kaufen“ haben mindestens " + least
                : points + ", eine von denen unter „Kaufen“ weicht aber nur einer deutlich besseren";
        return new RefusedIdea(idea.security(), OUTDONE, reason, idea.sources(), one.fresh() ? "" : idea.id());
    }
}
