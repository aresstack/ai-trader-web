package demo.ui.fx.toolwindow;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Which tool windows live in which slot, in which order, and which one is open per slot.
 *
 * <p>Pure model without JavaFX types so it can be driven by commands and persisted. One tool
 * per slot is open at a time; top and bottom slots of a side are shown together.
 */
public final class ToolWindowModel {
    private final Map<String, ToolWindow> tools = new LinkedHashMap<>();
    private final Map<ToolPlacement, List<String>> order = new EnumMap<>(ToolPlacement.class);
    private final Map<ToolPlacement, String> open = new EnumMap<>(ToolPlacement.class);
    private final Map<ToolPlacement.Side, Double> widths = new EnumMap<>(ToolPlacement.Side.class);
    private final Map<ToolPlacement.Side, Double> topShares = new EnumMap<>(ToolPlacement.Side.class);
    private final List<Consumer<ToolWindowModel>> listeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<ToolWindowModel>> sizeListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<ToolWindowModel>> nameListeners = new CopyOnWriteArrayList<>();

    public ToolWindowModel() {
        for (ToolPlacement placement : ToolPlacement.values()) order.put(placement, new ArrayList<>());
        for (ToolPlacement.Side side : ToolPlacement.Side.values()) {
            widths.put(side, 300.0);
            topShares.put(side, 0.6);
        }
    }

    public void register(ToolWindow tool) {
        if (tools.containsKey(tool.id())) throw new IllegalArgumentException("Tool already registered: " + tool.id());
        tools.put(tool.id(), tool);
        order.get(tool.defaultPlacement()).add(tool.id());
        changed();
    }

    /** Forget a tool, e.g. when its panel moved into the central area. */
    public void unregister(String id) {
        if (tools.remove(id) == null) return;
        order.values().forEach(ids -> ids.remove(id));
        open.values().removeIf(id::equals);
        changed();
    }

    /** A tool goes by another name or icon from now on. Its window, and what is in it, stay as they are. */
    public void rename(String id, String title, String icon) {
        ToolWindow tool = tools.get(id);
        if (tool == null || tool.title().equals(title) && tool.icon().equals(icon)) return;
        tools.put(id, tool.named(title, icon));
        for (Consumer<ToolWindowModel> listener : nameListeners) listener.accept(this);
    }

    public Optional<ToolWindow> tool(String id) {
        return Optional.ofNullable(tools.get(id));
    }

    public List<ToolWindow> tools() {
        return List.copyOf(tools.values());
    }

    public List<String> order(ToolPlacement placement) {
        return List.copyOf(order.get(placement));
    }

    public Optional<String> open(ToolPlacement placement) {
        return Optional.ofNullable(open.get(placement));
    }

    public Optional<ToolPlacement> placement(String toolId) {
        for (Map.Entry<ToolPlacement, List<String>> entry : order.entrySet()) {
            if (entry.getValue().contains(toolId)) return Optional.of(entry.getKey());
        }
        return Optional.empty();
    }

    public boolean isOpen(String toolId) {
        return open.containsValue(toolId);
    }

    public boolean sideVisible(ToolPlacement.Side side) {
        return open.keySet().stream().anyMatch(placement -> placement.side() == side);
    }

    public double width(ToolPlacement.Side side) {
        return widths.get(side);
    }

    public void setWidth(ToolPlacement.Side side, double width) {
        // Up to 1 it is a share of the window, which the layout turns into pixels.
        widths.put(side, width > 0 && width <= 1 ? width : Math.max(ToolWindowLayout.MIN_TOOL_WIDTH, width));
    }

    public double topShare(ToolPlacement.Side side) {
        return topShares.get(side);
    }

    public void setTopShare(ToolPlacement.Side side, double share) {
        topShares.put(side, Math.max(0.1, Math.min(0.9, share)));
    }

    /** Open the tool in its slot, replacing the slot's current tool. */
    public void show(String toolId) {
        ToolPlacement placement = placement(toolId).orElseThrow(() -> unknown(toolId));
        if (toolId.equals(open.get(placement))) return;
        open.put(placement, toolId);
        changed();
    }

