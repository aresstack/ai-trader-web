package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Optional;

/**
 * The purchase a plan means, as an order form takes it. The prices of a plan are those of the share; for a warrant this
 * names what the warrant costs there.
 *
 * <p>An entry where the price stands now is bought at once, at no more than that price. An entry below waits for the
 * price to fall there, one above for it to rise there: then buying at once would not be what was planned.
 *
 * @param product what is bought: the share, or a product on it
 * @param itself  whether that is the share
 * @param pieces  whole pieces
 * @param limit   the most one piece may cost; {@code null} for a purchase that waits for a rise, and when unknown
 * @param from    the purchase waits until one piece costs this much; {@code null} when it does not wait for a rise
 * @param stop    what one piece brings at the stop of the plan; {@code null} when it would be worth nothing there
 * @param target  what one piece brings at the target; {@code null} when that is no more than it costs
 * @param until   last day a purchase waits; {@code null} when it is for today
 */
public record PlanOrder(InstrumentRef product, boolean itself, BigDecimal pieces, BigDecimal limit, BigDecimal from, BigDecimal stop,
                        BigDecimal target, LocalDate until) {
    /** Later the share would have less time to get to the target than the plan gives it. */
    private static final int WAITS = 7;

    /** Why nothing can be begun with the plan any more, in a sentence for the user; empty while it is good for something. */
    public static Optional<String> over(PlanEditor editor) {
        if (editor.falling()) return Optional.of("Dieser Plan setzt auf fallende Kurse.");
        return switch (editor.plan().map(plan -> plan.current().state()).orElse(ThesisState.ACTIVE)) {
            case CLOSED -> Optional.of("Dieser Plan ist abgeschlossen.");
            case REFUTED -> Optional.of("Die Idee dieses Plans ist widerlegt.");
            case EXPIRED -> Optional.of("Die Zeit dieses Plans ist abgelaufen.");
            case ACTIVE -> editor.readOnly() ? Optional.of("Das ist ein früherer Stand des Plans.") : Optional.empty();
        };
    }

    /** Why there is nothing to buy, or not yet, in a sentence for the user; empty when there is. */
    public static Optional<String> gap(PlanEditor editor) {
        Optional<String> over = over(editor);
        if (over.isPresent()) return over;
        PlanProduct product = editor.product().orElse(null);
        PlanOutlook outlook = editor.outlook().orElse(null);
        if (product == null || outlook == null) return Optional.of("Der Plan ist noch nicht fertig.");
        if (!product.real()) return Optional.of("Das ist nur ein Beispiel. Such im vierten Schritt ein Papier aus, das es gibt.");
        return outlook.none() ? Optional.of("Kein Stück passt zum erlaubten Verlust.") : Optional.empty();
    }

    /** @throws IllegalStateException when there is a {@link #gap} */
    public static PlanOrder of(PlanEditor editor) {
        gap(editor).ifPresent(sentence -> {
            throw new IllegalStateException(sentence);
        });
        PlanProduct product = editor.product().orElseThrow();
        PlanOutlook outlook = editor.outlook().orElseThrow();
        PlanLevels levels = editor.prices().orElseThrow();
        boolean itself = product.source() == PlanProduct.Source.SHARE;
        BigDecimal now = editor.basis().price();
        boolean there = now == null || PlanAlarms.there(levels.entry(), now), rising = !there && levels.entry().compareTo(now) > 0;
        LocalDate week = editor.basis().today().plusDays(WAITS), until = there ? null : editor.until().isBefore(week) ? editor.until() : week;
        BigDecimal buy, stop, target;
        if (itself) {
            buy = levels.entry();
            stop = levels.stop();
            target = levels.target();
        } else if (TraderProfile.CURRENCY.equalsIgnoreCase(product.currency())) {
            // Rounded up: a limit a fraction below what is asked would never be met.
            buy = tick(outlook.buy(), RoundingMode.CEILING);
            stop = tick(outlook.atStop(), RoundingMode.HALF_UP);
            target = tick(outlook.atTarget(), RoundingMode.HALF_UP);
        } else {
            // The calculation is in euro, the order would be in another currency: these are left to the user.
            return new PlanOrder(product.product(), false, outlook.quantity(), null, null, null, null, until);
        }
        return new PlanOrder(product.product(), itself, outlook.quantity(), rising ? null : buy, rising ? buy : null,
                stop == null || stop.compareTo(buy) >= 0 ? null : stop, target == null || target.compareTo(buy) <= 0 ? null : target, until);
    }

    /** As an order takes it: three decimals below one euro, else two; {@code null} for nothing. */
    private static BigDecimal tick(BigDecimal price, RoundingMode rounding) {
        BigDecimal rounded = price.setScale(price.compareTo(BigDecimal.ONE) < 0 ? 3 : 2, rounding);
        return rounded.signum() > 0 ? rounded : null;
    }

    /** Whether the purchase waits for the price to come to the entry. */
    public boolean waits() {
        return until != null;
    }
}
