package demo.ui.fx.world;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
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
    /** Colours of the map; the defaults follow the dark theme. */
    record Palette(Color sea, Color land, Color border, Color grid, Color selectedLand, Color selectedBorder, Color glow) {
        static Palette dark() {
            return new Palette(new Color(0x10, 0x1c, 0x2b), new Color(0x2a, 0x4a, 0x63), new Color(0x6c, 0xc4, 0xe6),
                    new Color(0x6c, 0xc4, 0xe6, 0x1c), new Color(0x3d, 0x86, 0xb3), new Color(0xe8, 0xf7, 0xff),
                    new Color(0x2c, 0x6f, 0x8f));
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
     */
    static BufferedImage surface(WorldShapes shapes, int width, Palette palette, Function<WorldShapes.Country, Color> fill,
                                 String selectedKey) {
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
            for (WorldShapes.Country country : shapes.countries()) {
                if (country.key().equals(selectedKey)) {
                    selected = country;
                    continue;
                }
                Path2D path = outline(country, width, height);
                Color own = fill == null ? null : fill.apply(country);
                graphics.setColor(own == null ? palette.land() : own);
                graphics.fill(path);
                graphics.setStroke(new BasicStroke(line, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                graphics.setColor(palette.border());
                graphics.draw(path);
            }
            // The selection is drawn last so its brighter border lies on top of the neighbours'.
            if (selected != null) {
                Path2D path = outline(selected, width, height);
                // A country coloured by the map mode keeps that colour when chosen, only lighter: turning it
                // blue would hide what the colour says. The bright border alone marks the choice.
                Color own = fill == null ? null : fill.apply(selected);
                graphics.setColor(own == null ? palette.selectedLand() : lighter(own));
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

    /** The same colour a quarter of the way to white. */
    static Color lighter(Color color) {
        return new Color(color.getRed() + (255 - color.getRed()) / 4, color.getGreen() + (255 - color.getGreen()) / 4,
                color.getBlue() + (255 - color.getBlue()) / 4);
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

    /** The unlit glow: outlines on black, where black adds nothing. */
    static BufferedImage glow(WorldShapes shapes, int width, Palette palette) {
        int height = width / 2;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D graphics = graphics(image);
        try {
            graphics.setColor(Color.BLACK);
            graphics.fillRect(0, 0, width, height);
            graphics.setStroke(new BasicStroke(Math.max(1f, width / 2048f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            graphics.setColor(palette.glow());
            for (WorldShapes.Country country : shapes.countries()) graphics.draw(outline(country, width, height));
        } finally {
            graphics.dispose();
        }
        return image;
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
