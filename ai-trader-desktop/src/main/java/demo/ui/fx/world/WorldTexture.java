package demo.ui.fx.world;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Paints the equirectangular map the globe wears: x runs from 180° west to 180° east, y from the
 * north pole to the south pole. Drawn with Java2D into plain pixels, so it runs on a worker
 * thread and in tests without a JavaFX toolkit; the globe copies the pixels into its texture.
 *
 * <p>Two layers: the lit surface (sea, land, borders) and a faint glow of the same outlines that
 * the globe adds unlit, so the night side stays readable.
 */
final class WorldTexture {
    /**
     * Colours of the map.
     *
     * @param lift how far towards white a coloured country goes when it is chosen, 0 to 1
     */
    record Palette(Color sea, Color land, Color border, Color grid, Color selectedLand, Color selectedBorder, Color glow, double lift) {
        /** For the globe in the light of the sun, which adds to every colour. */
        static Palette dark() {
            return new Palette(new Color(0x10, 0x1c, 0x2b), new Color(0x2a, 0x4a, 0x63), new Color(0x6c, 0xc4, 0xe6),
                    new Color(0x6c, 0xc4, 0xe6, 0x1c), new Color(0x3d, 0x86, 0xb3), new Color(0xe8, 0xf7, 0xff),
                    new Color(0x2c, 0x6f, 0x8f), 0.25);
        }

        /**
         * For the evenly lit globe, which shows every colour as it is painted. A chosen country keeps its own, plain land too:
         * the colour says something, and the bright border alone marks the choice.
         */
        static Palette atlas() {
            Color land = new Color(0x23, 0x3a, 0x4d);
            return new Palette(new Color(0x0f, 0x1b, 0x29), land, new Color(0x4b, 0x93, 0xb2),
                    new Color(0x6c, 0xc4, 0xe6, 0x18), land, new Color(0xe8, 0xf7, 0xff), Color.BLACK, 0);
        }
    }

    private WorldTexture() {
    }

