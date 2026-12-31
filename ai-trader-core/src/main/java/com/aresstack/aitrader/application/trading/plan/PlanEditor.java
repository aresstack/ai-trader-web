package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A plan while somebody works on it, without any window: the idea, the three prices, the number of pieces and the
 * product. Whatever the user has not decided is proposed and moves along when something else changes, so there is
 * a complete plan from the first moment and nothing has to be filled in twice.
 *
 * <p>Whoever shows it asks again after every change. It is used on one thread.
 */
public final class PlanEditor {
    private final TradePlans plans;
    private final Clock clock;

    private PlanBasis basis;
    private TraderProfile profile = TraderProfile.standard();
    /** The plan in work; null while it is a new one. */
    private TradePlan plan;
    private PlanVersion version;
    private boolean touched;

    private String idea = "";
    private String source = "";
    private Instant publishedAt;
    private Integer holdingDays;
    /** The user's own prices; null where the proposal counts. */
    private BigDecimal entry;
    private BigDecimal stop;
    private BigDecimal target;
    private Money risk;
    /** The number the user typed; null while it follows from the risk. */
    private BigDecimal pieces;
    /** The number a kept version holds; it counts until something it rests on is changed. */
    private BigDecimal keptPieces;
    private TraderProfile.Product kind;
    private PlanProduct product;
    private boolean ownProduct;
    /** The product the user has decided on, also while its quote is still being looked up. */
    private InstrumentRef named;
    private DerivativeTerms namedTerms;
    private StrategySpec entryRule;
    private List<StrategySpec> exitRules = List.of();
    /** How purchases of the strategy behind the idea usually went; stop, target and holding time are proposed after it. */
    private TypicalTrade usual;
    private PlanDraft.Reasoning reasoning = PlanDraft.Reasoning.NONE;
    private PlanMarks marks;

