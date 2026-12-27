package demo.ui.fx.world;

/**
 * The sphere of the globe in JavaFX's axes (x right, y down, z into the screen). Longitude 0 on
 * the equator faces the default camera, north is up and east is to the right, so an unrotated
 * globe reads like a map.
 *
 * <p>Plain arrays without JavaFX types, so the geometry is testable without a toolkit.
 */
final class GlobeGeometry {
    private GlobeGeometry() {
    }

    /** Points, normals, texture coordinates and faces in the layout of {@code VertexFormat.POINT_NORMAL_TEXCOORD}. */
    record Mesh(float[] points, float[] normals, float[] texCoords, int[] faces) {
    }

    /** Unit vector of a place. */
    static double[] direction(double latitude, double longitude) {
        double phi = Math.toRadians(latitude);
        double lambda = Math.toRadians(longitude);
        return new double[] {Math.cos(phi) * Math.sin(lambda), -Math.sin(phi), -Math.cos(phi) * Math.cos(lambda)};
    }

    /** Latitude and longitude of a point on or above the sphere around the origin. */
    static double[] latLon(double x, double y, double z) {
        double length = Math.sqrt(x * x + y * y + z * z);
        if (length == 0) return new double[] {0, 0};
        double latitude = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, -y / length))));
        double longitude = Math.toDegrees(Math.atan2(x, -z));
        return new double[] {latitude, longitude};
    }

    /**
     * A latitude-longitude sphere whose texture is an equirectangular map: u runs from 180° west
     * to 180° east, v from the north pole to the south pole. The seam at the date line has its
     * own column of vertices so the texture does not wrap backwards.
     */
    static Mesh sphere(double radius, int latitudeBands, int longitudeBands) {
        if (latitudeBands < 2 || longitudeBands < 3) throw new IllegalArgumentException("too few bands");
        int columns = longitudeBands + 1;
        int vertices = (latitudeBands + 1) * columns;
        float[] points = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] texCoords = new float[vertices * 2];
        for (int row = 0; row <= latitudeBands; row++) {
            double latitude = 90 - 180.0 * row / latitudeBands;
            for (int column = 0; column < columns; column++) {
                double longitude = -180 + 360.0 * column / longitudeBands;
                double[] unit = direction(latitude, longitude);
                int vertex = row * columns + column;
                for (int axis = 0; axis < 3; axis++) {
                    points[vertex * 3 + axis] = (float) (unit[axis] * radius);
                    normals[vertex * 3 + axis] = (float) unit[axis];
                }
                texCoords[vertex * 2] = (float) column / longitudeBands;
                texCoords[vertex * 2 + 1] = (float) row / latitudeBands;
            }
        }
        // Two triangles per cell, counter-clockwise seen from outside; three indices (point, normal, texture) per corner.
        int[] faces = new int[latitudeBands * longitudeBands * 2 * 9];
        int next = 0;
        for (int row = 0; row < latitudeBands; row++) {
            for (int column = 0; column < longitudeBands; column++) {
                int topLeft = row * columns + column;
                int bottomLeft = topLeft + columns;
                int bottomRight = bottomLeft + 1;
                int topRight = topLeft + 1;
                next = corner(faces, next, topLeft);
                next = corner(faces, next, bottomLeft);
                next = corner(faces, next, bottomRight);
                next = corner(faces, next, topLeft);
                next = corner(faces, next, bottomRight);
                next = corner(faces, next, topRight);
            }
        }
        return new Mesh(points, normals, texCoords, faces);
    }

    private static int corner(int[] faces, int next, int vertex) {
        faces[next] = vertex;
        faces[next + 1] = vertex;
        faces[next + 2] = vertex;
        return next + 3;
    }
}
