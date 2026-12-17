package demo.ui.fx.toolwindow;

import java.util.List;
import java.util.Map;

/**
 * Persistable arrangement of tool windows: order per slot, the open tool per slot, column
 * widths and the share of the top section per side.
 */
public record ToolLayoutState(Map<ToolPlacement, List<String>> order, Map<ToolPlacement, String> open,
                              Map<ToolPlacement.Side, Double> widths, Map<ToolPlacement.Side, Double> topShares) {
    public ToolLayoutState {
        order = Map.copyOf(order == null ? Map.of() : order);
        open = Map.copyOf(open == null ? Map.of() : open);
        widths = Map.copyOf(widths == null ? Map.of() : widths);
        topShares = Map.copyOf(topShares == null ? Map.of() : topShares);
    }
}
