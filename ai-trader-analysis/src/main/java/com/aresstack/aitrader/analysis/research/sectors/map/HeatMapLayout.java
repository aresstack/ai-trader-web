package com.aresstack.aitrader.analysis.research.sectors.map;

import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap.Cell;
import com.aresstack.aitrader.analysis.research.sectors.map.Treemap.Rect;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Places the cells of a {@link HeatMap} into a rectangle: sectors as frames with a caption band,
 * industries inside them, stocks as tiles. A zoom shows one sector or one industry in the whole
 * area. The same boxes serve drawing and hit testing, so what is clicked is what is drawn.
 */
public final class HeatMapLayout {
    /** What the map is zoomed to; both null shows everything. */
    public record Zoom(String sector, String industry) {
        public static final Zoom ALL = new Zoom(null, null);

        public boolean zoomed() {
            return sector != null || industry != null;
        }

        /** One level up: from an industry to its sector, from a sector to everything. */
        public Zoom out() {
            return industry != null && sector != null ? new Zoom(sector, null) : ALL;
        }
    }

    /**
     * A placed cell.
     *
     * @param bounds  the whole area of the cell
     * @param caption the caption band of a frame at the top of {@code bounds}; empty for tiles and too small frames
     */
    public record Box(Cell cell, Rect bounds, Rect caption) {
        public boolean frame() {
            return !cell.leaf();
        }
    }

    private final List<Box> boxes;

    private HeatMapLayout(List<Box> boxes) {
        this.boxes = List.copyOf(boxes);
    }

    /**
     * @param captionHeight height of the caption band of sectors and industries
     * @param gap           space between neighbouring frames
     */
    public static HeatMapLayout of(HeatMap map, Zoom zoom, double width, double height, double captionHeight, double gap) {
        List<Box> boxes = new ArrayList<>();
        Rect all = new Rect(0, 0, Math.max(0, width), Math.max(0, height));
        Optional<Cell> industry = zoom.industry() == null ? Optional.empty() : map.industry(zoom.industry());
        Optional<Cell> sector = zoom.sector() == null ? Optional.empty() : map.sector(zoom.sector());
        if (industry.isPresent()) place(List.of(industry.get()), all, captionHeight, gap, boxes);
        else if (sector.isPresent()) place(List.of(sector.get()), all, captionHeight, gap, boxes);
        else place(map.sectors(), all, captionHeight, gap, boxes);
        return new HeatMapLayout(boxes);
    }

    private static void place(List<Cell> cells, Rect area, double captionHeight, double gap, List<Box> boxes) {
        List<Rect> rects = Treemap.squarify(cells.stream().map(Cell::weight).toList(), area);
        for (int i = 0; i < cells.size(); i++) {
            Cell cell = cells.get(i);
            Rect bounds = rects.get(i);
            if (bounds.area() <= 0) continue;
            if (cell.leaf()) {
                boxes.add(new Box(cell, bounds, Rect.EMPTY));
                continue;
            }
            boolean captioned = bounds.height() > captionHeight * 2.2 && bounds.width() > captionHeight * 2;
            double band = captioned ? captionHeight : 0;
            Rect caption = captioned ? new Rect(bounds.x(), bounds.y(), bounds.width(), band) : Rect.EMPTY;
            boxes.add(new Box(cell, bounds, caption));
            place(cell.children(), bounds.inner(band, gap / 2), captionHeight, gap, boxes);
        }
    }

    /** All boxes, frames before the cells inside them. */
    public List<Box> boxes() {
        return boxes;
    }

    public List<Box> tiles() {
        return boxes.stream().filter(box -> !box.frame()).toList();
    }

    /** The tile under a point. */
    public Optional<Box> tileAt(double x, double y) {
        return boxes.stream().filter(box -> !box.frame() && box.bounds().contains(x, y)).findFirst();
    }

    /** The innermost frame whose caption band is under a point. */
    public Optional<Box> captionAt(double x, double y) {
        Optional<Box> found = Optional.empty();
        for (Box box : boxes) {
            if (box.frame() && box.caption().contains(x, y)) found = Optional.of(box);
        }
        return found;
    }

    /** The tile of a stock, whichever share class is asked for. */
    public Optional<Box> tileOf(String symbol) {
        if (symbol == null) return Optional.empty();
        return boxes.stream().filter(box -> box.cell().kind() == HeatMap.Kind.STOCK
                && box.cell().symbols().stream().anyMatch(symbol::equalsIgnoreCase)).findFirst();
    }
}
