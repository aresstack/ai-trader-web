package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.map.ColorScale;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap.Cell;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout.Box;
import com.aresstack.aitrader.analysis.research.sectors.map.Treemap.Rect;
import com.aresstack.aitrader.application.events.CompanyNames;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.ui.TextWidths;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Paints the market map: sectors as frames with their name and change, industries inside them, companies as tiles. A tile
 * says as much as fits into it: the name and the change, the ticker, or nothing. It knows what lies under a point.
 */
final class MapCanvas extends Pane {
    private static final double SECTOR = 18, INDUSTRY = 14, GAP = 4;
    /** Results within so many days put a calendar sheet on the tile. */
    private static final int SOON = 7;
    private static final double SMALLEST = 9, LARGEST = 28;

    /** The colours around the tiles; those of the tiles carry the change and come from the {@link ColorScale}. */
    private record Dress(Color ground, Color name, Color faint, Color up, Color down, Color frame, Color inner) {
        static final Dress DARK = new Dress(Color.web("#1b1e23"), Color.web("#e3e7ed"), Color.web("#989faa"), Color.web("#35b88a"), Color.web("#e06464"),
                Color.WHITE, Color.web("#15181d"));
        static final Dress LIGHT = new Dress(Color.web("#ffffff"), Color.web("#222222"), Color.web("#555555"), Color.web("#1e8e3e"), Color.web("#c62828"),
                Color.web("#15181d"), Color.WHITE);
    }

    private final Canvas canvas = new Canvas();
    private HeatMap map;
    private String zoom;
    private HeatMapLayout layout;
    private ColorScale scale;
    private Dress dress = Dress.LIGHT;
    private String hovered, marked, picked;

    MapCanvas() {
        getStyleClass().add("market-map");
        canvas.setManaged(false);
        getChildren().add(canvas);
        setMinSize(0, 0);
        setPrefSize(600, 400);
        widthProperty().addListener((observable, before, width) -> place());
        heightProperty().addListener((observable, before, height) -> place());
    }

    Canvas canvas() {
        return canvas;
    }

    HeatMap map() {
        return map;
    }

    HeatMapLayout layoutOfTiles() {
        return layout;
    }

    /** @param zoom key of the sector or industry that fills the area; null for the whole market */
    void show(HeatMap map, String zoom, ColorScale.Palette palette, boolean dark) {
        this.map = map;
        this.zoom = zoom;
        this.dress = dark ? Dress.DARK : Dress.LIGHT;
        this.scale = map == null ? null : ColorScale.of(palette, map.period(), dark);
        place();
    }

    /** Draws a dotted frame around the tile of the share the other windows show, like around the row of a list; null for none. */
    void pick(String isin) {
        if (Objects.equals(isin, picked)) return;
        picked = isin;
        draw();
    }

    /** Frames the tile the user has clicked on or was led to; null for none. */
    void mark(String isin) {
        if (Objects.equals(isin, marked)) return;
        marked = isin;
        draw();
    }

    /** The share of the marked tile; empty while none is marked or it is not on the map. */
    Optional<StockFacts> marked() {
        return layout == null || marked == null ? Optional.empty() : layout.tileOf(marked).flatMap(box -> box.cell().row().stock());
    }

    /** Frames the tile or the caption under the mouse; null for none. */
    void hover(Box box) {
        String key = box == null ? null : box.cell().key();
        if (Objects.equals(key, hovered)) return;
        hovered = key;
        draw();
    }

    Optional<Box> at(double x, double y) {
        return layout == null ? Optional.empty() : layout.tileAt(x, y).or(() -> layout.captionAt(x, y));
    }

    /** The tile or frame of this key; null when it is not on the map. */
    Box box(String key) {
        return layout == null ? null : layout.boxes().stream().filter(box -> box.cell().key().equals(key)).findFirst().orElse(null);
    }

    /** Where a tile or a frame is right now; null when it is not on the map. */
    Bounds area(String key) {
        Box box = box(key);
        return box == null ? null : new BoundingBox(box.bounds().x(), box.bounds().y(), box.bounds().width(), box.bounds().height());
    }

    private void place() {
        canvas.setWidth(Math.max(0, getWidth()));
        canvas.setHeight(Math.max(0, getHeight()));
        layout = map == null ? null : HeatMapLayout.of(map, zoom, getWidth(), getHeight(), new HeatMapLayout.Frames(SECTOR, INDUSTRY, GAP));
        draw();
    }

    // ── Painting ────────────────────────────────────────────────

