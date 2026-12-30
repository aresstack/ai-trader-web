package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.chart.TradeMarker;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.OrderDraft.Type;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TradeMarkerTextTest {
    @Test void tagsStayShort() {
        assertEquals("LK 20", TradeMarkerText.tag(line(TradeMarker.Kind.LIMIT_ORDER, Side.BUY, "20")));
        assertEquals("SV 5", TradeMarkerText.tag(line(TradeMarker.Kind.STOP_ORDER, Side.SELL, "5")));
        assertEquals("Ø 1.500", TradeMarkerText.tag(line(TradeMarker.Kind.POSITION_ENTRY, Side.BUY, "1500")));
        assertEquals("LK", TradeMarkerText.tag(line(TradeMarker.Kind.LIMIT_ORDER, Side.BUY, null)));
        assertEquals("+12", TradeMarkerText.tag(new TradeMarker(TradeMarker.Kind.EXECUTION, Side.BUY,
                BigDecimal.TEN, new BigDecimal("12.000"), 0, List.of())));
        assertEquals("0,5", TradeMarkerText.quantity(new BigDecimal("0.50")));
        assertEquals("99,50", TradeMarkerText.price(new BigDecimal("99.5")));
        assertEquals("1.234,00", TradeMarkerText.price(new BigDecimal("1234")));
        assertEquals("0,0315", TradeMarkerText.price(new BigDecimal("0.03150")));
    }

    @Test void orderDetailsListEachMergedOrderAndLimitTheRows() {
        List<Object> orders = new ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            orders.add(new TradeActivity.Order("O" + i, "SYN", "XETR", "EUR", Side.BUY, Type.LIMIT,
                    BigDecimal.ONE, new BigDecimal("99.5"), null, OrderLifecycleStatus.ACTIVE));
        }
        List<String> rows = TradeMarkerText.details(new TradeMarker(TradeMarker.Kind.LIMIT_ORDER, Side.BUY,
                new BigDecimal("99.5"), new BigDecimal("7"), -1, orders), ZoneOffset.UTC);
        assertEquals("Limit Kauf 99,50 · 7 Stk. offen", rows.get(0));
        assertEquals("Order O1 · 1 Stk. · Limit · aktiv", rows.get(1));
        assertEquals("+ 2 weitere", rows.get(rows.size() - 1));
        assertEquals(TradeMarkerText.MAX_DETAIL_ROWS + 2, rows.size());
    }

    @Test void executionDetailsShowTimeAndBooking() {
        TradeActivity.Execution fill = new TradeActivity.Execution("O9", "SYN", "XETR", "EUR", Side.SELL,
                new BigDecimal("3"), new BigDecimal("101.2"), Instant.parse("2026-12-14T09:01:02Z"),
                ExecutionBookingStatus.NOT_BOOKED);
        List<String> rows = TradeMarkerText.details(new TradeMarker(TradeMarker.Kind.EXECUTION, Side.SELL,
                new BigDecimal("101.2"), new BigDecimal("3"), 2, List.of(fill)), ZoneOffset.UTC);
        assertEquals(List.of("Ausführung Verkauf 3 Stk. zu 101,20",
                "14.12.26 09:01:02 · 3 Stk. · Order O9 · noch nicht gebucht"), rows);
    }

    @Test void positionDetailsNameTheEntry() {
        List<String> rows = TradeMarkerText.details(line(TradeMarker.Kind.POSITION_ENTRY, Side.BUY, "40"), ZoneOffset.UTC);
        assertEquals("Einstand Ø 97,00 · 40 Stk.", rows.get(0));
    }

    @Test void aConvertedEntryNamesWhatTheDepotSays() {
        TradeActivity.Position position = new TradeActivity.Position("SYN", new BigDecimal("40"), new BigDecimal("77.6"), "EUR");
        TradeMarker onDollarChart = new TradeMarker(TradeMarker.Kind.POSITION_ENTRY, Side.BUY, new BigDecimal("97"), new BigDecimal("40"), -1, List.of(position));
        assertEquals(List.of("Einstand Ø 97,00 · 40 Stk.", "Depotposition", "Im Depot 77,60 EUR, umgerechnet zum heutigen Wechselkurs"),
                TradeMarkerText.details(onDollarChart, ZoneOffset.UTC));
        TradeMarker onEuroChart = new TradeMarker(TradeMarker.Kind.POSITION_ENTRY, Side.BUY, new BigDecimal("77.60"), new BigDecimal("40"), -1, List.of(position));
        assertEquals(2, TradeMarkerText.details(onEuroChart, ZoneOffset.UTC).size());
    }

    @Test void unconfirmedTypeAndStaleDataAreSaidPlainly() {
        TradeActivity.Order order = new TradeActivity.Order("O1", "SYN", "XETR", null, Side.BUY, null,
                BigDecimal.ONE, new BigDecimal("97"), null, OrderLifecycleStatus.ACTIVE);
        TradeMarker stale = new TradeMarker(TradeMarker.Kind.LIMIT_ORDER, Side.BUY, new BigDecimal("97"),
                BigDecimal.ONE, -1, List.of(order), true);
        assertEquals("LK 1 ?", TradeMarkerText.tag(stale));
        List<String> rows = TradeMarkerText.details(stale, ZoneOffset.UTC);
        assertEquals("Order O1 · 1 Stk. · Ordertyp unbekannt · aktiv", rows.get(1));
        assertEquals(TradeMarkerText.STALE, rows.get(rows.size() - 1));
    }

    private static TradeMarker line(TradeMarker.Kind kind, Side side, String quantity) {
        return new TradeMarker(kind, side, new BigDecimal("97"), quantity == null ? null : new BigDecimal(quantity),
                -1, List.of(new Object()));
    }
}
