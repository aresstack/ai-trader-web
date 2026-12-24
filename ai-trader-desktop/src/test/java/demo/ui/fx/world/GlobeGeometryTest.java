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