    public PlanEditor(TradePlans plans, Clock clock) {
        this.plans = Objects.requireNonNull(plans, "plans");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ---- what it is about ----

    /** Begin a new plan; everything is proposed. */
    public void begin(PlanBasis share, TraderProfile user) {
        clear(share, user);
    }

    /** Go on with a kept plan. */
    public void open(PlanBasis share, TraderProfile user, TradePlan kept) {
        show(share, user, kept, kept.current());
    }

    /** Look at an earlier version of a plan; it can only be read. */
    public void show(PlanBasis share, TraderProfile user, TradePlan kept, PlanVersion shown) {
        clear(share, user);
        plan = kept;
        version = shown;
        PlanDraft draft = PlanDraft.of(shown);
        idea = draft.idea();
        source = draft.source();
        publishedAt = draft.publishedAt();
        holdingDays = draft.holdingDays() > 0 ? draft.holdingDays() : null;
        entryRule = draft.entry();
        exitRules = draft.exits();
        reasoning = draft.reasoning();
        PlanLevels levels = draft.levels();
        if (levels != null) {
            entry = levels.entry();
            stop = levels.stop();
            target = levels.target();
            risk = levels.maxLoss();
            if (risk == null) pieces = levels.quantity();
            else keptPieces = levels.quantity();
        } else if (shown.thesis().targetPrice() != null && !falling()) {
            // A plan from before the prices has at least its target.
            BigDecimal wanted = shown.thesis().targetPrice();
            if (entry() != null && wanted.compareTo(entry()) > 0) target = wanted;
        }
        if (draft.product() != null) name(draft.product(), draft.terms());
    }

    private void name(InstrumentRef wanted, DerivativeTerms terms) {
        ownProduct = true;
        named = wanted;
        namedTerms = terms;
        if (wanted.sameInstrument(shareRef())) kind = TraderProfile.Product.SHARE;
        else if (terms != null) kind = PlanProducts.kind(terms.type());
    }

    private void clear(PlanBasis share, TraderProfile user) {
        basis = Objects.requireNonNull(share, "share");
        profile = Objects.requireNonNull(user, "user");
        plan = null;
        version = null;
        touched = false;
        idea = "";
        source = "";
        publishedAt = null;
        holdingDays = null;
        entry = stop = target = null;
        risk = null;
        pieces = keptPieces = null;
        kind = null;
        forgetProduct();
        entryRule = null;
        exitRules = List.of();
        usual = null;
        reasoning = PlanDraft.Reasoning.NONE;
        marks = null;
    }

    private void forgetProduct() {
        product = null;
        ownProduct = false;
        named = null;
        namedTerms = null;
    }

    /** Newer prices or another profile; what the user has decided stays. */
    public void refresh(PlanBasis share, TraderProfile user) {
        basis = Objects.requireNonNull(share, "share");
        profile = Objects.requireNonNull(user, "user");
        marks = null;
    }

    public PlanBasis basis() {
        return basis;
    }

    public Optional<TradePlan> plan() {
        return Optional.ofNullable(plan);
    }

    /** The kept version everything is compared with; empty for a new plan. */
    public Optional<PlanVersion> version() {
        return Optional.ofNullable(version);
    }

    /** An earlier version, or a plan that is finished. */
    public boolean readOnly() {
        return plan != null && (version.number() != plan.current().number() || version.state() == ThesisState.CLOSED);
    }

    /** A plan from the time when falling prices could be planned; its prices can no longer be worked with. */
    public boolean falling() {
        return version != null && version.thesis().direction() == Direction.SHORT;
    }

    private InstrumentRef shareRef() {
        return InstrumentRef.of(basis.share());
    }

    // ---- step 1: the idea ----

    public String idea() {
        return idea;
    }

    public String source() {
        return source;
    }

    /** {@code null} when it does not matter or is not known. */
    public Instant publishedAt() {
        return publishedAt;
    }

    public void idea(String text) {
        String clean = text == null ? "" : text;
        if (clean.equals(idea)) return;
        idea = clean;
        touched = true;
    }

    /** Where the idea comes from, e.g. the publisher of a report. */
    public void source(String text, Instant published) {
        source = text == null ? "" : text;
        publishedAt = published;
        touched = true;
    }

    /** Take a suggested idea with everything it brings along. */
    public void take(PlanIdea suggestion) {
        idea = suggestion.text();
        source = suggestion.source();
        publishedAt = suggestion.at();
        if (suggestion.entry() != null) follow(suggestion);
        if (suggestion.prices() != null) prices(suggestion.prices());
        if (suggestion.days() > 0) holdingDays(suggestion.days());
        touched = true;
    }

    /**
     * All three prices at once, e.g. as they were drawn in a chart.
     *
     * @return false when they are in another currency than the plan or make no plan; then nothing changes
     */
    public boolean prices(PlanIdea.Prices drawn) {
        if (!drawn.currency().equalsIgnoreCase(basis.currency()) || drawn.stop().signum() <= 0 || drawn.stop().compareTo(drawn.entry()) >= 0
                || drawn.target().compareTo(drawn.entry()) <= 0) return false;
        if (same(drawn.entry(), entry) && same(drawn.stop(), stop) && same(drawn.target(), target)) return true;
        entry = drawn.entry();
        stop = drawn.stop();
        target = drawn.target();
        changedSize();
        return true;
    }

    /** Let the plan go by the strategy of an idea, while the sentence and the prices the user has written stay. */
    public void follow(PlanIdea strategy) {
        entryRule = strategy.entry();
        List<StrategySpec> exits = new ArrayList<>(exitRules);
        for (StrategySpec exit : strategy.exits()) {
            exits.removeIf(rule -> rule.strategyId().equals(exit.strategyId()));
            exits.add(exit);
        }
        exitRules = List.copyOf(exits);
        usual = strategy.usual();
        marks = null;
        if (usual != null && holdingDays == null) holdingDays = horizon(usual.days());
        if (strategy.rules() != null) leave(strategy.rules());
        changedSize();
    }

    /** Stop, target and holding time as they were tried out. They are measured from the entry, which goes on with the price. */
    private void leave(SellRules rules) {
        if (rules.days() > 0) holdingDays = rules.days();
        if (entry() == null) return;
        double at = entry().doubleValue();
        if (rules.stop() > 0) stop = PlanMarks.price(at * (1 - rules.stop() / 100));
        if (rules.target() > 0) target = PlanMarks.price(at * (1 + rules.target() / 100));
    }

    /** The usual holding time closest to a number of trading days. */
    private static int horizon(int days) {
        return Arrays.stream(TraderProfile.Horizon.values()).map(TraderProfile.Horizon::tradingDays)
                .min(Comparator.comparingDouble(usual -> Math.abs(Math.log((double) usual / Math.max(1, days))))).orElseThrow();
    }

    /** The strategy the idea rests on; empty for none. */
    public Optional<StrategySpec> entryRule() {
        return Optional.ofNullable(entryRule);
    }

    /** @param strategy {@code null} for none */
    public void entryRule(StrategySpec strategy) {
        if (Objects.equals(strategy, entryRule)) return;
        entryRule = strategy;
        usual = null;
        marks = null;
        changedSize();
    }

    /** Strategies that say when to sell. */
    public List<StrategySpec> exitRules() {
        return exitRules;
    }

    public void exitRules(List<StrategySpec> strategies) {
        if (strategies.equals(exitRules)) return;
        exitRules = List.copyOf(strategies);
        touched = true;
    }

    /** Trading days the position is held at most. */
    public int holdingDays() {
        return holdingDays == null ? profile.horizon().tradingDays() : holdingDays;
    }

    public void holdingDays(int days) {
        if (days == holdingDays() || days < 1) return;
        holdingDays = days;
        marks = null;
        changedSize();
    }

    /** The day by which it should have worked out: that of the kept plan until another holding time is chosen. */
    public LocalDate until() {
        LocalDate kept = version == null ? null : version.thesis().deadline();
        return kept != null && version.thesis().maxHoldingDays() == holdingDays() ? kept : basis.until(holdingDays());
    }

    // ---- step 2: the prices ----

    /** Prices worth taking, for the holding time as it is now. */
    public PlanMarks marks() {
        if (marks == null) marks = basis.marks(holdingDays(), usual);
        return marks;
    }

    /** {@code null} while neither a price of the share nor one of the user is known. */
    public BigDecimal entry() {
        return entry != null ? entry : basis.price();
    }

    public BigDecimal stop() {
        return stop != null ? stop : entry() == null ? null : marks().stop(entry()).price();
    }

    public BigDecimal target() {
        return target != null ? target : entry() == null ? null : marks().target(entry(), stop()).price();
    }

    public boolean ownEntry() {
        return entry != null;
    }

    public boolean ownStop() {
        return stop != null;
    }

    public boolean ownTarget() {
        return target != null;
    }

    /**
     * A stop or a target the new entry makes impossible is proposed anew.
     *
     * @param price {@code null} for the proposal
     * @return why it cannot be, for the user; empty when it was taken
     */
    public Optional<String> entry(BigDecimal price) {
        if (price != null && price.signum() <= 0) return Optional.of("Der Einstieg muss über null liegen.");
        if (same(price, entry)) return Optional.empty();
        entry = price;
        BigDecimal now = entry();
        if (now != null && stop != null && stop.compareTo(now) >= 0) stop = null;
        if (now != null && target != null && target.compareTo(now) <= 0) target = null;
        changedSize();
        return Optional.empty();
    }

    /** @see #entry(BigDecimal) */
    public Optional<String> stop(BigDecimal price) {
        if (price != null && price.signum() <= 0) return Optional.of("Der Stopp muss über null liegen.");
        if (price != null && entry() != null && price.compareTo(entry()) >= 0) return Optional.of("Der Stopp muss unter dem Einstieg liegen.");
        if (same(price, stop)) return Optional.empty();
        stop = price;
        changedSize();
        return Optional.empty();
    }

    /** @see #entry(BigDecimal) */
    public Optional<String> target(BigDecimal price) {
        if (price != null && entry() != null && price.compareTo(entry()) <= 0) return Optional.of("Das Ziel muss über dem Einstieg liegen.");
        if (same(price, target)) return Optional.empty();
        target = price;
        touched = true;
        return Optional.empty();
    }

    private static boolean same(BigDecimal one, BigDecimal other) {
        return one == null || other == null ? one == other : one.compareTo(other) == 0;
    }

    private void changedSize() {
        keptPieces = null;
        touched = true;
    }

    /** The three prices as they stand; empty while no price of the share is known. */
    public Optional<PlanLevels> prices() {
        if (entry() == null || falling()) return Optional.empty();
        try {
            return Optional.of(new PlanLevels(entry(), stop(), target(), basis.currency(), basis.listing().exchangeId(), null, null));
        } catch (IllegalArgumentException impossible) {
            return Optional.empty();
        }
    }

    // ---- step 3: how much ----

    /** The most the trade may lose, fees included. */
    public Money risk() {
        return risk == null ? profile.lossPerTrade() : risk;
    }

    /** The number of pieces follows from it again. */
    public void risk(Money amount) {
        if (amount != null && amount.signum() <= 0) return;
        if (pieces == null && amount != null && amount.sameValue(risk())) return;
        risk = amount;
        pieces = null;
        changedSize();
    }

    /** @param number {@code null} to let it follow from the risk */
    public void pieces(BigDecimal number) {
        if (number != null && number.signum() <= 0) return;
        if (same(number, pieces)) return;
        pieces = number;
        changedSize();
    }

    public boolean ownPieces() {
        return pieces != null;
    }

    /** What one trade may lose and tie up in this plan. */
    public TraderProfile limits() {
        return profile.withLossPerTrade(risk());
    }

    // ---- step 4: with what ----

    /** What is looked for: the user's choice, else what they usually buy; for an index always a product on it. */
    public TraderProfile.Product kind() {
        if (kind != null) return kind;
        TraderProfile.Product usual = profile.preferred() == TraderProfile.Product.ETF ? TraderProfile.Product.SHARE : profile.preferred();
        return usual == TraderProfile.Product.SHARE && basis.share().isIndex() ? TraderProfile.Product.WARRANT : usual;
    }

    /** Another kind of product; the search proposes one of it. */
    public void kind(TraderProfile.Product wanted) {
        if (wanted == kind()) return;
        kind = wanted;
        forgetProduct();
        changedSize();
    }

    /** What to search for now; empty while there are no prices. */
    public Optional<PlanProducts.Wish> wish() {
        return prices().map(levels -> new PlanProducts.Wish(basis, kind(), levels, holdingDays(), limits(), named, namedTerms));
    }

    /** What the search came up with: the first of it is taken as long as the user has not chosen. */
    public void offer(PlanProducts.Offer offer) {
        if (!ownProduct) {
            // A calculated product does not replace a real one that was found for almost the same prices.
            PlanProduct next = offer.suggestion().orElse(null);
            if (next != null && (next.real() || product == null || !offer.searching())) product = next;
            return;
        }
        if (offer.share() != null && offer.share().product().sameInstrument(named)) product = offer.share();
        offer.products().stream().filter(found -> found.product() != null && found.product().sameInstrument(named)).findFirst().ifPresent(found -> product = found);
    }

    public void choose(PlanProduct chosen) {
        if (chosen.same(product) && ownProduct) return;
        boolean other = !chosen.same(product);
        if (chosen.real()) name(chosen.product(), chosen.terms());
        else forgetProduct();
        product = chosen;
        if (other) changedSize();
        else touched = true;
    }

    /**
     * The user wants exactly this one. What it costs follows with the next offer.
     *
     * @param terms as they were read; {@code null} when nobody knows them yet
     */
    public void buy(InstrumentRef wanted, DerivativeTerms terms) {
        if (named != null && named.sameInstrument(wanted) && (terms == null || namedTerms != null)) return;
        PlanProduct priced = product;
        forgetProduct();
        name(wanted, terms);
        if (priced != null && priced.real() && priced.product().sameInstrument(wanted)) product = priced;
        changedSize();
    }

    public Optional<PlanProduct> product() {
        return Optional.ofNullable(product);
    }

    /** The product the user has decided on, also while nobody knows its price. */
    public Optional<InstrumentRef> named() {
        return Optional.ofNullable(named);
    }

    /** Whether the user has decided on the product, now or in a kept version. */
    public boolean ownProduct() {
        return ownProduct;
    }

    // ---- the second level ----

    public PlanDraft.Reasoning reasoning() {
        return reasoning;
    }

    public void reasoning(PlanDraft.Reasoning written) {
        if (written.equals(reasoning)) return;
        reasoning = written;
        touched = true;
    }

    // ---- going on another time ----

    /**
     * What the user has decided and not kept yet; {@code null} where the proposal counts.
     *
     * @param version the kept version it started from, 0 for a new plan
     */
    public record Entries(int version, String idea, String source, Instant publishedAt, Integer holdingDays, BigDecimal entry, BigDecimal stop, BigDecimal target,
                          Money risk, BigDecimal pieces, TraderProfile.Product kind, InstrumentRef product, DerivativeTerms terms, StrategySpec entryRule,
                          List<StrategySpec> exitRules, TypicalTrade usual, PlanDraft.Reasoning reasoning) {
        public Entries {
            idea = idea == null ? "" : idea;
            source = source == null ? "" : source;
            exitRules = exitRules == null ? List.of() : List.copyOf(exitRules);
            reasoning = reasoning == null ? PlanDraft.Reasoning.NONE : reasoning;
        }
    }

    /** Empty when nothing would be lost. */
    public Optional<Entries> entries() {
        return touched && changed() ? Optional.of(state()) : Optional.empty();
    }

    private Entries state() {
        return new Entries(version == null ? 0 : version.number(), idea, source, publishedAt, holdingDays, entry, stop, target, risk, pieces, kind,
                named, namedTerms, entryRule, exitRules, usual, reasoning);
    }

    /**
     * Go on where the user stopped.
     *
     * @return false when the plan was changed elsewhere since, so that nothing was taken
     */
    public boolean enter(Entries kept) {
        if (readOnly() || kept.version() != (version == null ? 0 : version.number())) return false;
        idea = kept.idea();
        source = kept.source();
        publishedAt = kept.publishedAt();
        holdingDays = kept.holdingDays();
        usual = kept.usual();
        marks = null;
        entry = kept.entry();
        stop = kept.stop() != null && entry() != null && kept.stop().compareTo(entry()) < 0 ? kept.stop() : null;
        target = kept.target() != null && entry() != null && kept.target().compareTo(entry()) > 0 ? kept.target() : null;
        risk = kept.risk();
        pieces = kept.pieces();
        keptPieces = null;
        PlanProduct priced = product;
        forgetProduct();
        kind = kept.kind();
        if (kept.product() != null) {
            name(kept.product(), kept.terms());
            if (priced != null && priced.real() && priced.product().sameInstrument(named)) product = priced;
        }
        entryRule = kept.entryRule();
        exitRules = kept.exitRules();
        reasoning = kept.reasoning();
        touched = true;
        return true;
    }

    /** The plan in work got another version elsewhere: it is shown, and what the user has changed here since stays. */
    public void follow(TradePlan changed) {
        if (plan == null || !plan.id().equals(changed.id())) return;
        boolean mineToo = touched && !readOnly();
        Entries mine = state();
        PlanProduct priced = product;
        show(basis, profile, plan, version);
        Entries before = state();
        open(basis, profile, changed);
        Entries theirs = state();
        if (priced != null && priced.real() && named != null && priced.product().sameInstrument(named)) product = priced;
        if (!mineToo || readOnly()) return;
        boolean other = !Objects.equals(mine.product(), before.product());
        enter(new Entries(theirs.version(), pick(mine.idea(), before.idea(), theirs.idea()), pick(mine.source(), before.source(), theirs.source()),
                pick(mine.publishedAt(), before.publishedAt(), theirs.publishedAt()), pick(mine.holdingDays(), before.holdingDays(), theirs.holdingDays()),
                pick(mine.entry(), before.entry(), theirs.entry()), pick(mine.stop(), before.stop(), theirs.stop()), pick(mine.target(), before.target(), theirs.target()),
                pick(mine.risk(), before.risk(), theirs.risk()), pick(mine.pieces(), before.pieces(), theirs.pieces()), other ? mine.kind() : pick(mine.kind(), before.kind(), theirs.kind()),
                other ? mine.product() : theirs.product(), other ? mine.terms() : theirs.terms(), pick(mine.entryRule(), before.entryRule(), theirs.entryRule()),
                pick(mine.exitRules(), before.exitRules(), theirs.exitRules()), pick(mine.usual(), before.usual(), theirs.usual()), pick(mine.reasoning(), before.reasoning(), theirs.reasoning())));
    }

    private static <T> T pick(T mine, T before, T theirs) {
        return Objects.equals(mine, before) ? theirs : mine;
    }

    // ---- what comes of it ----

    /** Risk, chance and number of pieces; empty while prices or product are unknown. */
    public Optional<PlanOutlook> outlook() {
        if (product == null) return Optional.empty();
        return prices().map(levels -> product.outlook(levels, basis.daysTo(until()), limits(), pieces != null ? pieces : keptPieces));
    }

    /** The same plan with something else, e.g. the share next to a warrant: at the same risk. */
    public Optional<PlanOutlook> outlook(PlanProduct other) {
        if (other.same(product)) return outlook();
        return prices().map(levels -> other.outlook(levels, basis.daysTo(until()), limits(), null));
    }

    public PlanDraft draft() {
        BigDecimal quantity = pieces != null ? pieces : keptPieces != null ? keptPieces
                : outlook().filter(outlook -> product.real() && !outlook.none()).map(PlanOutlook::quantity).orElse(null);
        PlanLevels levels = prices().map(found -> new PlanLevels(found.entry(), found.stop(), found.target(), found.currency(), found.listingId(),
                pieces != null ? null : risk(), quantity)).orElse(null);
        boolean real = product != null && product.real();
        InstrumentRef bought = ownProduct ? named : real ? product.product() : version == null ? null : version.product().orElse(null);
        DerivativeTerms terms = real && product.product().sameInstrument(bought) ? product.terms() : ownProduct ? namedTerms
                : version == null ? null : version.productTerms().orElse(null);
        return new PlanDraft(idea, source, publishedAt, holdingDays(), levels, bought, terms, entryRule, exitRules, reasoning);
    }

    /** What still has to be said before it can be kept; empty when nothing is missing. */
    public Optional<String> missing() {
        if (falling()) return Optional.empty();
        return draft().missing();
    }

    /** Whether there is something that is not kept yet. */
    public boolean changed() {
        if (readOnly()) return false;
        if (plan == null) return true;
        if (!touched) return false;
        PlanDraft draft = draft();
        return draft.change(version, thesis(draft)).isPresent();
    }

    /** Whether the user has decided anything that would be lost. */
    public boolean touched() {
        return touched;
    }

    private Thesis thesis(PlanDraft draft) {
        return draft.thesis(version == null ? null : version.thesis(), clock.instant(), until());
    }

    /**
     * Keep it: as a new plan, or as the next version with a reason that says what was changed.
     *
     * @throws IllegalStateException when something is still missing, with a sentence for the user
     */
    public TradePlan save(TradePlan.OpenedFrom from) {
        missing().ifPresent(sentence -> {
            throw new IllegalStateException(sentence);
        });
        PlanDraft draft = draft();
        Thesis thesis = thesis(draft);
        TradePlan kept;
        if (plan == null) {
            kept = plans.open(shareRef(), thesis, from, draft.opening());
        } else {
            Optional<PlanChange> change = draft.change(version, thesis);
            if (change.isEmpty()) return plan;
            kept = plans.revise(plan.id(), change.get(), draft.reason(version));
        }
        PlanProduct chosen = product;
        open(basis, profile, kept);
        // Its price and what it is worth were just looked up.
        if (chosen != null && kept.current().product().map(ref -> chosen.product() != null && chosen.product().sameInstrument(ref)).orElse(false)) product = chosen;
        else if (!ownProduct) product = chosen;
        return kept;
    }
}
