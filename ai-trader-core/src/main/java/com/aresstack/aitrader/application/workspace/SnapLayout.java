package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A grid of zones a floating window can snap into while it is dragged, like the zone layouts
 * of PowerToys. Built-in layouts cover the usual arrangements; a custom grid of rows and
 * columns and free-form zones are possible through the same record.
 */
public record SnapLayout(String id, String name, List<SnapZone> zones) {
    public static final String CUSTOM_ID = "custom";

    public SnapLayout {
        Objects.requireNonNull(id, "id");
        name = name == null || name.isBlank() ? id : name;
        zones = zones == null ? List.of() : List.copyOf(zones);
    }

    /** The built-in layouts in the order the settings show them; 2 × 2 is the default. */
    public static List<SnapLayout> presets() {
        return List.of(
                grid("grid-2x2", "2 × 2", 2, 2),
                grid("columns-2", "2 Spalten", 1, 2),
                grid("columns-3", "3 Spalten", 1, 3),
                grid("grid-2x3", "2 × 3", 2, 3),
                new SnapLayout("one-plus-two", "1 + 2", List.of(new SnapZone(0, 0, 0.62, 1), new SnapZone(0.62, 0, 0.38, 0.5),
                        new SnapZone(0.62, 0.5, 0.38, 0.5))),
                grid("grid-3x3", "3 × 3", 3, 3),
                grid("rows-2", "2 Zeilen", 2, 1));
    }

    public static SnapLayout defaultLayout() {
        return presets().get(0);
    }

    public static Optional<SnapLayout> preset(String id) {
        return presets().stream().filter(layout -> layout.id().equals(id)).findFirst();
    }

    /** A regular grid; used for the presets and for the user's own rows × columns. */
    public static SnapLayout grid(String id, String name, int rows, int columns) {
        int r = Math.max(1, Math.min(6, rows));
        int c = Math.max(1, Math.min(6, columns));
        List<SnapZone> zones = new ArrayList<>();
        for (int row = 0; row < r; row++) {
            for (int column = 0; column < c; column++) {
                zones.add(new SnapZone((double) column / c, (double) row / r, 1.0 / c, 1.0 / r));
            }
        }
        return new SnapLayout(id, name, zones);
    }

    public static SnapLayout custom(int rows, int columns) {
        return grid(CUSTOM_ID, "Individuell " + rows + " × " + columns, rows, columns);
    }

    /** The zone under a relative point, if any. */
    public Optional<SnapZone> zoneAt(double relativeX, double relativeY) {
        for (SnapZone zone : zones) {
            if (zone.contains(relativeX, relativeY)) return Optional.of(zone);
        }
        return Optional.empty();
    }

    public int indexOf(SnapZone zone) {
        return zones.indexOf(zone);
    }
}