    /**
     * The lit surface.
     *
     * @param width       pixel width; the height is half of it
     * @param fill        colour per country for a map mode; null or a null result keeps the land colour
     * @param selectedKey key of the highlighted country, or null
     * @param marked      keys of countries that are marked together, such as those of a region; while there are any, all others step back
     */
    static BufferedImage surface(WorldShapes shapes, int width, Palette palette, Function<WorldShapes.Country, Color> fill,
                                 String selectedKey, Set<String> marked) {
        int height = width / 2;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D graphics = graphics(image);
        try {
            graphics.setColor(palette.sea());
            graphics.fillRect(0, 0, width, height);
            float line = Math.max(1f, width / 2048f);
            graphics.setStroke(new BasicStroke(line * 0.8f));
            graphics.setColor(palette.grid());
            for (int longitude = -180; longitude <= 180; longitude += 30) {
                int x = (int) Math.round((longitude + 180) / 360.0 * width);
                graphics.drawLine(x, 0, x, height);
            }
            for (int latitude = -60; latitude <= 60; latitude += 30) {
                int y = (int) Math.round((90 - latitude) / 180.0 * height);
                graphics.drawLine(0, y, width, y);
            }
            WorldShapes.Country selected = null;
            List<WorldShapes.Country> together = new ArrayList<>();
            for (WorldShapes.Country country : shapes.countries()) {
                if (country.key().equals(selectedKey)) {
                    selected = country;
                    continue;
                }
                Path2D path = outline(country, width, height);
                Color own = fill == null ? null : fill.apply(country);
                Color shown = own == null ? palette.land() : own;
                boolean back = !marked.isEmpty() && !marked.contains(country.key());
                graphics.setColor(back ? mixed(shown, palette.sea(), BACK) : shown);
                graphics.fill(path);
                graphics.setStroke(new BasicStroke(line, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                graphics.setColor(back ? mixed(palette.border(), palette.sea(), BACK) : palette.border());
                graphics.draw(path);
                if (marked.contains(country.key())) together.add(country);
            }
            // Many countries at once are marked by a finer line than a single one, or it would hide the small ones.
            graphics.setStroke(new BasicStroke(line * (together.size() > 6 ? 1.7f : 2.4f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            graphics.setColor(palette.selectedBorder());
            for (WorldShapes.Country country : together) graphics.draw(outline(country, width, height));
            // The selection is drawn last so its brighter border lies on top of the neighbours'.
            if (selected != null) {
                Path2D path = outline(selected, width, height);
                // A country coloured by the map mode keeps that colour when chosen, only lighter: turning it
                // blue would hide what the colour says. The bright border alone marks the choice.
                Color own = fill == null ? null : fill.apply(selected);
                graphics.setColor(own == null ? palette.selectedLand() : lighter(own, palette.lift()));
                graphics.fill(path);
                graphics.setStroke(new BasicStroke(line * 3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                graphics.setColor(palette.selectedBorder());
                graphics.draw(path);
            }
        } finally {
            graphics.dispose();
        }
        return image;
    }

    /** How far the other countries step back into the sea while some are marked together. */
    private static final double BACK = 0.6;

    /** The same colour so much of the way to white. */
    static Color lighter(Color color, double share) {
        return mixed(color, Color.WHITE, share);
    }

    /** The first colour so much of the way to the other. */
    private static Color mixed(Color color, Color other, double share) {
        return new Color((int) (color.getRed() + (other.getRed() - color.getRed()) * share),
                (int) (color.getGreen() + (other.getGreen() - color.getGreen()) * share),
                (int) (color.getBlue() + (other.getBlue() - color.getBlue()) * share));
    }

    /** Where much is reported: the land colour warmed towards this one. */
    private static final Color HOT = new Color(214, 108, 42);

    /**
     * The colour of a country for a map mode that shows "how much": the land colour at 0, a warm orange at 1.
     *
     * @return null at 0, so the country keeps the plain land colour
     */
    static Color heated(Palette palette, double heat) {
        if (heat <= 0) return null;
        double share = Math.min(1.0, heat);
        Color land = palette.land();
        return new Color(
                (int) Math.round(land.getRed() + (HOT.getRed() - land.getRed()) * share),
                (int) Math.round(land.getGreen() + (HOT.getGreen() - land.getGreen()) * share),
                (int) Math.round(land.getBlue() + (HOT.getBlue() - land.getBlue()) * share));
    }

    private static final Color UP = new Color(38, 166, 108);
    private static final Color DOWN = new Color(214, 76, 70);
    /** An index that hardly moved: lighter than plain land, so "flat" reads differently from "no data". */
    private static final Color FLAT = new Color(92, 108, 122);
    /** A move of this many percent is shown in the full colour. */
    static final double FULL_MOVE = 2.0;

    /** The colour of a country whose index moved by {@code percent} on the day: green up, red down. */
    static Color moved(double percent) {
        if (Math.abs(percent) < 0.05) return FLAT;
        // A small move still shows its direction; from two percent on the colour is full.
        double share = Math.min(1.0, 0.3 + 0.7 * Math.abs(percent) / FULL_MOVE);
        Color target = percent > 0 ? UP : DOWN;
        return new Color(
                (int) Math.round(FLAT.getRed() + (target.getRed() - FLAT.getRed()) * share),
                (int) Math.round(FLAT.getGreen() + (target.getGreen() - FLAT.getGreen()) * share),
                (int) Math.round(FLAT.getBlue() + (target.getBlue() - FLAT.getBlue()) * share));
    }

    /** The unlit glow: outlines on black, where black adds nothing. */
    static BufferedImage glow(WorldShapes shapes, int width, Palette palette) {
        return glow(shapes, width, palette, null, null, Set.of());
    }

    /** How much of a map mode's colour shines on the night side, and how much of the border of a chosen country. */
    private static final double NIGHT_SHARE = 0.5, NIGHT_CHOICE = 0.8;

    /**
     * The glow with the map mode's colours shining through at reduced strength, so a country in the dark still
     * shows what the mode says about it: Asia's markets are read during the European day, when Asia has night. For the
     * same reason a chosen country, and those marked together, have a bright border there too.
     *
     * @param fill        colour per country as for {@link #surface}; null or a null result adds nothing
     * @param selectedKey as for {@link #surface}
     * @param marked      as for {@link #surface}
     */
    static BufferedImage glow(WorldShapes shapes, int width, Palette palette, Function<WorldShapes.Country, Color> fill,
                              String selectedKey, Set<String> marked) {
        int height = width / 2;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D graphics = graphics(image);
        try {
            graphics.setColor(Color.BLACK);
            graphics.fillRect(0, 0, width, height);
            if (fill != null) {
                for (WorldShapes.Country country : shapes.countries()) {
                    Color own = fill.apply(country);
                    if (own == null) continue;
                    graphics.setColor(mixed(Color.BLACK, own, NIGHT_SHARE * strength(country, marked)));
                    graphics.fill(outline(country, width, height));
                }
            }
            float line = Math.max(1f, width / 2048f);
            graphics.setStroke(new BasicStroke(line, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            List<WorldShapes.Country> bright = new ArrayList<>();
            for (WorldShapes.Country country : shapes.countries()) {
                graphics.setColor(mixed(Color.BLACK, palette.glow(), strength(country, marked)));
                graphics.draw(outline(country, width, height));
                if (country.key().equals(selectedKey) || marked.contains(country.key())) bright.add(country);
            }
            graphics.setStroke(new BasicStroke(line * (bright.size() > 6 ? 1.1f : 1.6f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            graphics.setColor(mixed(Color.BLACK, palette.selectedBorder(), NIGHT_CHOICE));
            for (WorldShapes.Country country : bright) graphics.draw(outline(country, width, height));
        } finally {
            graphics.dispose();
        }
        return image;
    }

    /** How strongly a country shines: all alike, or only those marked together at their full strength. */
    private static double strength(WorldShapes.Country country, Set<String> marked) {
        return marked.isEmpty() || marked.contains(country.key()) ? 1 : 1 - BACK;
    }

    /** The pixels of an image from this class as premultiplied ARGB, row by row. */
    static int[] pixels(BufferedImage image) {
        return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    }

    private static Graphics2D graphics(BufferedImage image) {
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return graphics;
    }

    private static Path2D outline(WorldShapes.Country country, int width, int height) {
        Path2D path = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        for (double[] ring : country.rings()) {
            double west = Double.MAX_VALUE, east = -Double.MAX_VALUE;
            for (int i = 0; i < ring.length; i += 2) {
                west = Math.min(west, ring[i]);
                east = Math.max(east, ring[i]);
            }
            append(path, ring, 0, width, height);
            // The part of a ring beyond the date line reappears on the other edge of the map.
            if (east > 180) append(path, ring, -360, width, height);
            if (west < -180) append(path, ring, 360, width, height);
        }
        return path;
    }

    private static void append(Path2D path, double[] ring, double shift, int width, int height) {
        for (int i = 0; i < ring.length; i += 2) {
            double x = (ring[i] + shift + 180) / 360.0 * width;
            double y = (90 - ring[i + 1]) / 180.0 * height;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.closePath();
    }
}
