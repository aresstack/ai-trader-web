package demo.ui.fx.world;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WorldTextureTest {
    private static final WorldShapes WORLD = WorldShapes.load();
    private static final WorldTexture.Palette PALETTE = WorldTexture.Palette.dark();
    private static final int WIDTH = 1024;

    @Test void seaAndLandGetTheirColoursAndTheMapIsTwiceAsWideAsHigh() {
        BufferedImage map = WorldTexture.surface(WORLD, WIDTH, PALETTE, null, null, Set.of());
        assertEquals(WIDTH, map.getWidth());
        assertEquals(WIDTH / 2, map.getHeight());
        assertEquals(PALETTE.sea().getRGB(), at(map, 5, -25), "open Atlantic");
        assertEquals(PALETTE.land().getRGB(), at(map, 23, 10), "Sahara");
        assertEquals(WIDTH * (WIDTH / 2), WorldTexture.pixels(map).length);
    }

    @Test void noOutlineRunsAcrossTheWholeMapAtTheDateLine() {
        BufferedImage map = WorldTexture.surface(WORLD, WIDTH, PALETTE, null, null, Set.of());
        // Russia and Fiji cross the date line; a ring that jumped back would draw a line through the open sea here.
        assertEquals(PALETTE.sea().getRGB(), at(map, 73, 5), "Norwegian Sea at the latitude of Chukotka's coast");
        assertEquals(PALETTE.sea().getRGB(), at(map, -16.5, -100), "Pacific at the latitude of Fiji");
        assertEquals(PALETTE.land().getRGB(), at(map, 66.5, -177), "Chukotka east of the date line");
    }

    @Test void theSelectedCountryAndAMapModeChangeTheFill() {
        BufferedImage selected = WorldTexture.surface(WORLD, WIDTH, PALETTE, null, "DE", Set.of());
        assertEquals(PALETTE.selectedLand().getRGB(), at(selected, 51, 10));
        assertEquals(PALETTE.land().getRGB(), at(selected, 47, 2), "France stays as it was");
        Color signal = new Color(200, 40, 40);
        BufferedImage mode = WorldTexture.surface(WORLD, WIDTH, PALETTE, country -> country.code().equals("FR") ? signal : null, null, Set.of());
        assertEquals(signal.getRGB(), at(mode, 47, 2));
        assertEquals(PALETTE.land().getRGB(), at(mode, 51, 10));
    }

    @Test void onAnAtlasTheChosenCountryKeepsTheColourThatSaysSomething() {
        Color share = new Color(90, 150, 200);
        BufferedImage lit = WorldTexture.surface(WORLD, WIDTH, PALETTE, country -> share, "FR", Set.of());
        assertNotEquals(share.getRGB(), at(lit, 47, 2), "in the light of the sun it is lifted a little");
        BufferedImage atlas = WorldTexture.surface(WORLD, WIDTH, WorldTexture.Palette.atlas(), country -> share, "FR", Set.of());
        assertEquals(share.getRGB(), at(atlas, 47, 2));
        assertEquals(share.getRGB(), at(atlas, 51, 10));
        assertEquals(Color.BLACK.getRGB(), at(WorldTexture.glow(WORLD, WIDTH, WorldTexture.Palette.atlas()), 47, 2), "and nothing shines through it");
        BufferedImage none = WorldTexture.surface(WORLD, WIDTH, WorldTexture.Palette.atlas(), country -> null, "FR", Set.of());
        assertEquals(at(none, 51, 10), at(none, 47, 2), "a chosen country without a share looks like the others without one");
    }

    @Test void theCountriesOfARegionAreMarkedTogetherAndKeepTheirColour() {
        BufferedImage plain = WorldTexture.surface(WORLD, WIDTH, PALETTE, null, null, Set.of());
        BufferedImage marked = WorldTexture.surface(WORLD, WIDTH, PALETTE, null, null, Set.of("DE", "FR"));
        assertEquals(at(plain, 47, 2), at(marked, 47, 2), "the inside of France");
        assertTrue(bright(marked) > bright(plain), "but its border is lit");
        assertTrue(light(at(marked, 40, -4)) < light(at(plain, 40, -4)), "Spain steps back");
    }

    @Test void whatIsChosenOrMarkedIsSeenInTheNightToo() {
        BufferedImage plain = WorldTexture.glow(WORLD, WIDTH, PALETTE);
        assertTrue(shining(WorldTexture.glow(WORLD, WIDTH, PALETTE, null, "JP", Set.of())) > shining(plain) + 50, "Japan");
        Color rising = new Color(40, 160, 110);
        BufferedImage region = WorldTexture.glow(WORLD, WIDTH, PALETTE, country -> rising, null, Set.of("ID", "MY"));
        assertTrue(shining(region) > shining(plain) + 50, "the borders of the two");
        assertTrue(light(at(region, 35, 103)) < light(at(region, 0, 114)), "China shines less than Borneo");
    }

    private static int light(int pixel) {
        return (pixel >> 16 & 255) + (pixel >> 8 & 255) + (pixel & 255);
    }

    /** How many points are nearly as bright as the border of a chosen country. */
    private static long shining(BufferedImage image) {
        return java.util.Arrays.stream(WorldTexture.pixels(image)).filter(pixel -> light(pixel) > 420).count();
    }

    /** How many points have the colour of a marked border. */
    private static long bright(BufferedImage image) {
        return java.util.Arrays.stream(WorldTexture.pixels(image)).filter(pixel -> pixel == PALETTE.selectedBorder().getRGB()).count();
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
