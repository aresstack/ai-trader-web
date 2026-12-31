package demo.ui.fx.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GlobeGeometryTest {
    @Test void anUnrotatedGlobeReadsLikeAMap() {
        // JavaFX axes: x right, y down, z into the screen; the default camera looks along +z.
        assertArrayEquals(new double[] {0, 0, -1}, GlobeGeometry.direction(0, 0), 1e-12, "0°/0° faces the camera");
        assertArrayEquals(new double[] {1, 0, 0}, GlobeGeometry.direction(0, 90), 1e-12, "east is to the right");
        assertArrayEquals(new double[] {0, -1, 0}, GlobeGeometry.direction(90, 0), 1e-12, "north is up");
    }

    @Test void placesSurviveTheRoundTripThroughSpace() {
        for (double[] place : new double[][] {{50, 8}, {-33, 151}, {0, 0}, {89, -120}, {10, 179}, {-60, -179}}) {
            double[] unit = GlobeGeometry.direction(place[0], place[1]);
            double[] back = GlobeGeometry.latLon(unit[0] * 100, unit[1] * 100, unit[2] * 100);
            assertEquals(place[0], back[0], 1e-9);
            assertEquals(place[1], back[1], 1e-9);
        }
    }

    @Test void theGlobeIsFittedToTheSmallerSideOfTheWindow() {
        double narrow = GlobeGeometry.scale(330, 700, 30);
        assertEquals(narrow, GlobeGeometry.scale(700, 330, 30), 1e-12, "a narrow and a flat window show the same globe");
        assertEquals(narrow, GlobeGeometry.scale(330, 330, 30), 1e-12);
        // From the starting distance the outline and its rim of light stay inside the window.
        double rim = GlobeGeometry.rim(narrow, 100, 440);
        assertTrue(rim * 1.09 * 2 < 330, "diameter with halo: " + rim * 1.09 * 2);
        assertTrue(rim * 2 > 330 * 0.8, "and the globe uses the room it has: " + rim * 2);
    }

    @Test void theLandFollowsTheHand() {
        // One pixel at the centre covers (distance - radius) / scale units of surface, which is that many radians times the radius.
        double scale = GlobeGeometry.scale(800, 600, 30);
        assertEquals(Math.toDegrees(340 / scale / 100), GlobeGeometry.degreesPerPixel(scale, 100, 440), 1e-12);
        assertTrue(GlobeGeometry.degreesPerPixel(scale, 100, 150) < GlobeGeometry.degreesPerPixel(scale, 100, 440), "finer close up");
    }

    @Test void aNameGoesWhereItCoversNothing() {
        java.util.List<double[]> panel = java.util.List.of(new double[] {14, 14, 280, 210});
        // Free: right above the marker.
        assertArrayEquals(new double[] {208, 384, 60, 14}, GlobeGeometry.labelPlace(200, 400, 60, 14, 330, 700, panel), 1e-12);
        // At the right edge the name moves to the left of the marker.
        assertArrayEquals(new double[] {242, 384, 60, 14}, GlobeGeometry.labelPlace(310, 400, 60, 14, 330, 700, panel), 1e-12);
        // Just below the panel the name goes under the marker instead of into the panel.
        assertArrayEquals(new double[] {108, 232, 60, 14}, GlobeGeometry.labelPlace(100, 230, 60, 14, 330, 700, panel), 1e-12);
        // In the middle of the panel there is no free side.
        assertNull(GlobeGeometry.labelPlace(150, 100, 60, 14, 330, 700, panel));
    }

    @Test void theSphereHasASeamColumnAndFacesThatLookOutward() {
        GlobeGeometry.Mesh mesh = GlobeGeometry.sphere(100, 12, 24);
        int vertices = 13 * 25;
        assertEquals(vertices * 3, mesh.points().length);
        assertEquals(vertices * 3, mesh.normals().length);
        assertEquals(vertices * 2, mesh.texCoords().length);
        assertEquals(12 * 24 * 2 * 9, mesh.faces().length);
        // First and last column are the same meridian with texture u 0 and 1.
        assertEquals(0f, mesh.texCoords()[0], 0f);
        assertEquals(1f, mesh.texCoords()[24 * 2], 0f);
        for (int face = 0; face < mesh.faces().length; face += 9) {
            double[] a = point(mesh, mesh.faces()[face]);
            double[] b = point(mesh, mesh.faces()[face + 3]);
            double[] c = point(mesh, mesh.faces()[face + 6]);
            double[] normal = cross(minus(b, a), minus(c, a));
            double outward = normal[0] * (a[0] + b[0] + c[0]) + normal[1] * (a[1] + b[1] + c[1]) + normal[2] * (a[2] + b[2] + c[2]);
            // Triangles at the poles collapse to a line and have no direction.
            assertTrue(outward >= -1e-6, "face " + face / 9 + " looks inward");
        }
    }

    @Test void anArcLeadsFromOnePlaceToTheOtherAboveTheGround() {
        double[] berlin = GlobeGeometry.direction(52, 13), peking = GlobeGeometry.direction(40, 116);
        double[][] way = GlobeGeometry.arc(berlin, peking, 41, 0.2, 0.05);
        assertArrayEquals(berlin, way[0], 1e-9);
        assertArrayEquals(peking, way[40], 1e-9);
        assertEquals(1.2, length(way[20]), 1e-9, "highest in the middle");
        for (double[] point : way) assertTrue(length(point) >= 1 - 1e-9, "never below the ground");
        // What is sold and what is bought take different sides, or one of them would hide the other.
        double[][] back = GlobeGeometry.arc(berlin, peking, 41, 0.2, -0.05);
        double[] north = GlobeGeometry.latLon(way[20][0], way[20][1], way[20][2]), south = GlobeGeometry.latLon(back[20][0], back[20][1], back[20][2]);
        assertTrue(north[0] > south[0] + 5, north[0] + " and " + south[0]);
        double[] home = GlobeGeometry.latLon(GlobeGeometry.arc(peking, berlin, 41, 0.2, 0.05)[20][0], GlobeGeometry.arc(peking, berlin, 41, 0.2, 0.05)[20][1],
                GlobeGeometry.arc(peking, berlin, 41, 0.2, 0.05)[20][2]);
        assertEquals(north[0], home[0], 1e-6, "the same side whichever way it goes");
    }

    @Test void betweenOppositePlacesTheArcLeadsOverTheNorth() {
        double[][] way = GlobeGeometry.arc(GlobeGeometry.direction(0, 0), GlobeGeometry.direction(0, 180), 21, 0, 0);
        assertEquals(90, GlobeGeometry.latLon(way[10][0], way[10][1], way[10][2])[0], 1e-6);
        assertArrayEquals(GlobeGeometry.direction(0, 180), way[20], 1e-9);
    }

    @Test void whatLiesBehindTheGlobeIsHiddenAndWhatRisesOverItsRimIsNot() {
        assertFalse(GlobeGeometry.hidden(new double[] {0, 0, -100}, 100, 440), "the place in front");
        assertTrue(GlobeGeometry.hidden(new double[] {0, 0, 100}, 100, 440), "the other side");
        assertFalse(GlobeGeometry.hidden(new double[] {0, -140, 30}, 100, 440), "high above the rim");
        assertTrue(GlobeGeometry.hidden(new double[] {0, -90, 60}, 100, 440), "just behind the rim");
    }

    @Test void severalPlacesAreSeenFromTheirMiddleButNeverFromTheNorthPole() {
        double[] one = GlobeGeometry.overlook(java.util.List.of(GlobeGeometry.direction(-33, 151)), -40, 40);
        assertEquals(-33, one[0], 0.2);
        assertEquals(151, one[1], 0.2);
        // The shortest way from America to China leads past the pole, where nobody would find his way.
        double[] both = GlobeGeometry.overlook(java.util.List.of(GlobeGeometry.direction(39, -98), GlobeGeometry.direction(35, 105)), -25, 40);
        assertTrue(both[0] <= 40, "latitude " + both[0]);
        double around = (both[1] + 360) % 360;
        assertTrue(around > 160 && around < 205, "over the Pacific: " + both[1]);
        assertTrue(both[2] < 70, "both are in sight: " + both[2]);
    }

    private static double length(double[] point) {
        return Math.sqrt(point[0] * point[0] + point[1] * point[1] + point[2] * point[2]);
    }

    private static double[] point(GlobeGeometry.Mesh mesh, int index) {
        return new double[] {mesh.points()[index * 3], mesh.points()[index * 3 + 1], mesh.points()[index * 3 + 2]};
    }

    private static double[] minus(double[] a, double[] b) {
        return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }
}
