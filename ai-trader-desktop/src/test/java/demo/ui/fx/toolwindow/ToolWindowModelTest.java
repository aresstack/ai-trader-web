package demo.ui.fx.toolwindow;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ToolWindowModelTest {
    private static ToolWindow tool(String id, ToolPlacement placement) {
        return new ToolWindow(id, id, Icons.STAR, placement, () -> null);
    }

    @Test void oneOpenToolPerSlotAndToggle() {
        ToolWindowModel model = new ToolWindowModel();
        model.register(tool("watchlist", ToolPlacement.LEFT_TOP));
        model.register(tool("search", ToolPlacement.LEFT_TOP));
        model.register(tool("portfolio", ToolPlacement.LEFT_BOTTOM));
        model.show("watchlist");
        model.show("portfolio");
        model.show("search");
        assertEquals("search", model.open(ToolPlacement.LEFT_TOP).orElseThrow(), "same slot replaces");
        assertEquals("portfolio", model.open(ToolPlacement.LEFT_BOTTOM).orElseThrow(), "other section stays");
        assertFalse(model.isOpen("watchlist"));
        model.toggle("search");
        assertTrue(model.open(ToolPlacement.LEFT_TOP).isEmpty());
        assertTrue(model.sideVisible(ToolPlacement.Side.LEFT));
        model.hideSide(ToolPlacement.Side.LEFT);
        assertFalse(model.sideVisible(ToolPlacement.Side.LEFT));
    }

    @Test void moveKeepsOrderAndOpenState() {
        ToolWindowModel model = new ToolWindowModel();
        model.register(tool("a", ToolPlacement.LEFT_TOP));
        model.register(tool("b", ToolPlacement.LEFT_TOP));
        model.register(tool("c", ToolPlacement.LEFT_TOP));
        model.register(tool("x", ToolPlacement.RIGHT_TOP));
        model.show("a");
        model.show("x");
        model.move("a", ToolPlacement.LEFT_TOP, 3);
        assertEquals(List.of("b", "c", "a"), model.order(ToolPlacement.LEFT_TOP), "reorder within a section");
        model.move("a", ToolPlacement.RIGHT_TOP, 0);
        assertEquals(List.of("a", "x"), model.order(ToolPlacement.RIGHT_TOP));
        assertEquals("a", model.open(ToolPlacement.RIGHT_TOP).orElseThrow(), "open tool stays open in its new slot");
        assertTrue(model.open(ToolPlacement.LEFT_TOP).isEmpty());
        model.move("x", ToolPlacement.LEFT_BOTTOM, 0);
        assertEquals(List.of("x"), model.order(ToolPlacement.LEFT_BOTTOM));
        assertFalse(model.isOpen("x"), "a closed tool stays closed");
        assertThrows(IllegalArgumentException.class, () -> model.move("nope", ToolPlacement.LEFT_TOP, 0));
    }

    @Test void captureAndApplyRoundTripIgnoresUnknownTools() {
        ToolWindowModel model = new ToolWindowModel();
        model.register(tool("a", ToolPlacement.LEFT_TOP));
        model.register(tool("b", ToolPlacement.RIGHT_BOTTOM));
        model.move("b", ToolPlacement.LEFT_BOTTOM, 0);
        model.show("b");
        model.setWidth(ToolPlacement.Side.LEFT, 333);
        model.setTopShare(ToolPlacement.Side.LEFT, 0.4);
        ToolLayoutState state = model.capture();
        ToolWindowModel restored = new ToolWindowModel();
        restored.register(tool("a", ToolPlacement.LEFT_TOP));
        restored.register(tool("b", ToolPlacement.RIGHT_BOTTOM));
        restored.register(tool("c", ToolPlacement.RIGHT_TOP));
        AtomicInteger changes = new AtomicInteger();
        restored.onChange(ignored -> changes.incrementAndGet());
        restored.apply(new ToolLayoutState(Map.of(ToolPlacement.LEFT_BOTTOM, List.of("b", "ghost")),
                state.open(), state.widths(), state.topShares()));
        assertEquals(List.of("b"), restored.order(ToolPlacement.LEFT_BOTTOM));
        assertEquals(List.of("a"), restored.order(ToolPlacement.LEFT_TOP), "unplaced tools keep their default");
        assertEquals(List.of("c"), restored.order(ToolPlacement.RIGHT_TOP));
        assertEquals("b", restored.open(ToolPlacement.LEFT_BOTTOM).orElseThrow());
        assertEquals(333, restored.width(ToolPlacement.Side.LEFT));
        assertEquals(0.4, restored.topShare(ToolPlacement.Side.LEFT), 1e-9);
        assertEquals(1, changes.get());
    }
}
