package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.ToolArrangement;
import demo.ui.fx.toolwindow.ToolLayoutState;
import demo.ui.fx.toolwindow.ToolPlacement;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Translate between the core's string-keyed arrangement and the UI's typed layout state. */
final class ToolArrangementBridge {
    private ToolArrangementBridge() {
    }

    static ToolLayoutState toLayout(ToolArrangement arrangement) {
        Map<ToolPlacement, List<String>> order = new EnumMap<>(ToolPlacement.class);
        Map<ToolPlacement, String> open = new EnumMap<>(ToolPlacement.class);
        for (ToolPlacement placement : ToolPlacement.values()) {
            order.put(placement, arrangement.order().getOrDefault(placement.name(), List.of()));
            String tool = arrangement.open().get(placement.name());
            if (tool != null) open.put(placement, tool);
        }
        Map<ToolPlacement.Side, Double> widths = new EnumMap<>(ToolPlacement.Side.class);
        Map<ToolPlacement.Side, Double> shares = new EnumMap<>(ToolPlacement.Side.class);
        for (ToolPlacement.Side side : ToolPlacement.Side.values()) {
            widths.put(side, arrangement.width(side.name(), 300));
            shares.put(side, arrangement.topShares().getOrDefault(side.name(), 0.6));
        }
        return new ToolLayoutState(order, open, widths, shares);
    }

    static ToolArrangement toArrangement(ToolLayoutState state) {
        Map<String, List<String>> order = new LinkedHashMap<>();
        state.order().forEach((placement, ids) -> order.put(placement.name(), ids));
        Map<String, String> open = new LinkedHashMap<>();
        state.open().forEach((placement, id) -> open.put(placement.name(), id));
        Map<String, Double> widths = new LinkedHashMap<>();
        state.widths().forEach((side, width) -> widths.put(side.name(), width));
        Map<String, Double> shares = new LinkedHashMap<>();
        state.topShares().forEach((side, share) -> shares.put(side.name(), share));
        return new ToolArrangement(order, open, widths, shares);
    }
}
