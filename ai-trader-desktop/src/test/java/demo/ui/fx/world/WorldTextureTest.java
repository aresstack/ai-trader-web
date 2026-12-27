package demo.ui.fx.world;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

class WorldTextureTest {
    private static final WorldShapes WORLD = WorldShapes.load();
    private static final WorldTexture.Palette PALETTE = WorldTexture.Palette.dark();
    private static final int WIDTH = 1024;

    @Test void seaAndLandGetTheirColoursAndTheMapIsTwiceAsWideAsHigh() {
        BufferedImage map = WorldTexture.surface(WORLD, WIDTH, PALETTE, null, null);
        assertEquals(WIDTH, map.getWidth());
        assertEquals(WIDTH / 2, map.getHeight());
        assertEquals(PALETTE.sea().getRGB(), at(map, 5, -25), "open Atlantic");
        assertEquals(PALETTE.land().getRGB(), at(map, 23, 10), "Sahara");
        assertEquals(WIDTH * (WIDTH / 2), WorldTexture.pixels(map).length);
    }

    @Test void noOutlineRunsAcrossTheWholeMapAtTheDateLine() {
        BufferedImage map = WorldTexture.surface(WORLD, WIDTH, PALETTE, null, null);
        // Russia and Fiji cross the date line; a ring that jumped back would draw a line through the open sea here.
        assertEquals(PALETTE.sea().getRGB(), at(map, 73, 5), "Norwegian Sea at the latitude of Chukotka's coast");
        assertEquals(PALETTE.sea().getRGB(), at(map, -16.5, -100), "Pacific at the latitude of Fiji");
        assertEquals(PALETTE.land().getRGB(), at(map, 66.5, -177), "Chukotka east of the date line");
    }

    @Test void theSelectedCountryAndAMapModeChangeTheFill() {
        BufferedImage selected = WorldTexture.surface(WORLD, WIDTH, PALETTE, null, "DE");
        assertEquals(PALETTE.selectedLand().getRGB(), at(selected, 51, 10));
        assertEquals(PALETTE.land().getRGB(), at(selected, 47, 2), "France stays as it was");
        Color signal = new Color(200, 40, 40);
        BufferedImage mode = WorldTexture.surface(WORLD, WIDTH, PALETTE, country -> country.code().equals("FR") ? signal : null, null);
        assertEquals(signal.getRGB(), at(mode, 47, 2));
        assertEquals(PALETTE.land().getRGB(), at(mode, 51, 10));
    }

    @Test void theGlowIsBlackWhereThereIsNoOutline() {
        BufferedImage glow = WorldTexture.glow(WORLD, WIDTH, PALETTE);
        assertEquals(Color.BLACK.getRGB(), at(glow, 5, -25));
        assertEquals(Color.BLACK.getRGB(), at(glow, 23, 10), "inside a country, away from its border");
    }

    private static int at(BufferedImage image, double latitude, double longitude) {
        int x = (int) ((longitude + 180) / 360 * image.getWidth());
        int y = (int) ((90 - latitude) / 180 * image.getHeight());
        return image.getRGB(x, y);
    }

    @Test void warmsACountryTowardsOrangeTheMoreIsReportedAboutIt() {
        WorldTexture.Palette palette = WorldTexture.Palette.dark();

        assertNull(WorldTexture.heated(palette, 0));
        java.awt.Color some = WorldTexture.heated(palette, 0.4);
        java.awt.Color most = WorldTexture.heated(palette, 1.0);
        assertTrue(some.getRed() > palette.land().getRed());
        assertTrue(most.getRed() > some.getRed());
        assertEquals(new java.awt.Color(214, 108, 42), most);
    }
}
