package com.aresstack.aitrader.analysis.research.sectors.map;

import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap.Cell;
import com.aresstack.aitrader.analysis.research.sectors.map.Treemap.Rect;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Places the cells of a {@link HeatMap} into a rectangle: sectors as frames with a caption, industries inside them, shares
 * as tiles. A zoom shows one sector or one industry in the whole area. The same boxes serve drawing and hit testing, so
 * what is clicked is what is drawn.
 */
public final class HeatMapLayout {
    /**
     * A placed cell.
     *
     * @param bounds  the whole area of the cell
     * @param caption the caption of a frame at the top of {@code bounds}; empty for tiles and for frames without room for one
     */
    public record Box(Cell cell, Rect bounds, Rect caption) {
        public boolean frame() {
            return !cell.leaf();
        }
    }

    /**
     * How much room the frames take.
     *
     * @param sector   height of the caption of a sector
     * @param industry height of the caption of an industry; 0 for none
     * @param gap      space between sectors
     */
    public record Frames(double sector, double industry, double gap) {
    }

    private final List<Box> boxes;

    private HeatMapLayout(List<Box> boxes) {
        this.boxes = List.copyOf(boxes);
    }

    /** @param zoom key of the sector or industry that fills the area; null shows all */
    public static HeatMapLayout of(HeatMap map, String zoom, double width, double height, Frames frames) {
        List<Box> boxes = new ArrayList<>();
        Rect all = new Rect(0, 0, Math.max(0, width), Math.max(0, height));
        List<Cell> cells = map.frame(zoom).map(Cell::children).orElse(map.sectors());
        place(cells, all, frames, boxes);
        return new HeatMapLayout(boxes);
    }

    private static void place(List<Cell> cells, Rect area, Frames frames, List<Box> boxes) {
        List<Rect> rects = Treemap.squarify(cells.stream().map(Cell::weight).toList(), area);
        for (int i = 0; i < cells.size(); i++) {
            Cell cell = cells.get(i);
            Rect bounds = rects.get(i);
            if (bounds.area() <= 0) continue;
            if (cell.leaf()) {
                boxes.add(new Box(cell, bounds, Rect.EMPTY));
                continue;
            }
            boolean sector = cell.level() == Level.SECTOR;
            Rect inside = sector ? bounds.inner(0, frames.gap() / 2) : bounds;
            double band = sector ? frames.sector() : frames.industry();
            // An industry of one company would only repeat it, and a caption nobody can read costs room.
            boolean captioned = band > 0 && inside.height() > band * (sector ? 2.2 : 3.4) && inside.width() > band * (sector ? 2.5 : 4)
                    && (sector || cell.children().size() > 1);
            Rect caption = captioned ? new Rect(inside.x(), inside.y(), inside.width(), band) : Rect.EMPTY;
            boxes.add(new Box(cell, inside, caption));
            place(cell.children(), inside.inner(captioned ? band : 0, 0), frames, boxes);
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

    /** The frame whose caption is under a point. */
    public Optional<Box> captionAt(double x, double y) {
        return boxes.stream().filter(box -> box.frame() && box.caption().contains(x, y)).findFirst();
    }

    /** The tile of a share, whichever class is asked for. */
    public Optional<Box> tileOf(String isin) {
        if (isin == null) return Optional.empty();
        return boxes.stream().filter(box -> !box.frame() && box.cell().stocks().stream().anyMatch(stock -> stock.isin().equals(isin))).findFirst();
    }
}
