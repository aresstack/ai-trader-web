package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * A plan as somebody works on it: what is typed and dragged, before it is kept. Keeping it turns the draft into
 * the first or the next version, with a reason that says by itself what has changed.
 *
 * @param idea        why the share should rise, in one sentence
 * @param source      where the idea comes from, e.g. a headline's publisher; may be empty
 * @param publishedAt when that was published; {@code null} when it does not matter
 * @param holdingDays trading days the position is held at most
 * @param levels      {@code null} while the prices are unknown
 * @param product     what is bought; the share itself when it is that; {@code null} while nothing is chosen
 * @param terms       terms of the product as they were read; {@code null} for the share or when unknown
 * @param entry       strategy the idea rests on; {@code null} for none
 */
public record PlanDraft(String idea, String source, Instant publishedAt, int holdingDays, PlanLevels levels, InstrumentRef product,
                        DerivativeTerms terms, StrategySpec entry, List<StrategySpec> exits, Reasoning reasoning) {
    /** The second level: what supports the idea and what would refute it. Everything may be empty. */
    public record Reasoning(String overreaction, String assumption, String invalidation, List<String> counterArguments, String regime,
                            String chartDeviation) {
        public static final Reasoning NONE = new Reasoning("", "", "", List.of(), "", "");

        public Reasoning {
            overreaction = clean(overreaction);
            assumption = clean(assumption);
            invalidation = clean(invalidation);
            counterArguments = counterArguments == null ? List.of() : counterArguments.stream().map(String::strip).filter(line -> !line.isEmpty()).toList();
            regime = clean(regime);
            chartDeviation = clean(chartDeviation);
        }
    }

    public PlanDraft {
        idea = clean(idea);
        source = clean(source);
        holdingDays = Math.max(0, holdingDays);
        exits = exits == null ? List.of() : List.copyOf(exits);
        reasoning = reasoning == null ? Reasoning.NONE : reasoning;
    }

    private static String clean(String text) {
        return text == null ? "" : text.strip();
    }

    /** What a kept version says. */
    public static PlanDraft of(PlanVersion version) {
        Thesis thesis = version.thesis();
        return new PlanDraft(thesis.event(), thesis.source(), thesis.publishedAt(), thesis.maxHoldingDays(), version.levels().orElse(null),
                version.product().orElse(null), version.productTerms().orElse(null), version.entry().orElse(null), version.exits(),
                new Reasoning(thesis.overreaction(), thesis.persistingAssumption(), thesis.invalidation(), thesis.counterArguments(),
                        thesis.marketRegime(), version.chartDeviation()));
    }

    /** What still has to be said before the plan can be kept; empty when nothing is missing. */
    public Optional<String> missing() {
        if (idea.isEmpty()) return Optional.of("Es fehlt noch ein Satz, warum die Aktie steigen soll.");
        if (levels == null) return Optional.of("Es fehlen noch Einstieg, Stopp und Ziel.");
        return Optional.empty();
    }

    /**
     * @param before   thesis of the version in force; {@code null} for a new plan
     * @param now      moment the idea was noticed when the plan is new
     * @param deadline day by which it should have worked out
     */
    public Thesis thesis(Thesis before, Instant now, LocalDate deadline) {
        BigDecimal target = levels == null ? before == null ? null : before.targetPrice() : levels.target();
        BigDecimal move = levels == null ? before == null ? null : before.expectedMovePercent()
                : levels.target().divide(levels.entry(), 6, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).movePointRight(2).setScale(1, RoundingMode.HALF_UP);
        Thesis written = new Thesis(idea, publishedAt, before == null ? now : before.noticedAt(), source, reasoning.overreaction(), reasoning.assumption(),
                reasoning.invalidation(), reasoning.counterArguments(), before == null ? Direction.LONG : before.direction(), move, target, deadline,
                reasoning.regime(), holdingDays, before == null ? Thesis.Origin.MANUAL : before.origin());
        // The same number written with other decimals is no change.
        return before != null && same(before, written) ? before : written;
    }

    private static boolean same(Thesis one, Thesis other) {
        return equal(one.targetPrice(), other.targetPrice()) && equal(one.expectedMovePercent(), other.expectedMovePercent())
                && new Thesis(one.event(), one.publishedAt(), one.noticedAt(), one.source(), one.overreaction(), one.persistingAssumption(), one.invalidation(),
                one.counterArguments(), one.direction(), other.expectedMovePercent(), other.targetPrice(), one.deadline(), one.marketRegime(),
                one.maxHoldingDays(), one.origin()).equals(other);
    }

    /** Everything besides the thesis, for a plan that is opened with it. */
    public PlanChange opening() {
        return new PlanChange(null, null, reasoning.chartDeviation(), product, terms, null, entry, exits, null, levels);
    }

    /** What is different from a kept version; empty when nothing is. */
    public Optional<PlanChange> change(PlanVersion before, Thesis thesis) {
        PlanDraft kept = of(before);
        boolean otherProduct = product != null && (kept.product == null || !kept.product.sameInstrument(product));
        PlanChange change = new PlanChange(thesis.equals(before.thesis()) ? null : thesis, null,
                reasoning.chartDeviation().equals(kept.reasoning.chartDeviation()) ? null : reasoning.chartDeviation(),
                otherProduct ? product : null, otherProduct || terms != null && !terms.equals(kept.terms) ? terms : null, null,
                entry == null || entry.equals(kept.entry) ? null : entry, exits.equals(kept.exits) ? null : exits, null,
                levels == null || same(levels, kept.levels) && !otherProduct ? null : levels);
        boolean nothing = change.thesis() == null && change.chartDeviation() == null && change.product() == null && change.productTerms() == null
                && change.entry() == null && change.exits() == null && change.levels() == null;
        return nothing ? Optional.empty() : Optional.of(change);
    }

    private static boolean same(PlanLevels one, PlanLevels other) {
        return other != null && equal(one.entry(), other.entry()) && equal(one.stop(), other.stop()) && equal(one.target(), other.target())
                && one.currency().equals(other.currency()) && one.listingId().equals(other.listingId()) && equal(one.quantity(), other.quantity())
                && (one.maxLoss() == null ? other.maxLoss() == null : one.maxLoss().sameValue(other.maxLoss()));
    }

    private static boolean equal(BigDecimal one, BigDecimal other) {
        return one == null || other == null ? one == other : one.compareTo(other) == 0;
    }

    /** What has changed since a kept version, in words: "Stopp 175,10 → 178, Stückzahl 850 → 790". */
    public String reason(PlanVersion before) {
        PlanDraft kept = of(before);
        List<String> said = new ArrayList<>();
        if (!idea.equals(kept.idea)) said.add("Idee neu formuliert");
        if (holdingDays != kept.holdingDays) said.add("Haltedauer " + kept.holdingDays + " → " + holdingDays + " Handelstage");
        if (levels != null) {
            PlanLevels old = kept.levels;
            said(said, "Einstieg", old == null ? null : old.entry(), levels.entry());
            said(said, "Stopp", old == null ? null : old.stop(), levels.stop());
            said(said, "Ziel", old == null ? null : old.target(), levels.target());
            Money risk = old == null ? null : old.maxLoss();
            if (levels.maxLoss() != null && (risk == null || !risk.sameValue(levels.maxLoss()))) {
                said.add("Risiko " + (risk == null ? "" : number(risk.amount()) + " → ") + number(levels.maxLoss().amount()) + " €");
            }
        }
        if (product != null && (kept.product == null || !kept.product.sameInstrument(product))) said.add("Produkt: " + product.label());
        if (levels != null) said(said, "Stückzahl", kept.levels == null ? null : kept.levels.quantity(), levels.quantity());
        if (!Objects.equals(entry, kept.entry) && entry != null || !exits.equals(kept.exits)) said.add("Strategie geändert");
        if (!reasoning.equals(kept.reasoning) || !source.equals(kept.source)) said.add("Begründung geändert");
        return said.isEmpty() ? "Plan geändert" : String.join(", ", said);
    }

    private static void said(List<String> said, String name, BigDecimal before, BigDecimal after) {
        if (after == null || equal(before, after)) return;
        said.add(name + " " + (before == null ? "" : number(before) + " → ") + number(after));
    }

    private static String number(BigDecimal value) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.GERMANY);
        boolean whole = value.stripTrailingZeros().scale() <= 0;
        format.setMinimumFractionDigits(whole ? 0 : 2);
        format.setMaximumFractionDigits(4);
        return format.format(value);
    }

    // ---- one part changed ----

    public PlanDraft withIdea(String text) {
        return new PlanDraft(text, source, publishedAt, holdingDays, levels, product, terms, entry, exits, reasoning);
    }

    /** Another idea together with where it comes from. */
    public PlanDraft withIdea(String text, String from, Instant published) {
        return new PlanDraft(text, from, published, holdingDays, levels, product, terms, entry, exits, reasoning);
    }

    public PlanDraft withHoldingDays(int days) {
        return new PlanDraft(idea, source, publishedAt, days, levels, product, terms, entry, exits, reasoning);
    }

    public PlanDraft withLevels(PlanLevels other) {
        return new PlanDraft(idea, source, publishedAt, holdingDays, other, product, terms, entry, exits, reasoning);
    }

    public PlanDraft withProduct(InstrumentRef other, DerivativeTerms itsTerms) {
        return new PlanDraft(idea, source, publishedAt, holdingDays, levels, other, itsTerms, entry, exits, reasoning);
    }

    public PlanDraft withStrategies(StrategySpec in, List<StrategySpec> out) {
        return new PlanDraft(idea, source, publishedAt, holdingDays, levels, product, terms, in, out, reasoning);
    }

    public PlanDraft withReasoning(Reasoning other) {
        return new PlanDraft(idea, source, publishedAt, holdingDays, levels, product, terms, entry, exits, other);
    }
}
