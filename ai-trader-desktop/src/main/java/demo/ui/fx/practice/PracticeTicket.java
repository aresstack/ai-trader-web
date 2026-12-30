package demo.ui.fx.practice;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * An order for the practice account as another window suggests it. The order ticket opens with these
 * entries; whatever is null stays for the user to fill in.
 *
 * @param listing  the venue; null for the one the user prefers
 * @param quantity pieces
 * @param limit    limit price; null for the next price
 * @param stop     where a purchase is to be sold again when it goes wrong; for a sale the price below which it is sold
 * @param target   where a purchase is to be sold again when it goes well; not used for a sale, which has its limit
 * @param origin   where the idea came from, e.g. "Idee: Rücksetzer"; kept with the order and shown at the position
 * @param from     a purchase that waits until the price has risen to this; null for one that does not
 * @param until    the last day the order is valid; null for the usual time
 */
public record PracticeTicket(Instrument instrument, Listing listing, OrderDraft.Side side, BigDecimal quantity, BigDecimal limit,
                             BigDecimal stop, BigDecimal target, String origin, BigDecimal from, LocalDate until) {
    public PracticeTicket {
        Objects.requireNonNull(instrument, "instrument");
        side = side == null ? OrderDraft.Side.BUY : side;
        origin = origin == null ? "" : origin.strip();
    }

    /** One that is executed as soon as its limit allows. */
    public PracticeTicket(Instrument instrument, Listing listing, OrderDraft.Side side, BigDecimal quantity, BigDecimal limit,
                          BigDecimal stop, BigDecimal target, String origin) {
        this(instrument, listing, side, quantity, limit, stop, target, origin, null, null);
    }
}