    private void draw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        // Without a map the ground of the window shows through, whatever the theme is.
        g.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
        if (layout == null || scale == null) return;
        g.setFill(dress.ground());
        g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        for (Box box : layout.boxes()) {
            if (box.frame()) caption(g, box);
            else tile(g, box);
        }
        layout.boxes().stream().filter(box -> box.cell().key().equals(hovered)).findFirst().ifPresent(box -> outline(g, box.frame() ? box.caption() : box.bounds(), 1.5, false));
        layout.tileOf(marked).ifPresent(box -> outline(g, box.bounds(), 2.5, true));
        layout.tileOf(picked).ifPresent(box -> dotted(g, box.bounds(), picked.equals(marked) ? 4 : 0));
    }

    private void caption(GraphicsContext g, Box box) {
        Rect band = box.caption();
        if (band.area() <= 0) return;
        Cell cell = box.cell();
        boolean sector = cell.level() == Level.SECTOR;
        double room = band.width() - 6;
        Font bold = captionFont(cell.name(), sector, room);
        String change = Double.isNaN(cell.change()) ? "" : Change.percent(cell.change(), 1);
        double wide = TextWidths.of(change, bold);
        boolean both = TextWidths.of(cell.name(), bold) + 6 + wide <= room;
        String name = fitted(cell.name(), bold, room);
        g.setFont(bold);
        g.setTextAlign(TextAlignment.LEFT);
        g.setTextBaseline(VPos.CENTER);
        g.setFill(sector ? dress.name() : dress.faint());
        g.fillText(name, band.x() + 3, middle(band));
        if (!both || change.isEmpty()) return;
        g.setFill(change.startsWith("+") ? dress.up() : change.startsWith("−") ? dress.down() : dress.faint());
        g.fillText(change, band.x() + 3 + TextWidths.of(name, bold) + 6, middle(band));
    }

    /** A long word in a narrow frame is written smaller before it is cut. */
    private static Font captionFont(String name, boolean sector, double room) {
        double size = sector ? 11.5 : 10;
        while (true) {
            Font font = Font.font("System", sector ? FontWeight.BOLD : FontWeight.NORMAL, size);
            if (size <= SMALLEST - 0.5 || TextWidths.of(name, font) <= room) return font;
            size -= 0.5;
        }
    }

    private static double middle(Rect band) {
        return Math.rint(band.y() + band.height() / 2);
    }

    private void tile(GraphicsContext g, Box box) {
        Rect r = box.bounds();
        Cell cell = box.cell();
        double x = Math.rint(r.x()), y = Math.rint(r.y()), w = Math.rint(r.x() + r.width()) - x - 1, h = Math.rint(r.y() + r.height()) - y - 1;
        if (w < 1 || h < 1) return;
        int rgb = scale.color(cell.change());
        g.setFill(Color.rgb(rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF));
        g.fillRect(x, y, w, h);
        Color ink = ColorScale.bright(rgb) ? Color.web("#15181d") : Color.WHITE;
        if (Double.isNaN(cell.change())) hatch(g, ink, x, y, w, h);
        List<Rect> words = label(g, cell, ink, x, y, w, h);
        if (w <= 40 || h <= 34 || !soon(cell)) return;
        // In the upper corner, or in the lower one where a long name reaches into it.
        for (double top : new double[]{y + 4, y + h - 13}) {
            Rect sign = new Rect(x + w - 15, top - 2, 13, 13);
            if (words.stream().anyMatch(word -> word.x() + word.width() > sign.x() && word.y() < sign.y() + sign.height() && word.y() + word.height() > sign.y())) continue;
            sheet(g, ink, x + w - 13, top);
            return;
        }
    }

    /**
     * The name and the change where there is room, otherwise the ticker, and nothing nobody could read.
     *
     * @return where the words stand now
     */
    private static List<Rect> label(GraphicsContext g, Cell cell, Color ink, double x, double y, double w, double h) {
        if (w < 20 || h < SMALLEST + 3) return List.of();
        String change = Double.isNaN(cell.change()) ? "" : Change.percent(cell.change(), Math.abs(cell.change()) < 100 ? 1 : 0);
        double wanted = Math.max(SMALLEST, Math.min(LARGEST, Math.min(h / 3.2, Math.sqrt(w * h) / 6.5)));
        String symbol = cell.stocks().getFirst().symbol();
        String name = null;
        double size = 0;
        for (String text : List.of(CompanyNames.shortName(cell.name()), symbol == null ? "" : symbol)) {
            if (text.isBlank()) continue;
            size = Math.min(wanted, (w - 6) / TextWidths.of(text, Font.font("System", FontWeight.BOLD, 20)) * 20);
            // A name that would have to be much smaller than the tile allows gives way to the ticker.
            if (size >= SMALLEST && (size >= wanted * 0.55 || text.equals(symbol) || symbol == null || symbol.isBlank())) {
                name = text;
                break;
            }
        }
        if (name == null) return List.of();
        size = Math.floor(size * 2) / 2;
        Font bold = Font.font("System", FontWeight.BOLD, size), small = Font.font("System", FontWeight.NORMAL, Math.max(SMALLEST, Math.floor(size * 1.5) / 2));
        boolean two = !change.isEmpty() && h >= size * 1.2 + small.getSize() * 1.25 + 2 && TextWidths.of(change, small) <= w - 4;
        g.setFill(ink);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        g.setFont(bold);
        double centre = x + w / 2, line = y + h / 2, first = two ? line - small.getSize() * 0.62 : line;
        g.fillText(name, centre, first);
        if (!two) return List.of(around(name, bold, centre, first));
        double second = line + size * 0.64;
        g.setFont(small);
        g.fillText(change, centre, second);
        return List.of(around(name, bold, centre, first), around(change, small, centre, second));
    }

    private static Rect around(String text, Font font, double centre, double middle) {
        double width = TextWidths.of(text, font), height = font.getSize();
        return new Rect(centre - width / 2, middle - height / 2, width, height);
    }

    private boolean soon(Cell cell) {
        LocalDate today = map.tree().facts().today();
        for (StockFacts share : cell.stocks()) {
            LocalDate day = map.tree().facts().reports(share).orElse(null);
            if (day != null && !day.isBefore(today) && ChronoUnit.DAYS.between(today, day) <= SOON) return true;
        }
        return false;
    }

    /** A small calendar sheet: results are coming up. */
    private static void sheet(GraphicsContext g, Color ink, double x, double y) {
        g.setGlobalAlpha(0.8);
        g.setStroke(ink);
        g.setLineWidth(1);
        g.strokeRect(x + 0.5, y + 1.5, 8, 7);
        g.setFill(ink);
        g.fillRect(x + 1, y + 2, 7, 2);
        g.fillRect(x + 2, y, 1, 2);
        g.fillRect(x + 6, y, 1, 2);
        g.setGlobalAlpha(1);
    }

    /** Thin lines over a tile whose change is unknown, which is not the same as none. */
    private static void hatch(GraphicsContext g, Color ink, double x, double y, double w, double h) {
        g.save();
        g.beginPath();
        g.rect(x, y, w, h);
        g.clip();
        g.setGlobalAlpha(0.22);
        g.setStroke(ink);
        g.setLineWidth(1);
        for (double offset = -h; offset < w; offset += 7) g.strokeLine(x + offset, y + h, x + offset + h, y);
        g.restore();
    }

    private void outline(GraphicsContext g, Rect r, double line, boolean strong) {
        double x = Math.rint(r.x()), y = Math.rint(r.y()), w = Math.rint(r.x() + r.width()) - x - 1, h = Math.rint(r.y() + r.height()) - y - 1;
        g.setStroke(dress.frame());
        g.setLineWidth(line);
        g.strokeRect(x + line / 2, y + line / 2, Math.max(1, w - line), Math.max(1, h - line));
        if (!strong || w < 12 || h < 12) return;
        g.setStroke(dress.inner());
        g.setLineWidth(1);
        g.strokeRect(x + line + 0.5, y + line + 0.5, w - 2 * line - 1, h - 2 * line - 1);
    }

    /** Dots on a line of the opposite colour, so that they stand out from every tile. */
    private void dotted(GraphicsContext g, Rect r, double inside) {
        double w = Math.rint(r.x() + r.width()) - Math.rint(r.x()) - 1, h = Math.rint(r.y() + r.height()) - Math.rint(r.y()) - 1;
        double inset = Math.min(inside, Math.max(0, Math.min(w, h) / 2 - 4)), x = Math.rint(r.x()) + inset + 1, y = Math.rint(r.y()) + inset + 1;
        w = Math.max(1, w - 2 * inset - 2);
        h = Math.max(1, h - 2 * inset - 2);
        g.setLineWidth(2);
        g.setStroke(dress.inner());
        g.strokeRect(x, y, w, h);
        g.setStroke(dress.frame());
        g.setLineCap(StrokeLineCap.BUTT);
        g.setLineDashes(2, 2);
        g.strokeRect(x, y, w, h);
        g.setLineDashes();
    }

    /** As much of a text as fits, with dots where something is missing; empty when not even a few letters do. */
    private static String fitted(String text, Font font, double width) {
        if (TextWidths.of(text, font) <= width) return text;
        for (int end = text.length() - 1; end >= 3; end--) {
            String part = text.substring(0, end).stripTrailing() + "…";
            if (TextWidths.of(part, font) <= width) return part;
        }
        return "";
    }
}
