package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.trading.position.PositionRange.Mark;
import com.aresstack.aitrader.application.trading.position.PositionRange.Origin;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.SimpleProducts;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.domain.product.SimpleProducts.SHARE;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a position would bring at its stop and at its target. */
class WatchedPositionTest {
    private static BigDecimal n(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static Mark at(String price) {
        return new Mark(n(price), Origin.PLAN);
    }

    @Test void aShareIsWorthWhatItsPriceSays() {
        // Bought for 90 euros at home, quoted at 125 dollars, worth 100 euros a piece.
        OwnPosition position = new OwnPosition(null, "", SHARE, null, n("20"), null, n("90"), "EUR", null, n("125"), n("2000"), n("200"), null, null, null, null);
        PositionRange range = new PositionRange(at("100"), n("125"), at("150"), null, "USD", true, false);
        WatchedPosition held = new WatchedPosition(position, ProductLink.itself(SHARE), null, null, range, null, null, null, List.of());
        assertEquals(Optional.of(n("-200.00")), held.resultAt(range.stop()));
        assertEquals(Optional.of(n("600.00")), held.resultAt(range.target()));
        assertEquals(Optional.empty(), held.resultAt(null));
    }

    @Test void aWarrantIsWorthWhatItsShareMakesOfIt() {
        ProductSituation call = SimpleProducts.situation(SimpleProducts.terms(ProductType.CLASSIC_CALL, "90", null, null, 200), 200, SimpleProducts.pieces(20, "1.20"));
        // At 100 euros somebody pays 1.49 for it: one euro inner value, half a euro for the time left, less half the spread.
        OwnPosition position = new OwnPosition(null, "", SimpleProducts.PRODUCT, null, n("20"), null, n("1.20"), "EUR", null, n("1.49"), n("29.80"), n("5.80"), null, null, null, null);
        PositionRange range = new PositionRange(at("95"), n("100"), at("110"), null, "EUR", true, true);
        WatchedPosition held = new WatchedPosition(position, call.link(), call, null, range, null, null, null, List.of());
        assertEquals(Optional.of(n("-4.20")), held.resultAt(range.stop()));
        assertEquals(Optional.of(n("25.80")), held.resultAt(range.target()));
    }

    @Test void withoutACostOrAPriceNobodyCanTell() {
        PositionRange range = new PositionRange(at("95"), n("100"), null, null, "EUR", true, false);
        OwnPosition gift = new OwnPosition(null, "", SHARE, null, n("20"), null, null, "EUR", null, n("100"), n("2000"), null, null, null, null, null);
        assertEquals(Optional.empty(), new WatchedPosition(gift, ProductLink.itself(SHARE), null, null, range, null, null, null, List.of()).resultAt(range.stop()));
        OwnPosition unpriced = new OwnPosition(null, "", SHARE, null, n("20"), null, n("90"), "EUR", null, null, null, null, null, null, null, null);
        assertEquals(Optional.empty(), new WatchedPosition(unpriced, ProductLink.itself(SHARE), null, null, range, null, null, null, List.of()).resultAt(range.stop()));
    }
}
