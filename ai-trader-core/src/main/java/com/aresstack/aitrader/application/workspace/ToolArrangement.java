package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where tool windows sit around the central area: order per slot, the open tool per slot,
 * column widths per side and the share of the top section per side.
 *
 * <p>Slots are {@code LEFT_TOP}, {@code LEFT_BOTTOM}, {@code RIGHT_TOP}, {@code RIGHT_BOTTOM};
 * sides are {@code LEFT} and {@code RIGHT}. Kept as strings so the core needs no UI enum.
 */
public record ToolArrangement(Map<String, List<String>> order, Map<String, String> open,
                              Map<String, Double> widths, Map<String, Double> topShares) {
    public static final List<String> SLOTS = List.of("LEFT_TOP", "LEFT_BOTTOM", "RIGHT_TOP", "RIGHT_BOTTOM");
    public static final List<String> SIDES = List.of("LEFT", "RIGHT");
    /** Pseudo placement for panels that float in the central area, i.e. are in no slot. */
    public static final String CENTER = "CENTER";

    public ToolArrangement {
        Map<String, List<String>> normalized = new LinkedHashMap<>();
        for (String slot : SLOTS) normalized.put(slot, List.copyOf(order == null ? List.of() : order.getOrDefault(slot, List.of())));
        order = Map.copyOf(normalized);
        open = Map.copyOf(open == null ? Map.of() : open);
        widths = Map.copyOf(widths == null ? Map.of() : widths);
        topShares = Map.copyOf(topShares == null ? Map.of() : topShares);
    }

    public static ToolArrangement empty() {
        return new ToolArrangement(Map.of(), Map.of(), Map.of(), Map.of());
    }

    public static String side(String slot) {
        return slot.startsWith("LEFT") ? "LEFT" : "RIGHT";
    }

    public java.util.Optional<String> slotOf(String toolId) {
        return order.entrySet().stream().filter(entry -> entry.getValue().contains(toolId))
                .map(Map.Entry::getKey).findFirst();
    }

    public boolean isOpen(String toolId) {
        return open.containsValue(toolId);
    }

    public double width(String side, double fallback) {
        return widths.getOrDefault(side, fallback);
    }

    /** Slot of the panel or {@link #CENTER}. */
    public String placement(String toolId) {
        return slotOf(toolId).orElse(CENTER);
    }

    /** Take a panel out of every slot, e.g. when it moves to the centre or closes. */
    public ToolArrangement without(String toolId) {
        if (slotOf(toolId).isEmpty()) return this;
        Map<String, List<String>> updated = mutableOrder();
        updated.values().forEach(ids -> ids.remove(toolId));
        Map<String, String> openUpdated = new LinkedHashMap<>(open);
        openUpdated.values().removeIf(toolId::equals);
        return new ToolArrangement(updated, openUpdated, widths, topShares);
    }

    /** Put a panel into a slot at an index, whether it comes from another slot or from the centre. */
    public ToolArrangement placed(String toolId, String slot, int index) {
        if (!SLOTS.contains(slot)) throw new IllegalArgumentException("Unknown slot: " + slot);
        if (slotOf(toolId).isPresent()) return moved(toolId, slot, index);
        Map<String, List<String>> updated = mutableOrder();
        List<String> target = updated.get(slot);
        target.add(Math.max(0, Math.min(index, target.size())), toolId);
        return new ToolArrangement(updated, open, widths, topShares);
    }

    /** Add a tool to a slot when it is not placed anywhere yet. */
    public ToolArrangement withTool(String toolId, String slot) {
        if (slotOf(toolId).isPresent()) return this;
        Map<String, List<String>> updated = mutableOrder();
        updated.get(slot).add(toolId);
        return new ToolArrangement(updated, open, widths, topShares);
    }

    public ToolArrangement withOpen(String toolId, boolean visible) {
        String slot = slotOf(toolId).orElseThrow(() -> new IllegalArgumentException("Unknown tool window: " + toolId));
        Map<String, String> updated = new LinkedHashMap<>(open);
        if (visible) updated.put(slot, toolId);
        else if (toolId.equals(updated.get(slot))) updated.remove(slot);
        return new ToolArrangement(order, updated, widths, topShares);
    }

    public ToolArrangement moved(String toolId, String targetSlot, int index) {
        String source = slotOf(toolId).orElseThrow(() -> new IllegalArgumentException("Unknown tool window: " + toolId));
        if (!SLOTS.contains(targetSlot)) throw new IllegalArgumentException("Unknown slot: " + targetSlot);
        Map<String, List<String>> updated = mutableOrder();
        int oldIndex = updated.get(source).indexOf(toolId);
        updated.get(source).remove(toolId);
        if (source.equals(targetSlot) && index > oldIndex) index--;
        List<String> target = updated.get(targetSlot);
        target.add(Math.max(0, Math.min(index, target.size())), toolId);
        Map<String, String> openUpdated = new LinkedHashMap<>(open);
        if (toolId.equals(openUpdated.get(source))) {
            openUpdated.remove(source);
            openUpdated.put(targetSlot, toolId);
        }
        return new ToolArrangement(updated, openUpdated, widths, topShares);
    }

    public ToolArrangement withWidth(String side, double width) {
        Map<String, Double> updated = new LinkedHashMap<>(widths);
        updated.put(side, width);
        return new ToolArrangement(order, open, updated, topShares);
    }

    public ToolArrangement withTopShare(String side, double share) {
        Map<String, Double> updated = new LinkedHashMap<>(topShares);
        updated.put(side, share);
        return new ToolArrangement(order, open, widths, updated);
    }

    private Map<String, List<String>> mutableOrder() {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        order.forEach((slot, ids) -> copy.put(slot, new ArrayList<>(ids)));
        return copy;
    }
}