    public void hide(String toolId) {
        ToolPlacement placement = placement(toolId).orElseThrow(() -> unknown(toolId));
        if (toolId.equals(open.get(placement))) {
            open.remove(placement);
            changed();
        }
    }

    public void toggle(String toolId) {
        if (isOpen(toolId)) hide(toolId);
        else show(toolId);
    }

    public void hideSide(ToolPlacement.Side side) {
        boolean any = open.keySet().removeIf(placement -> placement.side() == side);
        if (any) changed();
    }

    /** Move a tool to a slot at the given index; an open tool stays open in its new slot. */
    public void move(String toolId, ToolPlacement target, int index) {
        ToolPlacement source = placement(toolId).orElseThrow(() -> unknown(toolId));
        boolean wasOpen = isOpen(toolId);
        List<String> from = order.get(source);
        int oldIndex = from.indexOf(toolId);
        from.remove(toolId);
        if (source == target && index > oldIndex) index--;
        List<String> to = order.get(target);
        to.add(Math.max(0, Math.min(index, to.size())), toolId);
        if (wasOpen) {
            if (toolId.equals(open.get(source))) open.remove(source);
            open.put(target, toolId);
        }
        changed();
    }

    public ToolLayoutState capture() {
        Map<ToolPlacement, List<String>> snapshot = new EnumMap<>(ToolPlacement.class);
        order.forEach((placement, ids) -> snapshot.put(placement, List.copyOf(ids)));
        return new ToolLayoutState(snapshot, new EnumMap<>(open), new EnumMap<>(widths), new EnumMap<>(topShares));
    }

    /** Apply a stored arrangement; tools unknown to the state keep their default slot. */
    public void apply(ToolLayoutState state) {
        List<String> placed = new ArrayList<>();
        for (ToolPlacement placement : ToolPlacement.values()) {
            List<String> ids = new ArrayList<>();
            for (String id : state.order().getOrDefault(placement, List.of())) {
                if (tools.containsKey(id) && !placed.contains(id)) {
                    ids.add(id);
                    placed.add(id);
                }
            }
            order.put(placement, ids);
        }
        for (ToolWindow tool : tools.values()) {
            if (!placed.contains(tool.id())) order.get(tool.defaultPlacement()).add(tool.id());
        }
        open.clear();
        state.open().forEach((placement, id) -> {
            if (order.get(placement).contains(id)) open.put(placement, id);
        });
        state.widths().forEach(this::setWidth);
        state.topShares().forEach(this::setTopShare);
        changed();
    }

    public Runnable onChange(Consumer<ToolWindowModel> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /**
     * Told when the user dragged a column width or the split between top and bottom. Kept apart
     * from {@link #onChange} because the windows stay where they are; only the sizes are new.
     */
    public Runnable onResize(Consumer<ToolWindowModel> listener) {
        sizeListeners.add(listener);
        return () -> sizeListeners.remove(listener);
    }

    /** Told when a tool goes by another name; no window has moved then. */
    Runnable onRename(Consumer<ToolWindowModel> listener) {
        nameListeners.add(listener);
        return () -> nameListeners.remove(listener);
    }

    /** Take over sizes the user dragged and tell the resize listeners when one of them is new. */
    public void resize(ToolPlacement.Side side, Double width, Double topShare) {
        double oldWidth = width(side);
        double oldShare = topShare(side);
        if (width != null) setWidth(side, width);
        if (topShare != null) setTopShare(side, topShare);
        if (oldWidth == width(side) && oldShare == topShare(side)) return;
        for (Consumer<ToolWindowModel> listener : sizeListeners) listener.accept(this);
    }

    private void changed() {
        for (Consumer<ToolWindowModel> listener : listeners) listener.accept(this);
    }

    private static IllegalArgumentException unknown(String toolId) {
        return new IllegalArgumentException("Unknown tool window: " + toolId);
    }

    @Override public String toString() {
        return "ToolWindowModel" + order + " open=" + open;
    }

    static boolean same(Object a, Object b) {
        return Objects.equals(a, b);
    }
}
