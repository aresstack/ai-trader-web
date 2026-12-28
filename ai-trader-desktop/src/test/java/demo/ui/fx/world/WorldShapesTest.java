package demo.ui.fx.world;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WorldShapesTest {
    private static final WorldShapes WORLD = WorldShapes.load();

    @Test void theBundledOutlinesCoverTheWorldWithUniqueKeys() {
        assertTrue(WORLD.countries().size() > 200, "countries: " + WORLD.countries().size());
        Set<String> keys = new HashSet<>();
        for (WorldShapes.Country country : WORLD.countries()) {
            assertTrue(keys.add(country.key()), country.key() + " twice");
            assertFalse(country.name().isBlank());
            assertFalse(country.rings().isEmpty(), country.key());
        }
        assertEquals("Deutschland", WORLD.byKey("DE").orElseThrow().name());
    }

    @Test void aPlaceIsFoundInItsCountry() {
        assertEquals("DE", code(50.11, 8.68));
        assertEquals("JP", code(35.68, 139.77));
        assertEquals("SG", code(1.35, 103.82));
        assertEquals("HK", code(22.35, 114.15));
        assertNull(code(0, -30), "open Atlantic");
    }

    @Test void anEnclaveWinsOverTheCountryAroundIt() {
        assertEquals("LS", code(-29.6, 28.2));
        assertEquals("ZA", code(-26.2, 28.05));
    }

    @Test void russiaContinuesAcrossTheDateLine() {
        assertEquals("RU", code(64, 100));
        assertEquals("RU", code(66, -170), "Chukotka lies beyond 180 degrees east");
    }

    @Test void aHarbourCityJustOffTheCoarseCoastStillCounts() {
        assertEquals("US", code(40.71, -74.01));
    }

    @Test void readsRingsAndSkipsBlankLines() throws IOException {
        WorldShapes tiny = WorldShapes.read(new BufferedReader(new StringReader(
                "XA\tQuadrat\t0.0,0.0 10.0,0.0 10.0,10.0 0.0,10.0|4.0,4.0 6.0,4.0 6.0,6.0 4.0,6.0\n\n\tOhne Code\t20.0,0.0 21.0,0.0 21.0,1.0\n")));
        assertEquals(2, tiny.countries().size());
        assertEquals("XA", tiny.at(2, 2).orElseThrow().key());
        assertTrue(tiny.at(5, 5).isEmpty(), "the inner ring is a hole");
        assertEquals("Ohne Code", tiny.countries().get(1).key());
    }

    private static String code(double latitude, double longitude) {
        return WORLD.at(latitude, longitude).map(WorldShapes.Country::code).orElse(null);
    }

    @Test void aCountrysMarkSitsInItsLargestPiece() {
        WorldShapes shapes = WorldShapes.load();
        double[] france = shapes.byKey("FR").orElseThrow().anchor();
        assertTrue(france[0] > 43 && france[0] < 50 && france[1] > -3 && france[1] < 7, france[0] + " " + france[1]);
        double[] states = shapes.byKey("US").orElseThrow().anchor();
        assertTrue(states[0] > 30 && states[0] < 48 && states[1] > -115 && states[1] < -85, states[0] + " " + states[1]);
        double[] russia = shapes.byKey("RU").orElseThrow().anchor();
        assertTrue(russia[1] >= -180 && russia[1] <= 180 && russia[0] > 50);
    }
}
