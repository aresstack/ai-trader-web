package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.trading.position.PositionNote.Step;
import com.aresstack.aitrader.application.trading.position.PositionNote.Urgency;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A position with everything that is known about it and what follows from that.
 *
 * @param link    what moves it; of a share it says that it is no product
 * @param product how it stands when it is a warrant or a certificate; {@code null} for a share and while nobody knows
 * @param plan    the trade plan it came from; {@code null} for none
 * @param leave   last day on which that plan wanted to hold it; {@code null} when it names none
 * @param advice  what the rules of the trade ideas say; {@code null} while they have not looked at it
 * @param report  next quarterly figures of the company; {@code null} when none are known
 * @param notes   what is going on, the most pressing first; empty while it has not been looked at
 */
public record WatchedPosition(OwnPosition position, ProductLink link, ProductSituation product, TradePlan plan, PositionRange range, LocalDate leave,
                              PositionAdvice advice, UpcomingEvent report, List<PositionNote> notes) {
    /** The most pressing first; what is equally pressing keeps its place whatever the prices do. */
    static final Comparator<WatchedPosition> ORDER = Comparator.comparing(WatchedPosition::urgency)
            .thenComparing(one -> one.urgent() ? one.notes().getFirst().topic().ordinal() : 0)
            .thenComparing(one -> one.position().practising()).thenComparing(one -> one.link().subject().name(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(one -> one.position().key());

    public WatchedPosition {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(link, "link");
        range = range == null ? PositionRange.unknown() : range;
        notes = notes == null ? List.of() : List.copyOf(notes);
    }

    /** Only what the account says. */
    static WatchedPosition unseen(OwnPosition position, ProductLink link) {
        return new WatchedPosition(position, link, null, null, null, null, null, null, null);
    }

    /** Whether it has been looked at. */
    public boolean seen() {
        return !notes.isEmpty();
    }

    /** How it stands; empty while it has not been looked at. */
    public Optional<PositionNote> state() {
        return notes.stream().findFirst();
    }

    public Urgency urgency() {
        return state().map(PositionNote::urgency).orElse(Urgency.CALM);
    }

    /** Whether the user should do or look at something. */
    public boolean urgent() {
        return urgency().compareTo(Urgency.CALM) < 0;
    }

    /**
     * What would come out in all if it were sold with the price at a mark, in the currency of the account and before the
     * fee of the sale; empty while that cannot be told.
     */
    public Optional<BigDecimal> resultAt(PositionRange.Mark mark) {
        if (mark == null || position.cost() == null || position.value() == null) return Optional.empty();
        BigDecimal paid = position.cost().multiply(position.quantity());
        // Measured against what it is worth now, so neither currency nor ratio has to be known.
        Optional<BigDecimal> share = range.underlying()
                ? product.priceAt(mark.price(), product.today()).flatMap(then -> product.price().filter(now -> now.signum() > 0).map(now -> then.divide(now, MathContext.DECIMAL64)))
                : Optional.ofNullable(range.now()).filter(now -> now.signum() > 0).map(now -> mark.price().divide(now, MathContext.DECIMAL64));
        return share.map(part -> position.value().multiply(part).subtract(paid).setScale(2, RoundingMode.HALF_UP));
    }

    /** What the button beside it is about: the state itself, or while all is quiet what could be better; empty when nothing helps. */
    public Optional<PositionNote> help() {
        return (urgent() ? notes.stream().limit(1) : notes.stream()).filter(note -> note.step() != Step.NONE).findFirst();
    }
}
